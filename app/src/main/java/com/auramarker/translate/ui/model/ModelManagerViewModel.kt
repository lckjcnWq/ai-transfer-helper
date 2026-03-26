package com.auramarker.translate.ui.model

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.auramarker.translate.domain.model.DownloadStatus
import com.auramarker.translate.domain.model.LanguagePair
import com.auramarker.translate.domain.repository.AsrModelRepository
import com.auramarker.translate.domain.repository.TranslationRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 模型管理 ViewModel（SRP：仅负责 ASR + 翻译模型的下载/删除/状态查询）
 *
 * 供 ModelManagerDialog 独立使用，与 ChatViewModel 解耦。
 */
@HiltViewModel
class ModelManagerViewModel @Inject constructor(
    private val translationRepository: TranslationRepository,
    private val asrModelRepository: AsrModelRepository,
) : ViewModel() {

    data class ModelManagerState(
        val isAsrModelReady: Boolean = false,
        val asrModelSizeMB: Long = 0,
    )

    sealed class ModelManagerEvent {
        data class ShowToast(val message: String) : ModelManagerEvent()
    }

    private val _state = MutableStateFlow(ModelManagerState())
    val state: StateFlow<ModelManagerState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<ModelManagerEvent>()
    val events = _events.asSharedFlow()

    init {
        refreshAsrState()
    }

    // ========== ASR 模型 ==========

    fun isAsrModelReady(): Boolean = asrModelRepository.isModelReady()

    fun downloadAsrModel() {
        viewModelScope.launch {
            try {
                _events.emit(ModelManagerEvent.ShowToast("正在下载语音模型（约 ${asrModelRepository.getModelSizeMB()}MB）..."))
                asrModelRepository.downloadModel()
                refreshAsrState()
                _events.emit(ModelManagerEvent.ShowToast("语音模型下载完成，支持全部语言"))
            } catch (e: Exception) {
                _events.emit(ModelManagerEvent.ShowToast("语音模型下载失败: ${e.message}"))
            }
        }
    }

    fun deleteAsrModel() {
        asrModelRepository.deleteModel()
        refreshAsrState()
    }

    private fun refreshAsrState() {
        _state.update {
            it.copy(
                isAsrModelReady = asrModelRepository.isModelReady(),
                asrModelSizeMB = asrModelRepository.getModelSizeMB(),
            )
        }
    }

    // ========== 翻译模型 ==========

    fun isTranslationModelDownloaded(sourceLang: String, targetLang: String): Boolean =
        translationRepository.isModelDownloaded(sourceLang, targetLang)

    fun getDownloadedLanguagePairs(): Flow<Set<String>> =
        translationRepository.getDownloadedLanguagePairs()

    fun downloadTranslationModel(sourceLang: String, targetLang: String) {
        viewModelScope.launch {
            translationRepository.downloadModel(sourceLang, targetLang)
                .collect { status ->
                    when (status) {
                        DownloadStatus.DOWNLOADED -> {
                            _events.emit(ModelManagerEvent.ShowToast("翻译模型下载完成"))
                        }
                        DownloadStatus.ERROR -> {
                            _events.emit(ModelManagerEvent.ShowToast("翻译模型下载失败，请检查网络"))
                        }
                        DownloadStatus.DOWNLOADING -> {}
                        DownloadStatus.NOT_DOWNLOADED -> {}
                    }
                }
        }
    }

    fun deleteTranslationModel(sourceLang: String, targetLang: String) {
        viewModelScope.launch {
            runCatching { translationRepository.deleteModel(sourceLang, targetLang) }
                .onFailure { e ->
                    _events.emit(ModelManagerEvent.ShowToast("删除模型失败: ${e.message}"))
                }
        }
    }

    /** 获取常用语言对列表（来自 Domain 层，避免 UI 硬编码） */
    fun getCommonPairs(): List<LanguagePair> = LanguagePair.commonPairs()
}
