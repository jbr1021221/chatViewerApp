package com.messengerviewer.whatsapp

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewModelScope
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.messengerviewer.ChatBubbleStyle
import com.messengerviewer.appendInlineTime
import com.messengerviewer.isStandaloneWhatsAppEmoji
import com.messengerviewer.whatsappDisplayText
import com.messengerviewer.WhatsAppVoiceRow
import com.messengerviewer.VoiceNoteProgress
import com.messengerviewer.bindWhatsAppMediaPreview
import com.messengerviewer.databinding.ItemWaCompactVoiceBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.messengerviewer.isUnsentNotice
import com.messengerviewer.highlightChatMatches
import com.messengerviewer.isWhatsAppDeletion
import com.messengerviewer.showDeletedNotice
import com.messengerviewer.unified.ChatPlatform
import com.messengerviewer.R
import com.messengerviewer.WaveformView
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

class WhatsAppChatAdapter(
    private val viewModel: WhatsAppViewModel,
    private val context: Context,
    private val chatPlatform: ChatPlatform,
    private val relink: () -> Unit
) : ListAdapter<WhatsAppChatItem, RecyclerView.ViewHolder>(DiffCB()) {

    var searchQuery = ""

    private val style = ChatBubbleStyle(context, chatPlatform)
    private val isWhatsApp = chatPlatform == ChatPlatform.WHATSAPP
    private var showGroupSenders = false

    fun refreshSenderVisibility() {
        if (!isWhatsApp) return
        val isGroup = viewModel.conversation.value?.participants.orEmpty().size >= 3
        val hidden = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
            .getBoolean("hide_sender_name", false)
        val show = isGroup && !hidden
        if (show != showGroupSenders) {
            showGroupSenders = show
            notifyDataSetChanged()
        }
    }

    companion object {
        private const val TYPE_DATE_HEADER    = 0
        private const val TYPE_SYSTEM_MESSAGE = 1
        private const val TYPE_MSG_SENT       = 2
        private const val TYPE_MSG_RECEIVED   = 3
        private const val TYPE_AUDIO          = 4
        private const val TYPE_COMPACT_AUDIO  = 12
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
                item.message.mediaType == WhatsAppMediaType.AUDIO -> if (isWhatsApp) TYPE_COMPACT_AUDIO else TYPE_AUDIO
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
            TYPE_DATE_HEADER -> DateHeaderVH(inflate(
                if (chatPlatform == ChatPlatform.MESSENGER) R.layout.item_messenger_date_header
                else R.layout.item_wa_date_header
            ))
            TYPE_SYSTEM_MESSAGE -> SystemMsgVH(inflate(R.layout.item_wa_system_message))
            TYPE_MSG_SENT       -> TextMsgVH(inflate(R.layout.item_wa_message_sent))
            TYPE_MSG_RECEIVED   -> TextMsgVH(inflate(R.layout.item_wa_message_received))
            TYPE_AUDIO          -> AudioVH(inflate(R.layout.item_wa_voice))
            TYPE_COMPACT_AUDIO -> WhatsAppVoiceRow(
                ItemWaCompactVoiceBinding.inflate(LayoutInflater.from(parent.context), parent, false),
                viewModel.viewModelScope, viewModel::voiceDuration,
                { uri -> viewModel.playback.value?.takeIf { it.uri == uri }?.let {
                    VoiceNoteProgress(it.position, it.duration, it.playing, it.preparing, it.speed)
                } }, viewModel::playAudio, viewModel::cycleWhatsAppVoiceSpeed
            )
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
                style.separator(text, system = true)
                text.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, 0, 0)
                if (ChatBubbleStyle.isMissedCall(item.text)) style.body(text, false, missedCall = true)
                if (isWhatsAppDeletion(item.text)) text.showDeletedNotice()
            }
            is WhatsAppChatItem.MessageItem -> {
                val media = item.message.mediaType
                val emojiOnly = isWhatsApp && media == WhatsAppMediaType.NONE &&
                    isStandaloneWhatsAppEmoji(whatsappDisplayText(item.message.textContent))
                when (holder) {
                    is TextMsgVH -> holder.bind(item)
                    is AudioVH -> holder.bind(item)
                    is WhatsAppVoiceRow -> holder.bind(item.message.mediaFileName?.let(viewModel::resolveMediaFile),
                        item.message.mediaFileName, item.message.senderName, item.isSent, relink)
                    is ImageVH -> holder.bind(item, viewModel, context, isVideo = media == WhatsAppMediaType.VIDEO)
                    is DocVH -> holder.bind(item)
                }
                fun stacksWith(index: Int): Boolean {
                    val neighbor = currentList.getOrNull(index) as? WhatsAppChatItem.MessageItem ?: return false
                    if (isWhatsApp && (emojiOnly || (neighbor.message.mediaType == WhatsAppMediaType.NONE &&
                            isStandaloneWhatsAppEmoji(whatsappDisplayText(neighbor.message.textContent))))) return false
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
                val deleted = media == WhatsAppMediaType.NONE &&
                    isUnsentNotice(item.message.textContent, item.message.senderName)
                val bubbleStyle = style.forNotice(deleted)
                val bubble = row.findViewById<View>(R.id.bubbleContainer)
                val stackedBelow = stacksWith(position + 1)
                bubbleStyle.bubble(row, bubble, item.isSent, stackedAbove, stackedBelow, bubbleContent)
                if (chatPlatform != ChatPlatform.WHATSAPP) {
                    row.findViewById<TextView>(R.id.archiveSenderAvatar)?.let { avatar ->
                        val initial = item.message.senderName.firstOrNull()?.uppercaseChar()?.toString() ?: "?"
                        style.senderAvatar(avatar, initial, avatarColorFor(item.message.senderName))
                        avatar.visibility = if (stackedBelow) View.INVISIBLE else View.VISIBLE
                        val params = bubble.layoutParams as FrameLayout.LayoutParams
                        params.marginStart = (42 * row.resources.displayMetrics.density).toInt()
                        bubble.layoutParams = params
                    }
                }
                row.findViewById<TextView>(R.id.tvContent)?.let { text ->
                    if (holder is TextMsgVH) text.text = whatsappDisplayText(item.message.textContent).orEmpty()
                    if (deleted && !isWhatsAppDeletion(item.message.textContent)) text.text = bubbleStyle.unsentLabel(item.isSent)
                    val missedCall = ChatBubbleStyle.isMissedCall(text.text)
                    bubbleStyle.body(text, item.isSent, linkify = media == WhatsAppMediaType.NONE, missedCall = missedCall)
                    bubbleStyle.messageNotice(text, item.isSent, deleted, missedCall)
                    highlightChatMatches(text, searchQuery)
                }
                val sender = row.findViewById<TextView>(R.id.tvSender)
                sender?.let {
                    if (stackedAbove || (isWhatsApp && !showGroupSenders)) it.visibility = View.GONE
                    style.sender(it, item.isSent)
                    highlightChatMatches(it, searchQuery)
                }
                val timestamp = row.findViewById<TextView>(R.id.tvTime)
                bubbleStyle.time(timestamp, item.message.timestamp, item.isSent, onMedia = isVisual)
                style.whatsappEditedTime(timestamp, item.message.textContent)
                val body = row.findViewById<TextView>(R.id.tvContent)
                if (isWhatsApp) {
                    val starred = item.message.timestamp in viewModel.starredTimestamps.value.orEmpty()
                    if (starred) timestamp.text = "★ ${timestamp.text}"
                    if (media == WhatsAppMediaType.NONE && body != null) {
                        bubble.elevation = row.resources.displayMetrics.density
                        if (emojiOnly) style.whatsappEmoji(bubble, body, timestamp)
                        else bubbleStyle.whatsappTextTime(body, timestamp, sender, deleted)
                    } else timestamp.visibility = View.VISIBLE

                    val starAction = View.OnLongClickListener {
                        val action = if (starred) R.string.chat_wa_unstar else R.string.chat_wa_star
                        MaterialAlertDialogBuilder(row.context)
                            .setItems(arrayOf(row.context.getString(action))) { _, _ ->
                                viewModel.toggleStar(item.message.timestamp)
                            }.show()
                        true
                    }
                    row.setOnLongClickListener(starAction)
                    bubble.setOnLongClickListener(starAction)
                    body?.setOnLongClickListener(starAction)
                    row.findViewById<View>(R.id.ivMedia)?.setOnLongClickListener(starAction)
                    row.findViewById<View>(R.id.mediaRelink)?.setOnLongClickListener(starAction)
                } else {
                    timestamp.visibility = if (deleted) View.GONE else View.VISIBLE
                    if (deleted) body?.appendInlineTime(timestamp, deleted = true)
                }
                row.findViewById<ImageView>(R.id.ivMedia)?.let { style.mediaPreview(it, item.isSent) }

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

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        if (holder is AudioVH) holder.recycle()
        if (holder is WhatsAppVoiceRow) holder.recycle()
        super.onViewRecycled(holder)
    }

    fun refreshVisibleVoiceRows(recyclerView: RecyclerView) {
        for (index in 0 until recyclerView.childCount) {
            val row = recyclerView.getChildAt(index)
            when (val holder = recyclerView.getChildViewHolder(row)) {
                is AudioVH -> holder.renderPlayback()
                is WhatsAppVoiceRow -> holder.render()
            }
        }
    }

    inner class AudioVH(view: View) : RecyclerView.ViewHolder(view) {
        private val bubble: View = view.findViewById(R.id.bubbleContainer)
        private val sender: TextView = view.findViewById(R.id.tvSender)
        private val avatarGroup: View = view.findViewById(R.id.voiceAvatar)
        private val avatar: TextView = view.findViewById(R.id.tvBubbleAvatar)
        private val badge: ImageView = view.findViewById(R.id.voiceMic)
        private val play: ImageButton = view.findViewById(R.id.btnPlay)
        private val waveform: WaveformView = view.findViewById(R.id.waveformView)
        private val duration: TextView = view.findViewById(R.id.voiceDuration)
        private var isSent = false
        private var audio: Uri? = null
        private var durationMs = 0
        private var metadataJob: Job? = null

        fun bind(item: WhatsAppChatItem.MessageItem) {
            val message = item.message
            isSent = item.isSent
            val resolved = message.mediaFileName?.let(viewModel::resolveMediaFile)
            if (resolved != audio) {
                metadataJob?.cancel()
                audio = resolved
                durationMs = 0
                if (resolved != null) {
                    metadataJob = viewModel.viewModelScope.launch {
                        durationMs = viewModel.voiceDuration(resolved)
                        renderPlayback()
                    }
                }
            }

            val whatsApp = chatPlatform == ChatPlatform.WHATSAPP
            val fraction = if (whatsApp) 0.82f else 0.76f
            val params = bubble.layoutParams as FrameLayout.LayoutParams
            params.width = (itemView.resources.displayMetrics.widthPixels * fraction).roundToInt()
            params.gravity = if (isSent) Gravity.END else Gravity.START
            bubble.layoutParams = params

            sender.text = message.senderName
            sender.visibility = if (!isSent && message.senderName.isNotEmpty()) View.VISIBLE else View.GONE
            avatarGroup.visibility = View.GONE
            avatar.text = message.senderName.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?"
            (avatar.background.mutate() as? GradientDrawable)?.setColor(avatarColorFor(message.senderName))
            val fill = color(if (isSent) R.color.stitch_wa_sent else R.color.stitch_wa_received)
            badge.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(fill) }

            waveform.setSeed(message.mediaFileName?.hashCode() ?: message.timestamp.toInt())
            play.setOnClickListener { audio?.let(viewModel::playAudio) }
            renderPlayback()
        }

        fun renderPlayback() {
            val media = audio
            val state = viewModel.playback.value?.takeIf { it.uri == media }
            val total = state?.duration?.takeIf { it > 0 } ?: durationMs
            val listened = media != null && viewModel.hasPlayed(media)
            val fraction = when {
                state != null && total > 0 -> state.position.toFloat() / total
                listened -> 1f
                else -> 0f
            }

            val whatsApp = chatPlatform == ChatPlatform.WHATSAPP
            val controls = if (whatsApp) color(R.color.stitch_wa_secondary)
                else if (isSent) color(R.color.stitch_pure_white) else color(R.color.stitch_msg_text)
            val accent = if (whatsApp) {
                color(if (fraction > 0f || listened) R.color.stitch_wa_tick_blue else R.color.stitch_wa_green)
            } else controls
            val remaining = if (whatsApp) color(R.color.stitch_wa_wave_unplayed)
                else androidx.core.graphics.ColorUtils.setAlphaComponent(controls, 105)
            badge.imageTintList = ColorStateList.valueOf(accent)
            play.imageTintList = ColorStateList.valueOf(controls)
            play.isEnabled = media != null && state?.preparing != true
            play.alpha = if (play.isEnabled) 1f else 0.4f
            val playing = state?.playing == true
            play.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
            play.contentDescription = context.getString(if (playing) R.string.pause_whatsapp_voice else R.string.play_whatsapp_voice)
            waveform.setVoiceProgress(fraction, accent, remaining, showThumb = whatsApp && media != null)
            duration.setTextColor(controls)
            duration.text = when {
                media == null -> context.getString(R.string.missing_whatsapp_voice)
                state != null && (state.playing || state.position > 0) -> formatClipTime(state.position)
                total > 0 -> formatClipTime(total)
                else -> ""
            }
        }

        private fun color(id: Int) = ContextCompat.getColor(context, id)

        private fun formatClipTime(milliseconds: Int): String {
            val seconds = milliseconds / 1000
            return String.format(Locale.getDefault(), "%d:%02d", seconds / 60, seconds % 60)
        }

        fun recycle() {
            metadataJob?.cancel()
            audio = null
            durationMs = 0
        }
    }

    inner class ImageVH(view: View) : RecyclerView.ViewHolder(view) {
        private val missing = view.findViewById<TextView>(R.id.mediaRelink).apply {
            val chrome = com.messengerviewer.ChatChrome(view.context, chatPlatform)
            backgroundTintList = android.content.res.ColorStateList.valueOf(chrome.panel)
            setTextColor(chrome.text)
            compoundDrawableTintList = android.content.res.ColorStateList.valueOf(chrome.accent)
            setOnClickListener { relink() }
        }
        private val tvSender: TextView? = view.findViewById(R.id.tvSender)
        private val ivMedia: ImageView = view.findViewById(R.id.ivMedia)
        private val ivPlayOverlay: ImageView? = view.findViewById(R.id.ivPlayOverlay)

        fun bind(item: WhatsAppChatItem.MessageItem, viewModel: WhatsAppViewModel, context: Context, isVideo: Boolean) {
            val msg = item.message
            tvSender?.apply {
                text = msg.senderName
                visibility = if (!item.isSent && msg.senderName.isNotEmpty()) View.VISIBLE else View.GONE
            }



            val resolvedUri = runCatching { msg.mediaFileName?.let(viewModel::resolveMediaFile) }.getOrNull()
            if (isWhatsApp) {
                bindWhatsAppMediaPreview(ivMedia, missing, ivPlayOverlay.takeIf { isVideo }, resolvedUri, {
                    if (resolvedUri != null) {
                        val target = if (isVideo) com.messengerviewer.VideoPlayerActivity::class.java
                            else com.messengerviewer.ImageViewerActivity::class.java
                        context.startActivity(Intent(context, target).putExtra("uri", resolvedUri.toString()))
                    }
                }, relink)
                return
            }
            missing.visibility = if (resolvedUri == null) View.VISIBLE else View.GONE
            ivPlayOverlay?.visibility = if (isVideo && resolvedUri != null) View.VISIBLE else View.GONE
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
                return a.message == b.message
            return false
        }
        override fun areContentsTheSame(a: WhatsAppChatItem, b: WhatsAppChatItem) = a == b
    }
}
