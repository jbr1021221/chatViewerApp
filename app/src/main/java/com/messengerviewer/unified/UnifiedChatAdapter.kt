package com.messengerviewer.unified

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.text.format.DateUtils
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.bitmap.CenterCrop
import com.messengerviewer.ChatBubbleStyle
import com.messengerviewer.ChatStylePreference
import com.messengerviewer.highlightChatMatches
import com.messengerviewer.isWhatsAppDeletion
import com.messengerviewer.isUnsentNotice
import com.messengerviewer.R
import com.messengerviewer.WaveformView
import java.io.File

class UnifiedChatAdapter(
    private val onPlayAudio: (Uri) -> Unit,
    private val onStopAudio: () -> Unit,
    private val currentPlayingUri: () -> String?,
    private val onOpenImage: (String) -> Unit,
    private val onOpenVideo: (String) -> Unit,
    private val onOpenDocument: (String) -> Unit,
    private val bubbleOverride: ChatPlatform? = null,
    private val messengerChrome: Boolean,
    private val onStarMenu: (UnifiedMessage) -> Unit
) : ListAdapter<UnifiedChatItem, RecyclerView.ViewHolder>(Diff()) {

    var searchQuery = ""
    var sourceLabels: Map<String, String> = emptyMap()
    var starredIds: Set<String> = emptySet()
    var receivedName: String? = null

    private val styles = mutableMapOf<ChatPlatform, ChatBubbleStyle>()

    override fun getItemViewType(position: Int): Int {
        return when (val item = getItem(position)) {
            is UnifiedChatItem.DateHeader -> TYPE_DATE
            is UnifiedChatItem.SourceDivider -> TYPE_DIVIDER
            is UnifiedChatItem.MessageItem -> {
                val sent = item.message.isSent
                when (item.message.mediaType) {
                    UnifiedMediaType.AUDIO -> if (sent) TYPE_AUDIO_SENT else TYPE_AUDIO_RECV
                    UnifiedMediaType.IMAGE -> if (sent) TYPE_IMAGE_SENT else TYPE_IMAGE_RECV
                    UnifiedMediaType.VIDEO -> if (sent) TYPE_VIDEO_SENT else TYPE_VIDEO_RECV
                    UnifiedMediaType.FILE  -> if (sent) TYPE_DOC_SENT   else TYPE_DOC_RECV
                    UnifiedMediaType.NONE  -> if (sent) TYPE_TEXT_SENT  else TYPE_TEXT_RECV
                }
            }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        fun inflate(res: Int) = LayoutInflater.from(parent.context).inflate(res, parent, false)
        val holder = when (viewType) {
            TYPE_DATE -> DateVH(inflate(
                if (messengerChrome) R.layout.item_messenger_date_header else R.layout.item_date_header
            ))
            TYPE_DIVIDER    -> DividerVH(inflate(R.layout.item_platform_divider))
            TYPE_AUDIO_SENT,
            TYPE_AUDIO_RECV -> AudioVH(inflate(R.layout.item_unified_audio))
            TYPE_IMAGE_SENT,
            TYPE_IMAGE_RECV -> ImageVH(inflate(R.layout.item_unified_image))
            TYPE_VIDEO_SENT,
            TYPE_VIDEO_RECV -> VideoVH(inflate(R.layout.item_unified_video))
            TYPE_DOC_SENT,
            TYPE_DOC_RECV   -> DocumentVH(inflate(R.layout.item_unified_document))
            else            -> TextVH(
                inflate(if (viewType == TYPE_TEXT_SENT) R.layout.item_unified_message_sent
                        else R.layout.item_unified_message_received)
            )
        }
        val time = holder.itemView.findViewById<TextView>(R.id.tvTime)
        (time?.parent as? LinearLayout)?.let { metadata ->
            val badge = TextView(parent.context).apply {
                id = R.id.unifiedSourceBadge
                setSingleLine()
                ellipsize = android.text.TextUtils.TruncateAt.END
                maxWidth = (148 * resources.displayMetrics.density).toInt()
                textSize = 10f
                val inset = (4 * resources.displayMetrics.density).toInt()
                setPadding(inset, 0, inset, 0)
                setBackgroundResource(R.drawable.archive_badge)
            }
            metadata.addView(badge, metadata.indexOfChild(time), LinearLayout.LayoutParams(-2, -2).apply {
                marginEnd = (4 * parent.resources.displayMetrics.density).toInt()
            })
        }
        return holder
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val row = holder.itemView
        when (val item = getItem(position)) {
            is UnifiedChatItem.DateHeader -> {
                (holder as DateVH).bind(item)
                style(row, bubbleOverride ?: ChatPlatform.MESSENGER)
                    .separator(row.findViewById(R.id.tvDate), regularWeight = messengerChrome)
            }
            is UnifiedChatItem.SourceDivider -> (row as TextView).text = item.label
            is UnifiedChatItem.MessageItem -> {
                val message = item.message
                when (holder) {
                    is TextVH -> holder.bind(message)
                    is AudioVH -> holder.bind(message)
                    is ImageVH -> holder.bind(message)
                    is VideoVH -> holder.bind(message)
                    is DocumentVH -> holder.bind(message)
                }
                fun stacksWith(index: Int): Boolean {
                    val neighbor = (currentList.getOrNull(index) as? UnifiedChatItem.MessageItem)?.message ?: return false
                    return neighbor.sourceId == message.sourceId && neighbor.isSent == message.isSent &&
                        neighbor.senderName == message.senderName &&
                        ChatBubbleStyle.sameGroup(neighbor.timestamp, message.timestamp)
                }

                val bubble = row.findViewById<View>(R.id.bubbleContainer) ?: row.findViewById(R.id.bubble)
                val deleted = message.isUnsent || (message.mediaType == UnifiedMediaType.NONE &&
                    isUnsentNotice(message.textContent, message.senderName))
                val style = style(row, bubbleOverride ?: message.platform).forNotice(deleted)
                val stackedAbove = stacksWith(position - 1)
                val stackedBelow = stacksWith(position + 1)
                val skin = bubbleOverride ?: message.platform
                row.findViewById<View>(R.id.tvAvatar)?.visibility =
                    if (skin != ChatPlatform.WHATSAPP && stackedBelow) View.INVISIBLE else View.VISIBLE
                val bubbleContent = when (message.mediaType) {
                    UnifiedMediaType.IMAGE, UnifiedMediaType.VIDEO -> ChatBubbleStyle.Content.VISUAL
                    UnifiedMediaType.AUDIO -> ChatBubbleStyle.Content.VOICE
                    else -> ChatBubbleStyle.Content.TEXT
                }
                style.bubble(row, bubble, message.isSent, stackedAbove, stackedBelow, bubbleContent)
                val timestamp = row.findViewById<TextView>(R.id.tvTime)
                style.time(timestamp, message.timestamp, message.isSent,
                    bareBubble = bubbleContent == ChatBubbleStyle.Content.VISUAL)
                val label = sourceLabels[message.sourceId] ?: message.platform.sourceName
                row.findViewById<TextView>(R.id.unifiedSourceBadge)?.apply {
                    val name = if (label.startsWith(message.platform.sourceName, ignoreCase = true)) label
                        else "${message.platform.sourceName} · $label"
                    text = if (message.id in starredIds) "★ $name" else name
                    setTextColor(timestamp.currentTextColor)
                    backgroundTintList = ColorStateList.valueOf(ColorUtils.setAlphaComponent(timestamp.currentTextColor, 24))
                }
                row.setOnLongClickListener { onStarMenu(message); true }
                bubble?.setOnLongClickListener { onStarMenu(message); true }
                row.findViewById<TextView>(R.id.tvText)?.setOnLongClickListener { onStarMenu(message); true }
                val hideSender = row.context.getSharedPreferences("settings", 0).getBoolean("hide_sender_name", false)
                row.findViewById<TextView>(R.id.tvSenderName)?.let {
                    if (stackedAbove || message.isSent || hideSender) it.visibility = View.GONE
                    if (!message.isSent && receivedName != null) it.text = receivedName
                    style.sender(it, false)
                    highlightChatMatches(it, searchQuery)
                }
                row.findViewById<TextView>(R.id.tvText)?.let {
                    if (deleted && !isWhatsAppDeletion(message.textContent)) it.text = style.unsentLabel(message.isSent)
                    val missedCall = ChatBubbleStyle.isMissedCall(message.textContent)
                    style.body(it, message.isSent, linkify = true, missedCall = missedCall)
                    style.messageNotice(it, message.isSent, deleted, missedCall)
                    highlightChatMatches(it, searchQuery)
                }
                val reply = row.findViewById<View>(R.id.unifiedReply)
                reply.visibility = if (message.reply == null) View.GONE else View.VISIBLE
                message.reply?.let { source ->
                    val sender = reply.findViewById<TextView>(R.id.unifiedReplySender)
                    val quote = reply.findViewById<TextView>(R.id.unifiedReplyQuote)
                    sender.text = source.senderName
                    quote.text = source.content
                    style.reply(reply, sender, quote, message.isSent)
                }
                val reactions = row.findViewById<TextView>(R.id.unifiedReactions)
                reactions.text = message.reactions.joinToString(" ")
                reactions.visibility = if (message.reactions.isEmpty()) View.GONE else View.VISIBLE
                style.reaction(reactions)
                row.findViewById<TextView>(R.id.tvFileName)?.let { style.body(it, message.isSent) }
                row.findViewById<TextView>(R.id.tvDuration)?.let { style.body(it, message.isSent) }
                row.findViewById<ImageView>(R.id.imgPhoto)?.let { style.mediaPreview(it, message.isSent) }
                row.findViewById<ImageView>(R.id.imgThumbnail)?.let { style.mediaPreview(it, message.isSent) }
                if (message.mediaType == UnifiedMediaType.AUDIO) {
                    val wave = row.findViewById<WaveformView>(R.id.waveformView)
                    wave.setSeed(message.mediaFileName?.hashCode() ?: message.timestamp.toInt())
                    style.voice(row.findViewById(R.id.btnPlay), wave, message.isSent)
                }
            }
        }
    }

    private fun style(view: View, platform: ChatPlatform) =
        styles.getOrPut(platform) { ChatBubbleStyle(view.context, ChatStylePreference.read(view.context).forSource(platform)) }

    // ── Date header ──────────────────────────────────────────────────────────

    inner class DateVH(view: View) : RecyclerView.ViewHolder(view) {
        private val tvDate: TextView = view.findViewById(R.id.tvDate)
        fun bind(item: UnifiedChatItem.DateHeader) { tvDate.text = item.dateLabel }
    }

    // ── Platform divider ─────────────────────────────────────────────────────

    private class DividerVH(view: View) : RecyclerView.ViewHolder(view)

    // ── Text message ─────────────────────────────────────────────────────────

    inner class TextVH(view: View) : RecyclerView.ViewHolder(view) {
        private val tvText: TextView = view.findViewById(R.id.tvText)
        private val tvAvatar: TextView? = view.findViewById(R.id.tvAvatar)
        private val tvSenderName: TextView? = view.findViewById(R.id.tvSenderName)

        fun bind(msg: UnifiedMessage) {
            tvText.text = msg.textContent ?: "[Message]"

            tvAvatar?.let {
                val initial = msg.senderName.firstOrNull { c -> c.isLetterOrDigit() }
                    ?.uppercaseChar()?.toString() ?: "?"
                style(itemView, bubbleOverride ?: msg.platform).senderAvatar(it, initial, avatarColorFor(msg.senderName))
            }
            tvSenderName?.text = msg.senderName
            tvSenderName?.visibility = View.VISIBLE
        }
    }

    // ── Audio ─────────────────────────────────────────────────────────────────

    inner class AudioVH(view: View) : RecyclerView.ViewHolder(view) {
        private val root: LinearLayout = view as LinearLayout
        private val bubble: LinearLayout = view.findViewById(R.id.bubble)
        private val tvSender: TextView = view.findViewById(R.id.tvSenderName)
        private val btnPlay: ImageButton = view.findViewById(R.id.btnPlay)
        private val tvDuration: TextView = view.findViewById(R.id.tvDuration)

        fun bind(msg: UnifiedMessage) {
            alignBubble(root, bubble, msg.isSent)

            tvSender.visibility = if (!msg.isSent) View.VISIBLE else View.GONE
            tvSender.text = msg.senderName
            tvDuration.text = msg.mediaFileName ?: "Voice message"

            val uriStr = msg.mediaUri
            if (uriStr != null) {
                btnPlay.isEnabled = true
                btnPlay.alpha = 1f
                tvDuration.text = audioLabel(itemView.context, uriStr, msg.mediaFileName)
                val isPlaying = currentPlayingUri() == uriStr
                btnPlay.setImageResource(
                    if (isPlaying) android.R.drawable.ic_media_pause
                    else android.R.drawable.ic_media_play
                )
                btnPlay.setOnClickListener {
                    if (currentPlayingUri() == uriStr) {
                        onStopAudio()
                    } else {
                        val uri = if (uriStr.startsWith("/")) Uri.fromFile(File(uriStr))
                                  else Uri.parse(uriStr)
                        onPlayAudio(uri)
                    }
                }
            } else {
                btnPlay.isEnabled = false
                btnPlay.alpha = 0.4f
                tvDuration.text = missingText(msg.mediaFileName)
                btnPlay.setOnClickListener(null)
            }
        }
    }

    // ── Image ─────────────────────────────────────────────────────────────────

    inner class ImageVH(view: View) : RecyclerView.ViewHolder(view) {
        private val root: LinearLayout = view as LinearLayout
        private val bubble: LinearLayout = view.findViewById(R.id.bubble)
        private val tvSender: TextView = view.findViewById(R.id.tvSenderName)
        private val imgPhoto: ImageView = view.findViewById(R.id.imgPhoto)
        private val tvMissing: TextView = view.findViewById(R.id.tvMissingMedia)

        fun bind(msg: UnifiedMessage) {
            alignBubble(root, bubble, msg.isSent)

            tvSender.visibility = if (!msg.isSent) View.VISIBLE else View.GONE
            tvSender.text = msg.senderName

            val uriStr = msg.mediaUri
            if (uriStr != null) {
                tvMissing.visibility = View.GONE
                imgPhoto.visibility = View.VISIBLE
                Glide.with(imgPhoto)
                    .load(toUri(uriStr))
                    .placeholder(R.drawable.ic_photo)
                    .error(R.drawable.ic_photo)
                    .transform(CenterCrop())
                    .into(imgPhoto)
                imgPhoto.setOnClickListener { onOpenImage(uriStr) }
            } else {
                Glide.with(imgPhoto).clear(imgPhoto)
                imgPhoto.setOnClickListener(null)
                imgPhoto.visibility = View.GONE
                tvMissing.text = missingText(msg.mediaFileName)
                tvMissing.visibility = View.VISIBLE
                imgPhoto.setImageResource(R.drawable.ic_photo)
            }
        }
    }

    // ── Video ─────────────────────────────────────────────────────────────────

    inner class VideoVH(view: View) : RecyclerView.ViewHolder(view) {
        private val root: LinearLayout = view as LinearLayout
        private val bubble: LinearLayout = view.findViewById(R.id.bubble)
        private val tvSender: TextView = view.findViewById(R.id.tvSenderName)
        private val imgThumbnail: ImageView = view.findViewById(R.id.imgThumbnail)
        private val btnOverlay: ImageView = view.findViewById(R.id.btnPlayOverlay)
        private val tvMissing: TextView = view.findViewById(R.id.tvMissingMedia)

        fun bind(msg: UnifiedMessage) {
            alignBubble(root, bubble, msg.isSent)

            tvSender.visibility = if (!msg.isSent) View.VISIBLE else View.GONE
            tvSender.text = msg.senderName

            val uriStr = msg.mediaUri
            if (uriStr != null) {
                tvMissing.visibility = View.GONE
                imgThumbnail.visibility = View.VISIBLE
                btnOverlay.visibility = View.VISIBLE
                Glide.with(imgThumbnail)
                    .load(toUri(uriStr))
                    .placeholder(R.drawable.ic_video)
                    .error(R.drawable.ic_video)
                    .transform(CenterCrop())
                    .into(imgThumbnail)
                itemView.setOnClickListener { onOpenVideo(uriStr) }
            } else {
                Glide.with(imgThumbnail).clear(imgThumbnail)
                imgThumbnail.visibility = View.GONE
                btnOverlay.visibility = View.GONE
                tvMissing.text = missingText(msg.mediaFileName)
                tvMissing.visibility = View.VISIBLE
                itemView.setOnClickListener(null)
            }
        }
    }

    // ── Document ──────────────────────────────────────────────────────────────

    inner class DocumentVH(view: View) : RecyclerView.ViewHolder(view) {
        private val root: LinearLayout = view as LinearLayout
        private val bubble: LinearLayout = view.findViewById(R.id.bubble)
        private val tvSender: TextView = view.findViewById(R.id.tvSenderName)
        private val tvFileName: TextView = view.findViewById(R.id.tvFileName)

        fun bind(msg: UnifiedMessage) {
            alignBubble(root, bubble, msg.isSent)

            tvSender.visibility = if (!msg.isSent) View.VISIBLE else View.GONE
            tvSender.text = msg.senderName
            tvFileName.text = if (msg.mediaUri == null) missingText(msg.mediaFileName)
            else msg.mediaFileName ?: "Document"
            itemView.setOnClickListener(if (msg.mediaUri != null) {
                View.OnClickListener { onOpenDocument(msg.mediaUri) }
            } else null)
        }
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private fun alignBubble(root: LinearLayout, bubble: LinearLayout, isSent: Boolean) {
        root.gravity = if (isSent) Gravity.END else Gravity.START
        (bubble.layoutParams as? LinearLayout.LayoutParams)?.gravity =
            if (isSent) Gravity.END else Gravity.START
    }

    private fun avatarColorFor(name: String): Int {
        val colors = intArrayOf(
            0xFFE57373.toInt(), 0xFFBA68C8.toInt(), 0xFF64B5F6.toInt(),
            0xFF4DB6AC.toInt(), 0xFF81C784.toInt(), 0xFFFFB74D.toInt(),
            0xFFFF8A65.toInt(), 0xFF90A4AE.toInt(), 0xFFF06292.toInt()
        )
        return colors[Math.abs(name.hashCode()) % colors.size]
    }

    private fun toUri(uriStr: String): Uri =
        if (uriStr.startsWith("/")) Uri.fromFile(File(uriStr)) else Uri.parse(uriStr)

    private fun missingText(fileName: String?): String =
        "Media file not found: ${fileName ?: "unknown file"}"

    private fun audioLabel(context: Context, uriStr: String, fallbackName: String?): String {
        val duration = try {
            val retriever = android.media.MediaMetadataRetriever()
            if (uriStr.startsWith("/")) retriever.setDataSource(uriStr)
            else retriever.setDataSource(context, Uri.parse(uriStr))
            val millis = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
            retriever.release()
            millis
        } catch (_: Exception) {
            null
        }
        return duration?.let { DateUtils.formatElapsedTime(it / 1000) }
            ?: fallbackName
            ?: "Voice message"
    }

    private class Diff : DiffUtil.ItemCallback<UnifiedChatItem>() {
        override fun areItemsTheSame(a: UnifiedChatItem, b: UnifiedChatItem) = when {
            a is UnifiedChatItem.DateHeader && b is UnifiedChatItem.DateHeader ->
                a.dateLabel == b.dateLabel
            a is UnifiedChatItem.SourceDivider && b is UnifiedChatItem.SourceDivider ->
                a.nextMessageId == b.nextMessageId
            a is UnifiedChatItem.MessageItem && b is UnifiedChatItem.MessageItem ->
                a.message.id == b.message.id
            else -> false
        }
        override fun areContentsTheSame(a: UnifiedChatItem, b: UnifiedChatItem) = a == b
    }

    companion object {
        const val TYPE_DATE      = 1
        const val TYPE_DIVIDER   = 2
        const val TYPE_TEXT_SENT = 3
        const val TYPE_TEXT_RECV = 4
        const val TYPE_AUDIO_SENT = 5
        const val TYPE_AUDIO_RECV = 6
        const val TYPE_IMAGE_SENT = 7
        const val TYPE_IMAGE_RECV = 8
        const val TYPE_VIDEO_SENT = 9
        const val TYPE_VIDEO_RECV = 10
        const val TYPE_DOC_SENT  = 11
        const val TYPE_DOC_RECV  = 12
    }
}
