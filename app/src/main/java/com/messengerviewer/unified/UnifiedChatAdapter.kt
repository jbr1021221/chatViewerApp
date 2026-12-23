package com.messengerviewer.unified

import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ImageSpan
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
import com.messengerviewer.isStandaloneWhatsAppEmoji
import com.messengerviewer.whatsappDisplayText
import com.messengerviewer.instagramDisplayText
import com.messengerviewer.isInstagramEdited
import com.messengerviewer.WhatsAppVoiceRow
import com.messengerviewer.VoiceNoteProgress
import com.messengerviewer.bindWhatsAppMediaPreview
import com.messengerviewer.readVoiceDuration
import com.messengerviewer.databinding.ItemWaCompactVoiceBinding
import kotlinx.coroutines.CoroutineScope
import com.messengerviewer.highlightChatMatches
import com.messengerviewer.isWhatsAppDeletion
import com.messengerviewer.isUnsentNotice
import com.messengerviewer.R
import com.messengerviewer.WaveformView
import java.io.File

internal class UnifiedChatAdapter(
    private val onPlayAudio: (Uri) -> Unit,
    private val onStopAudio: () -> Unit,
    private val currentPlayingUri: () -> String?,
    private val onOpenImage: (String) -> Unit,
    private val onOpenVideo: (String) -> Unit,
    private val onOpenDocument: (String) -> Unit,
    private val onStarMenu: (UnifiedMessage) -> Unit,
    private val voiceScope: CoroutineScope,
    private val whatsappVoiceProgress: (Uri) -> VoiceNoteProgress?,
    private val onWhatsAppVoice: (Uri) -> Unit,
    private val onWhatsAppSpeed: () -> Unit,
    private val onRelink: () -> Unit
) : ListAdapter<UnifiedChatItem, RecyclerView.ViewHolder>(Diff()) {

    var searchQuery = ""
    var groupSources: Set<String> = emptySet()
    var showSourceGlyph = false

    /**
     * One look for the whole chat (bubbles, headers, avatars). Null draws each message in its own
     * platform's look. Messages still group by their real platform and keep their source icon.
     */
    var lookPlatform: ChatPlatform? = null
    var starredIds: Set<String> = emptySet()
    var receivedName: String? = null

    private val styles = mutableMapOf<ChatPlatform, ChatBubbleStyle>()

    internal fun platformAt(position: Int) = platformAt(currentList, position)

    override fun getItemViewType(position: Int): Int {
        val item = getItem(position)
        val platform = lookPlatform ?: platformAt(position) ?: ChatPlatform.MESSENGER
        val rowType = when (item) {
            is UnifiedChatItem.DateHeader -> TYPE_DATE
            is UnifiedChatItem.SourceDivider -> TYPE_DIVIDER
            is UnifiedChatItem.MessageItem -> {
                val sent = item.message.isSent
                when (item.message.mediaType) {
                    UnifiedMediaType.AUDIO -> if (sent) TYPE_AUDIO_SENT else TYPE_AUDIO_RECV
                    UnifiedMediaType.IMAGE -> if (sent) TYPE_IMAGE_SENT else TYPE_IMAGE_RECV
                    UnifiedMediaType.VIDEO -> if (sent) TYPE_VIDEO_SENT else TYPE_VIDEO_RECV
                    UnifiedMediaType.FILE -> if (sent) TYPE_DOC_SENT else TYPE_DOC_RECV
                    UnifiedMediaType.NONE -> if (sent) TYPE_TEXT_SENT else TYPE_TEXT_RECV
                }
            }
        }
        return platform.ordinal * ROW_TYPES_PER_PLATFORM + rowType
    }

    override fun onCurrentListChanged(previousList: List<UnifiedChatItem>, currentList: List<UnifiedChatItem>) {
        if (previousList.isEmpty() || currentList.isEmpty()) return
        val previousPositions = previousList.withIndex().associate { it.value to it.index }
        currentList.forEachIndexed { index, item ->
            val old = previousPositions[item] ?: return@forEachIndexed
            val presentationChanged = when (item) {
                is UnifiedChatItem.MessageItem ->
                    previousList.messageAt(old - 1)?.id != currentList.messageAt(index - 1)?.id ||
                        previousList.messageAt(old + 1)?.id != currentList.messageAt(index + 1)?.id
                else -> platformAt(previousList, old) != platformAt(currentList, index)
            }
            if (presentationChanged) notifyItemChanged(index)
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        fun inflate(res: Int) = LayoutInflater.from(parent.context).inflate(res, parent, false)
        val platform = ChatPlatform.entries[viewType / ROW_TYPES_PER_PLATFORM]
        val rowType = viewType % ROW_TYPES_PER_PLATFORM
        return when (rowType) {
            TYPE_DATE -> DateVH(inflate(when (platform) {
                ChatPlatform.WHATSAPP -> R.layout.item_wa_date_header
                ChatPlatform.MESSENGER -> R.layout.item_messenger_date_header
                ChatPlatform.INSTAGRAM -> R.layout.item_date_header
            }))
            TYPE_DIVIDER    -> DividerVH(inflate(R.layout.item_platform_divider))
            TYPE_AUDIO_SENT,
            TYPE_AUDIO_RECV -> if (platform == ChatPlatform.WHATSAPP) WhatsAppVoiceRow(
                ItemWaCompactVoiceBinding.inflate(LayoutInflater.from(parent.context), parent, false),
                voiceScope, { readVoiceDuration(parent.context.applicationContext, it) }, whatsappVoiceProgress,
                onWhatsAppVoice, onWhatsAppSpeed
            ) else AudioVH(inflate(R.layout.item_unified_audio))
            TYPE_IMAGE_SENT,
            TYPE_IMAGE_RECV -> ImageVH(inflate(R.layout.item_unified_image))
            TYPE_VIDEO_SENT,
            TYPE_VIDEO_RECV -> VideoVH(inflate(R.layout.item_unified_video))
            TYPE_DOC_SENT,
            TYPE_DOC_RECV   -> DocumentVH(inflate(R.layout.item_unified_document))
            else            -> TextVH(
                inflate(if (rowType == TYPE_TEXT_SENT) R.layout.item_unified_message_sent
                        else R.layout.item_unified_message_received)
            )
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val row = holder.itemView
        when (val item = getItem(position)) {
            is UnifiedChatItem.DateHeader -> {
                (holder as DateVH).bind(item)
                style(row, lookPlatform ?: platformAt(position) ?: ChatPlatform.MESSENGER).separator(row.findViewById(R.id.tvDate))
            }
            is UnifiedChatItem.SourceDivider -> row.findViewById<TextView>(R.id.unifiedDividerLabel).apply {
                text = item.label
                style(row, lookPlatform ?: platformAt(position) ?: ChatPlatform.MESSENGER).separator(this, system = true)
            }
            is UnifiedChatItem.MessageItem -> {
                val message = item.message
                val platform = message.platform
                val look = lookPlatform ?: platform
                val isWhatsApp = look == ChatPlatform.WHATSAPP
                val emoji = isWhatsApp && message.mediaType == UnifiedMediaType.NONE &&
                    isStandaloneWhatsAppEmoji(whatsappDisplayText(message.textContent))
                when (holder) {
                    is TextVH -> holder.bind(message)
                    is AudioVH -> holder.bind(message)
                    is WhatsAppVoiceRow -> holder.bind(message.mediaUri?.let(::toUri), message.mediaFileName,
                        message.senderName, message.isSent, onRelink)
                    is ImageVH -> holder.bind(message)
                    is VideoVH -> holder.bind(message)
                    is DocumentVH -> holder.bind(message)
                }
                fun stacksWith(index: Int): Boolean {
                    val neighbor = currentList.messageAt(index) ?: return false
                    if (neighbor.platform != platform || neighbor.sourceId != message.sourceId) return false
                    if (isWhatsApp && (emoji || (neighbor.mediaType == UnifiedMediaType.NONE &&
                            isStandaloneWhatsAppEmoji(whatsappDisplayText(neighbor.textContent))))) return false
                    return neighbor.isSent == message.isSent &&
                        neighbor.senderName == message.senderName &&
                        ChatBubbleStyle.sameGroup(neighbor.timestamp, message.timestamp)
                }

                val bubble = row.findViewById<View>(R.id.bubbleContainer) ?: row.findViewById(R.id.bubble)
                val deleted = message.isUnsent || (message.mediaType == UnifiedMediaType.NONE &&
                    isUnsentNotice(message.textContent, message.senderName))
                val style = style(row, look).forNotice(deleted)
                val stackedAbove = stacksWith(position - 1)
                val stackedBelow = stacksWith(position + 1)
                row.findViewById<View>(R.id.tvAvatar)?.visibility = when {
                    isWhatsApp -> View.GONE
                    stackedBelow -> View.INVISIBLE
                    else -> View.VISIBLE
                }
                val bubbleContent = when (message.mediaType) {
                    UnifiedMediaType.IMAGE, UnifiedMediaType.VIDEO -> ChatBubbleStyle.Content.VISUAL
                    UnifiedMediaType.AUDIO -> ChatBubbleStyle.Content.VOICE
                    else -> ChatBubbleStyle.Content.TEXT
                }
                style.bubble(row, bubble, message.isSent, stackedAbove, stackedBelow, bubbleContent)
                val timestamp = row.findViewById<TextView>(R.id.tvTime)
                style.time(timestamp, message.timestamp, message.isSent,
                    bareBubble = bubbleContent == ChatBubbleStyle.Content.VISUAL)
                // Edited marks follow where the message came from, whatever look it is drawn in.
                when {
                    platform == ChatPlatform.WHATSAPP -> style.whatsappEditedTime(timestamp, message.textContent)
                    platform == ChatPlatform.INSTAGRAM && isInstagramEdited(message.textContent) ->
                        timestamp.text = row.context.getString(R.string.chat_wa_edited_time, timestamp.text)
                }
                timestamp.visibility = View.VISIBLE
                if (message.mediaType == UnifiedMediaType.NONE) {
                    timestamp.background = null
                    timestamp.setPadding(0, 0, 0, 0)
                    bubble.elevation = if (isWhatsApp) row.resources.displayMetrics.density else 0f
                }
                addSourceToTimestamp(timestamp, message)
                row.setOnLongClickListener { onStarMenu(message); true }
                bubble?.setOnLongClickListener { onStarMenu(message); true }
                row.findViewById<TextView>(R.id.tvText)?.setOnLongClickListener { onStarMenu(message); true }
                if (isWhatsApp) {
                    val star = View.OnLongClickListener { onStarMenu(message); true }
                    row.findViewById<View>(R.id.tvMissingMedia)?.setOnLongClickListener(star)
                    row.findViewById<View>(R.id.imgPhoto)?.setOnLongClickListener(star)
                    row.findViewById<View>(R.id.imgThumbnail)?.setOnLongClickListener(star)
                }
                val hideSender = row.context.getSharedPreferences("settings", 0).getBoolean("hide_sender_name", false)
                val sender: TextView? = row.findViewById<TextView>(R.id.tvSenderName) ?: row.findViewById<TextView>(R.id.tvSender)
                sender?.let {
                    if (stackedAbove || message.isSent || hideSender || (isWhatsApp && message.sourceId !in groupSources)) {
                        it.visibility = View.GONE
                    }
                    if (!message.isSent && receivedName != null) it.text = receivedName
                    (it.layoutParams as? ViewGroup.MarginLayoutParams)?.let { margins ->
                        val original = (it.getTag(R.id.unifiedSenderMargin) as? Int)
                            ?: margins.marginStart.also { start -> it.setTag(R.id.unifiedSenderMargin, start) }
                        val start = if (isWhatsApp) 0 else original
                        if (margins.marginStart != start) {
                            margins.marginStart = start
                            it.layoutParams = margins
                        }
                    }
                    style.sender(it, false)
                    highlightChatMatches(it, searchQuery)
                }
                row.findViewById<TextView>(R.id.tvText)?.let {
                    it.contentDescription = null
                    if (holder is TextVH && platform == ChatPlatform.WHATSAPP) it.text = whatsappDisplayText(message.textContent) ?: "[Message]"
                    if (holder is TextVH && platform == ChatPlatform.INSTAGRAM && isInstagramEdited(message.textContent))
                        it.text = instagramDisplayText(message.textContent)
                    if (deleted && !isWhatsAppDeletion(message.textContent)) it.text = style.unsentLabel(message.isSent)
                    val missedCall = ChatBubbleStyle.isMissedCall(message.textContent)
                    style.body(it, message.isSent, linkify = true, missedCall = missedCall)
                    style.messageNotice(it, message.isSent, deleted, missedCall)
                    highlightChatMatches(it, searchQuery)
                    (timestamp.parent as? LinearLayout)?.let { metadata ->
                        (metadata.layoutParams as? LinearLayout.LayoutParams)?.let { params ->
                            val original = (metadata.getTag(R.id.unifiedTimeGravity) as? Int)
                                ?: params.gravity.also { value -> metadata.setTag(R.id.unifiedTimeGravity, value) }
                            val gravity = if (isWhatsApp) Gravity.END else original
                            if (params.gravity != gravity) {
                                params.gravity = gravity
                                metadata.layoutParams = params
                            }
                        }
                    }
                    if (isWhatsApp && message.mediaType == UnifiedMediaType.NONE) {
                        if (emoji) style.whatsappEmoji(bubble, it, timestamp)
                        else style.whatsappTextTime(it, timestamp, sender, deleted)
                    }
                }
                val reply = row.findViewById<View>(R.id.unifiedReply)
                reply?.visibility = if (message.reply == null) View.GONE else View.VISIBLE
                message.reply?.takeIf { reply != null }?.let { source ->
                    val replyView = checkNotNull(reply)
                    val quotedSender = replyView.findViewById<TextView>(R.id.unifiedReplySender)
                    val quote = replyView.findViewById<TextView>(R.id.unifiedReplyQuote)
                    quotedSender.text = source.senderName
                    quote.text = source.content
                    style.reply(replyView, quotedSender, quote, message.isSent)
                }
                val reactions = row.findViewById<TextView>(R.id.unifiedReactions)
                reactions?.let {
                    it.text = message.reactions.joinToString(" ")
                    it.visibility = if (message.reactions.isEmpty()) View.GONE else View.VISIBLE
                    style.reaction(it)
                }
                row.findViewById<TextView>(R.id.tvFileName)?.let { style.body(it, message.isSent) }
                row.findViewById<TextView>(R.id.tvDuration)?.let { style.body(it, message.isSent) }
                row.findViewById<ImageView>(R.id.imgPhoto)?.let { style.mediaPreview(it, message.isSent) }
                row.findViewById<ImageView>(R.id.imgThumbnail)?.let { style.mediaPreview(it, message.isSent) }
                if (message.mediaType == UnifiedMediaType.AUDIO && holder !is WhatsAppVoiceRow) {
                    val wave = row.findViewById<WaveformView>(R.id.waveformView)
                    wave.setSeed(message.mediaFileName?.hashCode() ?: message.timestamp.toInt())
                    style.voice(row.findViewById(R.id.btnPlay), wave, message.isSent)
                }
            }
        }
    }

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        if (holder is WhatsAppVoiceRow) holder.recycle()
        super.onViewRecycled(holder)
    }

    fun refreshWhatsAppVoices(recyclerView: RecyclerView) {
        for (index in 0 until recyclerView.childCount) {
            (recyclerView.getChildViewHolder(recyclerView.getChildAt(index)) as? WhatsAppVoiceRow)?.render()
        }
    }

    private fun style(view: View, platform: ChatPlatform) =
        styles.getOrPut(platform) { ChatBubbleStyle(view.context, platform) }

    private fun addSourceToTimestamp(timestamp: TextView, message: UnifiedMessage) {
        val time = timestamp.text
        val starred = message.id in starredIds
        timestamp.contentDescription = if (showSourceGlyph) "${message.platform.sourceName} · $time" else null
        if (!showSourceGlyph && !starred) return
        timestamp.text = SpannableStringBuilder().apply {
            if (starred) append("★ ")
            if (showSourceGlyph) {
                val glyph = requireNotNull(timestamp.context.getDrawable(message.platform.sourceIcon)).mutate()
                val size = (12 * timestamp.resources.displayMetrics.density).toInt()
                glyph.setBounds(0, 0, size, size)
                glyph.setTint(ColorUtils.blendARGB(timestamp.currentTextColor, 0xFF75838D.toInt(), .35f))
                val start = length
                append(" ")
                setSpan(ImageSpan(glyph, ImageSpan.ALIGN_BASELINE), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                append(" ")
            }
            append(time)
        }
    }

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
                style(itemView, lookPlatform ?: msg.platform).senderAvatar(it, initial, avatarColorFor(msg.senderName))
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
            if (msg.platform == ChatPlatform.WHATSAPP) {
                bindWhatsAppMediaPreview(imgPhoto, tvMissing, null, uriStr?.let(::toUri),
                    { uriStr?.let(onOpenImage) }, onRelink)
                return
            }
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
            if (msg.platform == ChatPlatform.WHATSAPP) {
                bindWhatsAppMediaPreview(imgThumbnail, tvMissing, btnOverlay, uriStr?.let(::toUri),
                    { uriStr?.let(onOpenVideo) }, onRelink)
                return
            }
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
        private fun List<UnifiedChatItem>.messageAt(position: Int) =
            (getOrNull(position) as? UnifiedChatItem.MessageItem)?.message

        /** Headers and dividers follow the next message. A trailing header follows the last one. */
        internal fun platformAt(items: List<UnifiedChatItem>, position: Int): ChatPlatform? {
            if (position !in items.indices) return null
            for (index in position..items.lastIndex) {
                items.messageAt(index)?.let { return it.platform }
            }
            for (index in position - 1 downTo 0) {
                items.messageAt(index)?.let { return it.platform }
            }
            return null
        }

        private const val ROW_TYPES_PER_PLATFORM = 32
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
