package com.messengerviewer.whatsapp

import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.messengerviewer.ChatBubbleStyle
import com.messengerviewer.highlightChatMatches
import com.messengerviewer.unified.ChatPlatform
import com.messengerviewer.R
import com.messengerviewer.WaveformView

class WhatsAppChatAdapter(
    private val viewModel: WhatsAppViewModel,
    private val context: Context,
    chatPlatform: ChatPlatform = ChatPlatform.WHATSAPP
) : ListAdapter<WhatsAppChatItem, RecyclerView.ViewHolder>(DiffCB()) {

    var searchQuery = ""

    private val style = ChatBubbleStyle(context, chatPlatform)

    companion object {
        private const val TYPE_DATE_HEADER    = 0
        private const val TYPE_SYSTEM_MESSAGE = 1
        private const val TYPE_MSG_SENT       = 2
        private const val TYPE_MSG_RECEIVED   = 3
        private const val TYPE_AUDIO_SENT     = 4
        private const val TYPE_AUDIO_RECEIVED = 5
        private const val TYPE_IMAGE_SENT     = 6
        private const val TYPE_IMAGE_RECEIVED = 7
        private const val TYPE_VIDEO_SENT     = 8
        private const val TYPE_VIDEO_RECEIVED = 9
        private const val TYPE_DOC_SENT       = 10
        private const val TYPE_DOC_RECEIVED   = 11

        private val AVATAR_COLORS = intArrayOf(
            0xFFE57373.toInt(), 0xFFBA68C8.toInt(), 0xFF64B5F6.toInt(),
            0xFF4DB6AC.toInt(), 0xFF81C784.toInt(), 0xFFFFB74D.toInt(),
            0xFFFF8A65.toInt(), 0xFF90A4AE.toInt(), 0xFFF06292.toInt(),
            0xFF4FC3F7.toInt(), 0xFFCE93D8.toInt(), 0xFF80CBC4.toInt()
        )
        fun avatarColorFor(name: String) =
            AVATAR_COLORS[Math.abs(name.hashCode()) % AVATAR_COLORS.size]
    }

    override fun getItemViewType(position: Int): Int {
        return when (val item = getItem(position)) {
            is WhatsAppChatItem.DateHeader    -> TYPE_DATE_HEADER
            is WhatsAppChatItem.SystemMessage -> TYPE_SYSTEM_MESSAGE
            is WhatsAppChatItem.MessageItem   -> when {
                item.message.mediaType == WhatsAppMediaType.AUDIO && item.isSent     -> TYPE_AUDIO_SENT
                item.message.mediaType == WhatsAppMediaType.AUDIO && !item.isSent    -> TYPE_AUDIO_RECEIVED
                item.message.mediaType == WhatsAppMediaType.IMAGE && item.isSent     -> TYPE_IMAGE_SENT
                item.message.mediaType == WhatsAppMediaType.IMAGE && !item.isSent    -> TYPE_IMAGE_RECEIVED
                item.message.mediaType == WhatsAppMediaType.VIDEO && item.isSent     -> TYPE_VIDEO_SENT
                item.message.mediaType == WhatsAppMediaType.VIDEO && !item.isSent    -> TYPE_VIDEO_RECEIVED
                item.message.mediaType == WhatsAppMediaType.DOCUMENT && item.isSent  -> TYPE_DOC_SENT
                item.message.mediaType == WhatsAppMediaType.DOCUMENT && !item.isSent -> TYPE_DOC_RECEIVED
                item.isSent                                                           -> TYPE_MSG_SENT
                else                                                                  -> TYPE_MSG_RECEIVED
            }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        fun inflate(layout: Int) = LayoutInflater.from(parent.context).inflate(layout, parent, false)
        return when (viewType) {
            TYPE_DATE_HEADER    -> DateHeaderVH(inflate(R.layout.item_wa_date_header))
            TYPE_SYSTEM_MESSAGE -> SystemMsgVH(inflate(R.layout.item_wa_system_message))
            TYPE_MSG_SENT       -> TextMsgVH(inflate(R.layout.item_wa_message_sent))
            TYPE_MSG_RECEIVED   -> TextMsgVH(inflate(R.layout.item_wa_message_received))
            TYPE_AUDIO_SENT     -> AudioVH(inflate(R.layout.item_wa_audio_sent))
            TYPE_AUDIO_RECEIVED -> AudioVH(inflate(R.layout.item_wa_audio_received))
            TYPE_IMAGE_SENT     -> ImageVH(inflate(R.layout.item_wa_image_sent))
            TYPE_IMAGE_RECEIVED -> ImageVH(inflate(R.layout.item_wa_image_received))
            TYPE_VIDEO_SENT     -> ImageVH(inflate(R.layout.item_wa_image_sent)) // reuse image layout + play overlay
            TYPE_VIDEO_RECEIVED -> ImageVH(inflate(R.layout.item_wa_image_received))
            TYPE_DOC_SENT       -> DocVH(inflate(R.layout.item_wa_message_sent))
            TYPE_DOC_RECEIVED   -> DocVH(inflate(R.layout.item_wa_message_received))
            else                -> TextMsgVH(inflate(R.layout.item_wa_message_received))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val row = holder.itemView
        when (val item = getItem(position)) {
            is WhatsAppChatItem.DateHeader -> {
                (holder as DateHeaderVH).bind(item)
                style.separator(row.findViewById(R.id.tvDate))
            }
            is WhatsAppChatItem.SystemMessage -> {
                (holder as SystemMsgVH).bind(item)
                val text = row.findViewById<TextView>(R.id.tvSystemText)
                style.separator(text)
                style.body(text, false, missedCall = ChatBubbleStyle.isMissedCall(item.text))
            }
            is WhatsAppChatItem.MessageItem -> {
                val media = item.message.mediaType
                when (holder) {
                    is TextMsgVH -> holder.bind(item)
                    is AudioVH -> holder.bind(item, viewModel, context)
                    is ImageVH -> holder.bind(item, viewModel, context, isVideo = media == WhatsAppMediaType.VIDEO)
                    is DocVH -> holder.bind(item)
                }
                fun stacksWith(index: Int): Boolean {
                    val neighbor = currentList.getOrNull(index) as? WhatsAppChatItem.MessageItem ?: return false
                    return neighbor.isSent == item.isSent && neighbor.message.senderName == item.message.senderName &&
                        ChatBubbleStyle.sameGroup(neighbor.message.timestamp, item.message.timestamp)
                }
                val stackedAbove = stacksWith(position - 1)
                val isVisual = media == WhatsAppMediaType.IMAGE || media == WhatsAppMediaType.VIDEO
                val bubbleContent = when {
                    isVisual -> ChatBubbleStyle.Content.VISUAL
                    media == WhatsAppMediaType.AUDIO -> ChatBubbleStyle.Content.VOICE
                    else -> ChatBubbleStyle.Content.TEXT
                }
                style.bubble(row, row.findViewById(R.id.bubbleContainer), item.isSent, stackedAbove,
                    stacksWith(position + 1), bubbleContent)
                row.findViewById<TextView>(R.id.tvContent)?.let { text ->
                    val missedCall = ChatBubbleStyle.isMissedCall(text.text)
                    style.body(text, item.isSent, linkify = media == WhatsAppMediaType.NONE, missedCall = missedCall)
                    highlightChatMatches(text, searchQuery)
                    text.setCompoundDrawablesRelativeWithIntrinsicBounds(
                        if (missedCall) R.drawable.ic_missed_call else 0, 0, 0, 0
                    )
                }
                row.findViewById<TextView>(R.id.tvSender)?.let { sender ->
                    if (stackedAbove) sender.visibility = View.GONE
                    style.sender(sender, item.isSent)
                    highlightChatMatches(sender, searchQuery)
                }
                style.time(row.findViewById(R.id.tvTime), item.message.timestamp, item.isSent,
                    onMedia = isVisual, showDeliveryMark = true)
                row.findViewById<ImageView>(R.id.ivMedia)?.let { style.mediaPreview(it, item.isSent) }
                if (media == WhatsAppMediaType.AUDIO) {
                    style.voice(row.findViewById(R.id.btnPlay), row.findViewById(R.id.waveformView), item.isSent)
                }
            }
        }
    }

    // ── ViewHolders ──────────────────────────────────────────────────────────

    class DateHeaderVH(view: View) : RecyclerView.ViewHolder(view) {
        private val tvDate: TextView = view.findViewById(R.id.tvDate)
        fun bind(item: WhatsAppChatItem.DateHeader) { tvDate.text = item.dateLabel }
    }

    class SystemMsgVH(view: View) : RecyclerView.ViewHolder(view) {
        private val tvText: TextView = view.findViewById(R.id.tvSystemText)
        fun bind(item: WhatsAppChatItem.SystemMessage) { tvText.text = item.text }
    }

    class TextMsgVH(view: View) : RecyclerView.ViewHolder(view) {
        private val tvSender: TextView? = view.findViewById(R.id.tvSender)
        private val tvContent: TextView = view.findViewById(R.id.tvContent)

        fun bind(item: WhatsAppChatItem.MessageItem) {
            val msg = item.message
            tvSender?.apply {
                text = msg.senderName
                visibility = if (!item.isSent && msg.senderName.isNotEmpty()) View.VISIBLE else View.GONE
            }
            tvContent.text = msg.textContent ?: ""
        }
    }

    class AudioVH(view: View) : RecyclerView.ViewHolder(view) {
        private val tvSender: TextView? = view.findViewById(R.id.tvSender)
        private val tvBubbleAvatar: TextView? = view.findViewById(R.id.tvBubbleAvatar)
        private val btnPlay: View = view.findViewById(R.id.btnPlay)
        private val waveform: WaveformView = view.findViewById(R.id.waveformView)

        fun bind(item: WhatsAppChatItem.MessageItem, viewModel: WhatsAppViewModel, context: Context) {
            val msg = item.message
            tvSender?.apply {
                text = msg.senderName
                visibility = if (!item.isSent && msg.senderName.isNotEmpty()) View.VISIBLE else View.GONE
            }

            tvBubbleAvatar?.apply {
                if (!item.isSent) {
                    val senderForColor = msg.senderName.ifEmpty { "?" }
                    text = senderForColor.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?"
                    (background.mutate() as? GradientDrawable)?.setColor(avatarColorFor(senderForColor))
                    visibility = View.VISIBLE
                } else {
                    visibility = View.GONE
                }
            }

            waveform.setSeed(msg.mediaFileName?.hashCode() ?: msg.timestamp.toInt())


            val resolvedUri: Uri? = try {
                msg.mediaFileName?.let { viewModel.resolveMediaFile(context, it) }
            } catch (e: Exception) {
                android.util.Log.e("WA_Audio", "Cannot resolve ${msg.mediaFileName}: ${e.message}")
                null
            }

            val isPlaying = resolvedUri != null &&
                viewModel.currentPlayingUri.value == resolvedUri.toString()

            (btnPlay as? ImageView)?.setImageResource(
                if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
            )

            if (resolvedUri != null) {
                btnPlay.isEnabled = true
                btnPlay.alpha = 1.0f
                btnPlay.setOnClickListener {
                    if (viewModel.currentPlayingUri.value == resolvedUri.toString()) {
                        viewModel.stopAudio()
                    } else {
                        viewModel.playAudio(resolvedUri)
                    }
                }
            } else {
                btnPlay.isEnabled = false
                btnPlay.alpha = 0.35f
                btnPlay.setOnClickListener(null)
            }
        }
    }

    class ImageVH(view: View) : RecyclerView.ViewHolder(view) {
        private val tvSender: TextView? = view.findViewById(R.id.tvSender)
        private val ivMedia: ImageView = view.findViewById(R.id.ivMedia)
        private val ivPlayOverlay: ImageView? = view.findViewById(R.id.ivPlayOverlay)

        fun bind(item: WhatsAppChatItem.MessageItem, viewModel: WhatsAppViewModel, context: Context, isVideo: Boolean) {
            val msg = item.message
            tvSender?.apply {
                text = msg.senderName
                visibility = if (!item.isSent && msg.senderName.isNotEmpty()) View.VISIBLE else View.GONE
            }


            ivPlayOverlay?.visibility = if (isVideo) View.VISIBLE else View.GONE

            val resolvedUri: Uri? = try {
                msg.mediaFileName?.let { viewModel.resolveMediaFile(context, it) }
            } catch (e: Exception) {
                android.util.Log.e("WA_Image", "Cannot resolve ${msg.mediaFileName}: ${e.message}")
                null
            }
            if (resolvedUri != null) {
                Glide.with(ivMedia).load(resolvedUri).centerCrop().into(ivMedia)
            } else {
                Glide.with(ivMedia).clear(ivMedia)
                ivMedia.setImageResource(
                    if (isVideo) android.R.drawable.ic_media_play
                    else android.R.drawable.ic_menu_gallery
                )
            }

            ivMedia.setOnClickListener {
                if (resolvedUri != null && !isVideo) {
                    val intent = Intent(context, com.messengerviewer.ImageViewerActivity::class.java)
                    intent.putExtra("uri", resolvedUri.toString())
                    context.startActivity(intent)
                } else if (resolvedUri != null && isVideo) {
                    val intent = Intent(context, com.messengerviewer.VideoPlayerActivity::class.java)
                    intent.putExtra("uri", resolvedUri.toString())
                    context.startActivity(intent)
                }
            }
        }
    }

    class DocVH(view: View) : RecyclerView.ViewHolder(view) {
        private val tvSender: TextView? = view.findViewById(R.id.tvSender)
        private val tvContent: TextView = view.findViewById(R.id.tvContent)

        fun bind(item: WhatsAppChatItem.MessageItem) {
            val msg = item.message
            tvSender?.apply {
                text = msg.senderName
                visibility = if (!item.isSent && msg.senderName.isNotEmpty()) View.VISIBLE else View.GONE
            }
            tvContent.text = "📄 ${msg.mediaFileName ?: "Document"}"
        }
    }

    class DiffCB : DiffUtil.ItemCallback<WhatsAppChatItem>() {
        override fun areItemsTheSame(a: WhatsAppChatItem, b: WhatsAppChatItem): Boolean {
            if (a is WhatsAppChatItem.DateHeader && b is WhatsAppChatItem.DateHeader) return a.dateLabel == b.dateLabel
            if (a is WhatsAppChatItem.SystemMessage && b is WhatsAppChatItem.SystemMessage) return a.text == b.text
            if (a is WhatsAppChatItem.MessageItem && b is WhatsAppChatItem.MessageItem)
                return a.message.timestamp == b.message.timestamp && a.message.senderName == b.message.senderName
            return false
        }
        override fun areContentsTheSame(a: WhatsAppChatItem, b: WhatsAppChatItem) = a == b
    }
}
