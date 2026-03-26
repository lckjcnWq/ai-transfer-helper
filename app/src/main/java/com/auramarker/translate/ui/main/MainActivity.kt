package com.auramarker.translate.ui.main

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.view.animation.AccelerateDecelerateInterpolator
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.MotionEvent
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.auramarker.translate.R
import com.auramarker.translate.domain.model.RecognitionState
import com.auramarker.translate.databinding.ActivityMainBinding
import com.auramarker.translate.ui.adapter.ChatAdapter
import com.auramarker.translate.ui.model.ChatViewModel
import com.auramarker.translate.ui.state.ChatUiState
import com.auramarker.translate.ui.state.MainViewEvent
import com.auramarker.translate.ui.view.ModelManagerDialog
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val viewModel: ChatViewModel by viewModels()
    private lateinit var chatAdapter: ChatAdapter
    private var pttPulseAnimator: ObjectAnimator? = null

    private val micPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            viewModel.startVoiceInput()
        } else {
            Toast.makeText(this, R.string.error_no_permission, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupRecyclerView()
        setupTopBar()
        setupInputBar()
        setupPttButton()
        observeState()
        observeEvents()
    }

    private fun setupRecyclerView() {
        chatAdapter = ChatAdapter()
        binding.rvMessages.apply {
            adapter = chatAdapter
            layoutManager = LinearLayoutManager(this@MainActivity).apply {
                stackFromEnd = true
            }
        }
    }

    private fun setupTopBar() {
        binding.tvTargetLanguage.setOnClickListener {
            showTargetLanguageSheet()
        }
        binding.btnModelManager.setOnClickListener {
            ModelManagerDialog.show(supportFragmentManager)
        }
    }

    private fun setupInputBar() {
        // 监听输入框文本变化，切换录音/发送按钮
        binding.etInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val hasText = !s.isNullOrBlank()
                binding.pttContainer.isVisible = !hasText
                binding.btnSend.isVisible = hasText
            }
        })

        binding.btnSend.setOnClickListener {
            val text = binding.etInput.text?.toString() ?: ""
            if (text.isNotBlank()) {
                viewModel.sendText(text)
                binding.etInput.text?.clear()
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupPttButton() {
        binding.btnPtt.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    if (checkMicPermission()) {
                        viewModel.startVoiceInput()
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    viewModel.stopVoiceInput()
                    true
                }
                else -> false
            }
        }
    }

    // ========== State 观察 ==========

    private fun observeState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collectLatest { state ->
                    renderState(state)
                }
            }
        }
    }

    private fun renderState(state: ChatUiState) {
        // 消息列表
        chatAdapter.submitList(state.messages)
        binding.emptyContainer.isVisible = state.messages.isEmpty()

        // 语言标签（仅显示对方语言，我方语言由 Language ID 自动检测）
        binding.tvTargetLanguage.text = state.targetLang.displayName

        // PTT 状态
        updatePttButton(state.recognitionState, state.partialText)

        binding.btnSend.isEnabled = !state.isLoading
    }

    private fun updatePttButton(recognitionState: RecognitionState, partialText: String?) {
        val isRecording = recognitionState is RecognitionState.Listening

        // PTT 按钮轻微缩放反馈（避免超屏）
        val scale = if (isRecording) 1.05f else 1.0f
        binding.pttContainer.animate()
            .scaleX(scale).scaleY(scale)
            .setDuration(150)
            .start()

        // 录音时显示识别文本提示（可选）
        if (isRecording && partialText != null) {
            Toast.makeText(this, partialText, Toast.LENGTH_SHORT).show()
        }
    }



    private fun observeEvents() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.events.collectLatest { event ->
                    handleEvent(event)
                }
            }
        }
    }

    private fun handleEvent(event: MainViewEvent) {
        when (event) {
            is MainViewEvent.ShowToast -> {
                Toast.makeText(this, event.message, Toast.LENGTH_SHORT).show()
            }
            is MainViewEvent.ScrollToBottom -> {
                binding.rvMessages.post {
                    val itemCount = chatAdapter.itemCount
                    if (itemCount > 0) {
                        binding.rvMessages.smoothScrollToPosition(itemCount - 1)
                    }
                }
            }
            is MainViewEvent.RequestMicPermission -> {
                requestMicPermission()
            }
            is MainViewEvent.ShowLanguageSheet -> {
                showTargetLanguageSheet()
            }
            is MainViewEvent.ShowModelManager -> {
                ModelManagerDialog.show(supportFragmentManager)
            }
        }
    }


    private fun showTargetLanguageSheet() {
        LanguageBottomSheet.show(
            supportFragmentManager,
            title = getString(R.string.target_language),
            selectedCode = viewModel.uiState.value.targetLang.code,
        ) { language ->
            viewModel.setTargetLanguage(language)
        }
    }


    private fun checkMicPermission(): Boolean {
        return if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            == PackageManager.PERMISSION_GRANTED
        ) {
            true
        } else {
            requestMicPermission()
            false
        }
    }

    private fun requestMicPermission() {
        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }


    override fun onPause() {
        super.onPause()
        viewModel.cancelVoiceInput()
    }
}
