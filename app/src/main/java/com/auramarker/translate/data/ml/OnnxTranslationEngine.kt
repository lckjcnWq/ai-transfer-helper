package com.auramarker.translate.data.ml

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.nio.LongBuffer
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Opus-MT ONNX 翻译引擎（Encoder-Decoder 架构）
 *
 * 使用 HuggingFace Xenova 转换的 ONNX 模型，分为编码器和解码器两个 session。
 * 同一时刻仅保留 1 个语言对的模型实例，切换时先释放再加载。
 *
 * 推理流程：
 * 1. MarianTokenizer.encode(text) → input_ids
 * 2. Encoder: input_ids + attention_mask → encoder_hidden_states
 * 3. Decoder: 自回归贪心解码，逐步生成 output token
 * 4. MarianTokenizer.decode(output_ids) → translated text
 *
 * 模型目录结构：
 *   {filesDir}/translation_models/opus-mt-{src}-{tgt}/
 *     ├── encoder.onnx
 *     ├── decoder.onnx
 *     ├── vocab.json
 *     └── config.json
 */
@Singleton
class OnnxTranslationEngine @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    companion object {
        private const val TAG = "OnnxTranslationEngine"
        private const val MODELS_DIR = "translation_models"
        private const val MAX_SEQ_LENGTH = 512
    }

    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private var encoderSession: OrtSession? = null
    private var decoderSession: OrtSession? = null
    private var currentTokenizer: MarianTokenizer? = null
    private var currentLangPair: String? = null
    private var decoderStartTokenId: Long = 65000L
    private var eosTokenId: Long = 0L
    private var padTokenId: Long = 65000L

    /**
     * 加载指定语言对的 Encoder + Decoder ONNX 模型 + Tokenizer
     * 如果当前已加载相同语言对则跳过
     */
    @Synchronized
    fun loadModel(sourceLang: String, targetLang: String) {
        val langPair = "${sourceLang}_${targetLang}"
        if (langPair == currentLangPair && encoderSession != null && decoderSession != null) return

        releaseCurrentModel()

        val modelDir = getModelDirectory(sourceLang, targetLang)
        val encoderFile = File(modelDir, "encoder.onnx")
        val decoderFile = File(modelDir, "decoder.onnx")
        if (!encoderFile.exists() || !decoderFile.exists()) {
            throw IllegalStateException("Model files not found in: ${modelDir.absolutePath}")
        }

        Log.d(TAG, "Loading ONNX model: $langPair")

        loadConfig(modelDir)
        currentTokenizer = MarianTokenizer.load(modelDir)

        val opts = OrtSession.SessionOptions().apply {
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(2, 4))
        }
        encoderSession = env.createSession(encoderFile.absolutePath, opts)
        decoderSession = env.createSession(decoderFile.absolutePath, opts)
        currentLangPair = langPair

        Log.d(TAG, "Model loaded: $langPair (vocab=${currentTokenizer?.vocabSize}, decoderStart=$decoderStartTokenId, eos=$eosTokenId)")
    }

    private fun loadConfig(modelDir: File) {
        val configFile = File(modelDir, "config.json")
        if (configFile.exists()) {
            try {
                val json = JSONObject(configFile.readText())
                decoderStartTokenId = json.optLong("decoder_start_token_id", 65000L)
                eosTokenId = json.optLong("eos_token_id", 0L)
                padTokenId = json.optLong("pad_token_id", 65000L)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to parse config.json, using defaults", e)
            }
        }
    }

    /**
     * 执行翻译推理（Encoder-Decoder + 贪心解码）
     *
     * @param text 待翻译文本
     * @return 翻译结果
     */
    suspend fun translate(text: String): Result<String> = withContext(Dispatchers.Default) {
        runCatching {
            val encoder = encoderSession
                ?: throw IllegalStateException("No model loaded. Call loadModel() first.")
            val decoder = decoderSession
                ?: throw IllegalStateException("Decoder not loaded.")
            val tokenizer = currentTokenizer
                ?: throw IllegalStateException("Tokenizer not loaded.")

            val inputIds = tokenizer.encode(text)
            if (inputIds.size > MAX_SEQ_LENGTH) {
                throw IllegalArgumentException(
                    "Input too long: ${inputIds.size} tokens (max $MAX_SEQ_LENGTH)"
                )
            }

            val seqLen = inputIds.size.toLong()
            val attentionMask = LongArray(inputIds.size) { 1L }

            val inputIdsTensor = OnnxTensor.createTensor(
                env, LongBuffer.wrap(inputIds), longArrayOf(1, seqLen),
            )
            val attentionMaskTensor = OnnxTensor.createTensor(
                env, LongBuffer.wrap(attentionMask), longArrayOf(1, seqLen),
            )

            // 1. Encoder 前向传播
            val encoderOutput = try {
                val encoderInputs = mapOf(
                    "input_ids" to inputIdsTensor,
                    "attention_mask" to attentionMaskTensor,
                )
                encoder.run(encoderInputs)
            } catch (e: Exception) {
                inputIdsTensor.close()
                attentionMaskTensor.close()
                throw e
            }

            val encoderHiddenStates = encoderOutput[0] as OnnxTensor

            // 2. Decoder 自回归贪心解码
            val outputIds = mutableListOf<Long>()
            val maxOutputLen = MAX_SEQ_LENGTH.coerceAtMost(256)

            try {
                for (step in 0 until maxOutputLen) {
                    val decoderInputIds = if (step == 0) {
                        longArrayOf(decoderStartTokenId)
                    } else {
                        longArrayOf(decoderStartTokenId) + outputIds.toLongArray()
                    }
                    val decoderLen = decoderInputIds.size.toLong()

                    val decoderInputTensor = OnnxTensor.createTensor(
                        env, LongBuffer.wrap(decoderInputIds), longArrayOf(1, decoderLen),
                    )

                    try {
                        val decoderInputs = mutableMapOf<String, OnnxTensor>()
                        decoderInputs["input_ids"] = decoderInputTensor

                        val decoderInputNames = decoder.inputNames
                        if ("encoder_hidden_states" in decoderInputNames) {
                            decoderInputs["encoder_hidden_states"] = encoderHiddenStates
                        }
                        if ("encoder_attention_mask" in decoderInputNames) {
                            decoderInputs["encoder_attention_mask"] = attentionMaskTensor
                        }

                        val decoderOutput = decoder.run(decoderInputs)
                        val logits = decoderOutput[0] as OnnxTensor

                        val nextTokenId = argmaxLastPosition(logits, decoderLen.toInt())
                        decoderOutput.close()

                        if (nextTokenId == eosTokenId) break
                        outputIds.add(nextTokenId)
                    } finally {
                        decoderInputTensor.close()
                    }
                }
            } finally {
                encoderOutput.close()
                inputIdsTensor.close()
                attentionMaskTensor.close()
            }

            tokenizer.decode(outputIds.toLongArray())
        }
    }

    /**
     * 从 logits 中取最后一个 position 的 argmax
     */
    private fun argmaxLastPosition(logitsTensor: OnnxTensor, seqLen: Int): Long {
        val shape = logitsTensor.info.shape // [1, seq_len, vocab_size]
        val vocabSize = shape[2].toInt()
        val logitsFlat = logitsTensor.floatBuffer
        val offset = (seqLen - 1) * vocabSize
        var maxIdx = 0
        var maxVal = Float.NEGATIVE_INFINITY
        for (i in 0 until vocabSize) {
            val v = logitsFlat.get(offset + i)
            if (v > maxVal) {
                maxVal = v
                maxIdx = i
            }
        }
        return maxIdx.toLong()
    }

    fun isModelReady(sourceLang: String, targetLang: String): Boolean {
        val modelDir = getModelDirectory(sourceLang, targetLang)
        val encoderFile = File(modelDir, "encoder.onnx")
        val decoderFile = File(modelDir, "decoder.onnx")
        val vocabFile = File(modelDir, "vocab.json")
        return encoderFile.exists() && encoderFile.length() > 0
                && decoderFile.exists() && decoderFile.length() > 0
                && vocabFile.exists() && vocabFile.length() > 0
    }

    fun getModelDirectory(sourceLang: String, targetLang: String): File {
        val modelsDir = File(context.filesDir, MODELS_DIR)
        return File(modelsDir, "opus-mt-${sourceLang}-${targetLang}")
    }

    fun getModelsBaseDirectory(): File {
        val dir = File(context.filesDir, MODELS_DIR)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun getDownloadedPairs(): Set<String> {
        val modelsDir = getModelsBaseDirectory()
        if (!modelsDir.exists()) return emptySet()
        return modelsDir.listFiles()
            ?.filter { dir ->
                dir.isDirectory
                        && dir.name.startsWith("opus-mt-")
                        && File(dir, "encoder.onnx").exists()
                        && File(dir, "decoder.onnx").exists()
                        && File(dir, "vocab.json").exists()
            }
            ?.map { dir ->
                dir.name
                    .removePrefix("opus-mt-")
                    .replace("-", "_")
            }
            ?.toSet() ?: emptySet()
    }

    fun deleteModel(sourceLang: String, targetLang: String) {
        val langPair = "${sourceLang}_${targetLang}"
        if (currentLangPair == langPair) {
            releaseCurrentModel()
        }
        getModelDirectory(sourceLang, targetLang).deleteRecursively()
    }

    @Synchronized
    fun cleanup() {
        releaseCurrentModel()
    }

    private fun releaseCurrentModel() {
        encoderSession?.close()
        encoderSession = null
        decoderSession?.close()
        decoderSession = null
        currentTokenizer = null
        currentLangPair = null
    }
}
