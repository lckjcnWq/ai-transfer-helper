package com.auramarker.translate.ui.main

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.FragmentManager
import com.auramarker.translate.R
import com.auramarker.translate.domain.model.Language
import com.google.android.material.bottomsheet.BottomSheetDialogFragment

/**
 * 语言选择 BottomSheet
 */
class LanguageBottomSheet : BottomSheetDialogFragment() {

    override fun getTheme(): Int = R.style.AuraBottomSheetDialogTheme

    private var onLanguageSelected: ((Language) -> Unit)? = null
    private var selectedCode: String? = null
    private var excludeCodes: Set<String> = emptySet()
    private var title: String = ""

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        return inflater.inflate(R.layout.bottom_sheet_language, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        view.findViewById<TextView>(R.id.tvSheetTitle).text = title

        val container = view.findViewById<ViewGroup>(R.id.languageContainer)
        val inflater = LayoutInflater.from(requireContext())

        Language.SUPPORTED
            .filter { it.code !in excludeCodes }
            .forEach { language ->
                val itemView = inflater.inflate(R.layout.item_language, container, false)
                val tvName = itemView.findViewById<TextView>(R.id.tvLanguageName)
                val tvNative = itemView.findViewById<TextView>(R.id.tvNativeName)
                val checkMark = itemView.findViewById<View>(R.id.checkMark)

                tvName.text = language.displayName
                tvNative.text = language.nativeName
                checkMark.visibility = if (language.code == selectedCode) View.VISIBLE else View.GONE

                itemView.setOnClickListener {
                    onLanguageSelected?.invoke(language)
                    dismiss()
                }

                container.addView(itemView)
            }
    }

    companion object {
        private const val TAG = "LanguageBottomSheet"

        fun show(
            fragmentManager: FragmentManager,
            title: String,
            selectedCode: String,
            excludeCodes: Set<String> = emptySet(),
            onSelected: (Language) -> Unit,
        ) {
            val sheet = LanguageBottomSheet().apply {
                this.title = title
                this.selectedCode = selectedCode
                this.excludeCodes = excludeCodes
                this.onLanguageSelected = onSelected
            }
            sheet.show(fragmentManager, TAG)
        }
    }
}
