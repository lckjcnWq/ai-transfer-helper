package com.auramarker.translate.ui.adapter

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.auramarker.translate.databinding.ItemMessageOtherBinding
import com.auramarker.translate.databinding.ItemMessageSelfBinding
import com.auramarker.translate.domain.model.ChatMessage
import com.auramarker.translate.domain.model.MessageDirection
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 对话消息 RecyclerView Adapter
 * 使用 ListAdapter + DiffUtil 实现高效更新
 */
class ChatAdapter : ListAdapter<ChatMessage, RecyclerView.ViewHolder>(ChatMessageDiffCallback()) {

    override fun getItemViewType(position: Int): Int {
        return if (getItem(position).direction == MessageDirection.SELF) {
            VIEW_TYPE_SELF
        } else {
            VIEW_TYPE_OTHER
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            VIEW_TYPE_SELF -> {
                val binding = ItemMessageSelfBinding.inflate(inflater, parent, false)
                SelfMessageViewHolder(binding)
            }
            else -> {
                val binding = ItemMessageOtherBinding.inflate(inflater, parent, false)
                OtherMessageViewHolder(binding)
            }
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val message = getItem(position)
        when (holder) {
            is SelfMessageViewHolder -> holder.bind(message)
            is OtherMessageViewHolder -> holder.bind(message)
        }
    }

    class SelfMessageViewHolder(
        private val binding: ItemMessageSelfBinding,
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(message: ChatMessage) {
            binding.tvOriginalSelf.text = message.originalText
            binding.tvTranslationSelf.text = message.translatedText
            binding.tvTimestampSelf.text = TIME_FORMAT.format(Date(message.timestamp))
        }
    }

    class OtherMessageViewHolder(
        private val binding: ItemMessageOtherBinding,
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(message: ChatMessage) {
            // 对方消息：译文大字醒目（对方阅读），原文小字（自己参考）
            binding.tvTranslationOther.text = message.translatedText
            binding.tvOriginalOther.text = message.originalText
            binding.tvTimestampOther.text = TIME_FORMAT.format(Date(message.timestamp))
        }
    }

    companion object {
        private const val VIEW_TYPE_SELF = 0
        private const val VIEW_TYPE_OTHER = 1
        private val TIME_FORMAT = SimpleDateFormat("HH:mm", Locale.getDefault())
    }
}

class ChatMessageDiffCallback : DiffUtil.ItemCallback<ChatMessage>() {
    override fun areItemsTheSame(oldItem: ChatMessage, newItem: ChatMessage): Boolean {
        return oldItem.id == newItem.id && oldItem.id != 0L
    }

    override fun areContentsTheSame(oldItem: ChatMessage, newItem: ChatMessage): Boolean {
        return oldItem == newItem
    }
}
