package com.auramarker.translate.ui.view

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.activityViewModels
import com.auramarker.translate.R
import com.auramarker.translate.domain.model.Language
import com.auramarker.translate.ui.model.ModelManagerViewModel
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.button.MaterialButton

/**
 * 模型管理 BottomSheet
 *
 * 展示 ASR（Whisper）和翻译（Opus-MT）模型的下载状态，
 * Whisper 单模型覆盖全部语言，无需按语言分别下载。
 */
class ModelManagerDialog : BottomSheetDialogFragment() {

    override fun getTheme(): Int = R.style.AuraBottomSheetDialogTheme

    private val viewModel: ModelManagerViewModel by activityViewModels()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        return inflater.inflate(R.layout.dialog_model_manager, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // 全展开，确保 ASR + 翻译模型都可见
        dialog?.setOnShowListener {
            val bottomSheet = dialog?.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            bottomSheet?.let {
                val behavior = BottomSheetBehavior.from(it)
                behavior.state = BottomSheetBehavior.STATE_EXPANDED
                behavior.skipCollapsed = true
            }
        }

        val containerAsr = view.findViewById<LinearLayout>(R.id.containerAsr)
        val containerTranslation = view.findViewById<LinearLayout>(R.id.containerTranslation)
        val btnClose = view.findViewById<MaterialButton>(R.id.btnClose)

        btnClose.setOnClickListener { dismiss() }

        populateAsrModels(containerAsr)
        populateTranslationModels(containerTranslation)
    }

    private fun populateAsrModels(container: LinearLayout) {
        val inflater = LayoutInflater.from(requireContext())
        // Whisper 单模型覆盖全部语言，只需一行
        val row = inflater.inflate(R.layout.item_model_row, container, false)
        val tvName = row.findViewById<TextView>(R.id.tvModelName)
        val tvStatus = row.findViewById<TextView>(R.id.tvModelStatus)
        val btnAction = row.findViewById<MaterialButton>(R.id.btnAction)

        tvName.text = "Whisper 语音识别（全语言）"

        val ready = viewModel.isAsrModelReady()

        if (ready) {
            tvStatus.text = getString(R.string.model_downloaded)
            tvStatus.setTextColor(requireContext().getColor(R.color.status_success))
            btnAction.text = getString(R.string.btn_delete)
            btnAction.setOnClickListener {
                viewModel.deleteAsrModel()
                refreshContent()
            }
        } else {
            tvStatus.text = getString(R.string.status_not_downloaded)
            tvStatus.setTextColor(requireContext().getColor(R.color.text_secondary))
            btnAction.text = getString(R.string.btn_download)
            btnAction.setOnClickListener {
                viewModel.downloadAsrModel()
                dismiss()
            }
        }

        container.addView(row)
    }

    private fun populateTranslationModels(container: LinearLayout) {
        val inflater = LayoutInflater.from(requireContext())
        val pairs = viewModel.getCommonPairs()

        for (pair in pairs) {
            val src = pair.sourceLang
            val tgt = pair.targetLang
            val row = inflater.inflate(R.layout.item_model_row, container, false)
            val tvName = row.findViewById<TextView>(R.id.tvModelName)
            val tvStatus = row.findViewById<TextView>(R.id.tvModelStatus)
            val btnAction = row.findViewById<MaterialButton>(R.id.btnAction)

            val srcName = Language.Companion.findByCode(src)?.displayName ?: src
            val tgtName = Language.Companion.findByCode(tgt)?.displayName ?: tgt
            tvName.text = "$srcName → $tgtName"

            val isDownloaded = viewModel.isTranslationModelDownloaded(src, tgt)
            if (isDownloaded) {
                tvStatus.text = getString(R.string.model_downloaded)
                tvStatus.setTextColor(requireContext().getColor(R.color.status_success))
                btnAction.text = getString(R.string.btn_delete)
                btnAction.setOnClickListener {
                    viewModel.deleteTranslationModel(src, tgt)
                    refreshContent()
                }
            } else {
                tvStatus.text = getString(R.string.status_not_downloaded)
                tvStatus.setTextColor(requireContext().getColor(R.color.text_secondary))
                btnAction.text = getString(R.string.btn_download)
                btnAction.setOnClickListener {
                    viewModel.downloadTranslationModel(src, tgt)
                    dismiss()
                }
            }

            container.addView(row)
        }
    }

    private fun refreshContent() {
        val view = view ?: return
        val containerAsr = view.findViewById<LinearLayout>(R.id.containerAsr)
        val containerTranslation = view.findViewById<LinearLayout>(R.id.containerTranslation)
        containerAsr.removeAllViews()
        containerTranslation.removeAllViews()
        populateAsrModels(containerAsr)
        populateTranslationModels(containerTranslation)
    }

    companion object {
        private const val TAG = "ModelManagerDialog"

        fun show(fragmentManager: FragmentManager) {
            ModelManagerDialog().show(fragmentManager, TAG)
        }
    }
}