package com.auramarker.translate.data.ml

import android.util.Log
import org.json.JSONObject
import java.io.File

/**
 * Opus-MT / MarianMT 模型的分词器
 *
 * MarianMT 使用 SentencePiece (Unigram) 进行分词。
 */
class MarianTokenizer private constructor(
    private val tokenToId: Map<String, Int>,
    private val idToToken: Map<Int, String>,
    private val eosTokenId: Int,
    private val padTokenId: Int,
    private val unkTokenId: Int,
) {
    companion object {
        private const val TAG = "MarianTokenizer"
        private const val SPIECE_UNDERLINE = "\u2581"
        private const val EOS_TOKEN = "</s>"
        private const val PAD_TOKEN = "<pad>"
        private const val UNK_TOKEN = "<unk>"

        /**
         * 从模型目录加载 tokenizer
         * @param modelDir 包含 vocab.json 的目录
         */
        fun load(modelDir: File): MarianTokenizer {
            val vocabFile = File(modelDir, "vocab.json")
            if (!vocabFile.exists()) {
                throw IllegalStateException("vocab.json not found in ${modelDir.absolutePath}")
            }

            val vocabJson = JSONObject(vocabFile.readText())
            val tokenToId = mutableMapOf<String, Int>()
            vocabJson.keys().forEach { key ->
                tokenToId[key] = vocabJson.getInt(key)
            }

            val idToToken = tokenToId.entries.associate { (k, v) -> v to k }

            val eosId = tokenToId[EOS_TOKEN] ?: 0
            val padId = tokenToId[PAD_TOKEN] ?: eosId
            val unkId = tokenToId[UNK_TOKEN] ?: 3

            Log.d(TAG, "Loaded vocab: ${tokenToId.size} tokens, eos=$eosId, pad=$padId, unk=$unkId")

            return MarianTokenizer(
                tokenToId = tokenToId,
                idToToken = idToToken,
                eosTokenId = eosId,
                padTokenId = padId,
                unkTokenId = unkId,
            )
        }
    }

    /**
     * 将文本编码为 token ID 序列
     *
     * 流程：
     * 1. 文本前加 ▁ (SentencePiece 约定)
     * 2. 空格替换为 ▁
     * 3. 贪心最长匹配分词
     * 4. 追加 EOS token
     */
    fun encode(text: String): LongArray {
        if (text.isBlank()) return longArrayOf(eosTokenId.toLong())

        val normalized = SPIECE_UNDERLINE + text.replace(" ", SPIECE_UNDERLINE)
        val tokens = greedyTokenize(normalized)
        val ids = tokens.map { token ->
            (tokenToId[token] ?: unkTokenId).toLong()
        }

        return (ids + eosTokenId.toLong()).toLongArray()
    }

    /**
     * 将 token ID 序列解码为文本
     *
     * 流程：
     * 1. 过滤特殊 token (EOS, PAD)
     * 2. token 拼接
     * 3. ▁ 替换回空格
     * 4. trim 前导空格
     */
    fun decode(ids: LongArray): String {
        val specialIds = setOf(eosTokenId, padTokenId)
        val tokens = ids
            .filter { it.toInt() !in specialIds && it >= 0 }
            .mapNotNull { idToToken[it.toInt()] }

        return tokens.joinToString("")
            .replace(SPIECE_UNDERLINE, " ")
            .trim()
    }

    /**
     * 贪心最长匹配分词
     *
     * 从当前位置开始，尝试匹配词表中最长的 token。
     * 匹配失败时按单字符回退（映射为 UNK 或单字符 token）。
     *
     * 时间复杂度 O(n * maxTokenLen)，对短句（< 200 字符）足够高效。
     */
    private fun greedyTokenize(text: String): List<String> {
        val result = mutableListOf<String>()
        var pos = 0
        val maxLen = tokenToId.keys.maxOfOrNull { it.length } ?: 1

        while (pos < text.length) {
            var matched = false
            val end = minOf(pos + maxLen, text.length)

            for (len in end downTo pos + 1) {
                val candidate = text.substring(pos, len)
                if (candidate in tokenToId) {
                    result.add(candidate)
                    pos = len
                    matched = true
                    break
                }
            }

            if (!matched) {
                val char = text.substring(pos, pos + 1)
                result.add(char)
                pos++
            }
        }

        return result
    }

    val vocabSize: Int get() = tokenToId.size
    val eosId: Int get() = eosTokenId
    val padId: Int get() = padTokenId
}
