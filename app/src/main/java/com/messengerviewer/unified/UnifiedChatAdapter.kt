package com.messengerviewer.unified

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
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
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.bitmap.CenterCrop
import com.messengerviewer.R
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class UnifiedChatAdapter(
    private val onPlayAudio: (Uri) -> Unit,
    private val onStopAudio: () -> Unit,
    private val currentPlayingUri: () -> String?,
    private val onOpenImage: (String) -> Unit,
    private val onOpenVideo: (String) -> Unit,
    private val onOpenDocument: (String) -> Unit
) : ListAdapter<UnifiedChatItem, RecyclerView.ViewHolder>(Diff()) {

    private val timeFmt = SimpleDateFormat("h:mm a", Locale.getDefault())
    private var density = 0f

    override fun getItemViewType(position: Int): Int {
        return when (val item = getItem(position)) {
            is UnifiedChatItem.DateHeader -> TYPE_DATE
            is UnifiedChatItem.PlatformDivider -> TYPE_DIVIDER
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
        if (density == 0f) density = parent.context.resources.displayMetrics.density
        fun inflate(res: Int) = LayoutInflater.from(parent.context).inflate(res, parent, false)
        return when (viewType) {
            TYPE_DATE       -> DateVH(inflate(R.layout.item_date_header))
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
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = getItem(position)) {
            is UnifiedChatItem.DateHeader     -> (holder as DateVH).bind(item)
            is UnifiedChatItem.PlatformDivider -> (holder as DividerVH).bind(item)
            is UnifiedChatItem.MessageItem    -> when (holder) {
                is TextVH     -> holder.bind(item.message)
                is AudioVH    -> holder.bind(item.message)
                is ImageVH    -> holder.bind(item.message)
                is VideoVH    -> holder.bind(item.message)
                is DocumentVH -> holder.bind(item.message)
                else -> Unit
            }
        }
    }

    // ── Date header ──────────────────────────────────────────────────────────

    inner class DateVH(view: View) : RecyclerView.ViewHolder(view) {
        private val tvDate: TextView = view.findViewById(R.id.tvDate)
        fun bind(item: UnifiedChatItem.DateHeader) { tvDate.text = item.dateLabel }
    }

    // ── Platform divider ─────────────────────────────────────────────────────

    inner class DividerVH(view: View) : RecyclerView.ViewHolder(view) {
        private val tvLabel: TextView = view.findViewById(R.id.tvPlatformLabel)
        fun bind(item: UnifiedChatItem.PlatformDivider) {
            tvLabel.text = item.label
            try { tvLabel.setTextColor(Color.parseColor(item.colorHex)) } catch (_: Exception) {}
        }
    }

    // ── Text message ─────────────────────────────────────────────────────────

    inner class TextVH(view: View) : RecyclerView.ViewHolder(view) {
        private val bubble: ViewGroup = view.findViewById(R.id.bubbleContainer)
        private val tvText: TextView = view.findViewById(R.id.tvText)
        private val tvTime: TextView = view.findViewById(R.id.tvTime)
        private val ivPlatform: ImageView = view.findViewById(R.id.ivPlatform)
        private val tvAvatar: TextView? = view.findViewById(R.id.tvAvatar)
        private val tvSenderName: TextView? = view.findViewById(R.id.tvSenderName)

        fun bind(msg: UnifiedMessage) {
            tvText.text = msg.textContent ?: "[Message]"
            tvText.setTextColor(getTextColor(msg.platform, msg.isSent))
            tvTime.text = timeFmt.format(Date(msg.timestamp))
            ivPlatform.setImageResource(getPlatformIcon(msg.platform))
            bubble.background = bubbleBg(getBubbleColor(msg.platform, msg.isSent), msg.isSent)

            tvAvatar?.let {
                val initial = msg.senderName.firstOrNull { c -> c.isLetterOrDigit() }
                    ?.uppercaseChar()?.toString() ?: "?"
                it.text = initial
                (it.background.mutate() as? GradientDrawable)?.setColor(avatarColorFor(msg.senderName))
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
        private val tvTime: TextView = view.findViewById(R.id.tvTime)
        private val ivPlatform: ImageView = view.findViewById(R.id.ivPlatform)

        fun bind(msg: UnifiedMessage) {
            alignBubble(root, bubble, msg.isSent)
            bubble.background = bubbleBg(getBubbleColor(msg.platform, msg.isSent), msg.isSent)

            tvSender.visibility = if (!msg.isSent) View.VISIBLE else View.GONE
            tvSender.text = msg.senderName
            tvTime.text = timeFmt.format(Date(msg.timestamp))
            ivPlatform.setImageResource(getPlatformIcon(msg.platform))
            tvDuration.text = msg.mediaFileName ?: "Voice message"
            tvDuration.setTextColor(getTextColor(msg.platform, msg.isSent))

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
        private val tvTime: TextView = view.findViewById(R.id.tvTime)
        private val ivPlatform: ImageView = view.findViewById(R.id.ivPlatform)

        fun bind(msg: UnifiedMessage) {
            alignBubble(root, bubble, msg.isSent)
            bubble.background = bubbleBg(getBubbleColor(msg.platform, msg.isSent), msg.isSent)

            tvSender.visibility = if (!msg.isSent) View.VISIBLE else View.GONE
            tvSender.text = msg.senderName
            tvTime.text = timeFmt.format(Date(msg.timestamp))
            ivPlatform.setImageResource(getPlatformIcon(msg.platform))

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
                imgPhoto.setImageResource(R.drawable.ic_photo)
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
        private val tvTime: TextView = view.findViewById(R.id.tvTime)
        private val ivPlatform: ImageView = view.findViewById(R.id.ivPlatform)

        fun bind(msg: UnifiedMessage) {
            alignBubble(root, bubble, msg.isSent)
            bubble.background = bubbleBg(getBubbleColor(msg.platform, msg.isSent), msg.isSent)

            tvSender.visibility = if (!msg.isSent) View.VISIBLE else View.GONE
            tvSender.text = msg.senderName
            tvTime.text = timeFmt.format(Date(msg.timestamp))
            ivPlatform.setImageResource(getPlatformIcon(msg.platform))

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
                imgThumbnail.setImageResource(R.drawable.ic_video)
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
        private val tvTime: TextView = view.findViewById(R.id.tvTime)
        private val ivPlatform: ImageView = view.findViewById(R.id.ivPlatform)

        fun bind(msg: UnifiedMessage) {
            alignBubble(root, bubble, msg.isSent)
            bubble.background = bubbleBg(getBubbleColor(msg.platform, msg.isSent), msg.isSent)

            tvSender.visibility = if (!msg.isSent) View.VISIBLE else View.GONE
            tvSender.text = msg.senderName
            tvTime.text = timeFmt.format(Date(msg.timestamp))
            ivPlatform.setImageResource(getPlatformIcon(msg.platform))
            tvFileName.text = if (msg.mediaUri == null) missingText(msg.mediaFileName)
            else msg.mediaFileName ?: "Document"
            tvFileName.setTextColor(getTextColor(msg.platform, msg.isSent))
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

    private fun getBubbleColor(platform: ChatPlatform, isSent: Boolean): Int = when (platform) {
        ChatPlatform.MESSENGER -> if (isSent) Color.parseColor("#0084FF") else Color.parseColor("#E4E6EB")
        ChatPlatform.WHATSAPP  -> if (isSent) Color.parseColor("#DCF8C6") else Color.parseColor("#FFFFFF")
        ChatPlatform.INSTAGRAM -> if (isSent) Color.parseColor("#C13584") else Color.parseColor("#F0E6FF")
    }

    private fun getTextColor(platform: ChatPlatform, isSent: Boolean): Int = when {
        platform == ChatPlatform.MESSENGER && isSent -> Color.WHITE
        platform == ChatPlatform.INSTAGRAM && isSent -> Color.WHITE
        else -> Color.parseColor("#1A1A1A")
    }

    private fun getPlatformIcon(platform: ChatPlatform): Int = when (platform) {
        ChatPlatform.MESSENGER -> R.drawable.ic_messenger
        ChatPlatform.WHATSAPP  -> R.drawable.ic_whatsapp
        ChatPlatform.INSTAGRAM -> R.drawable.ic_instagram
    }

    private fun bubbleBg(color: Int, isSent: Boolean): GradientDrawable {
        val d = if (density > 0f) density else 2.5f
        val r = 18f * d
        val s = 5f * d
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadii = if (isSent) floatArrayOf(r, r, r, r, s, s, r, r)
                          else        floatArrayOf(r, r, r, r, r, r, s, s)
            setColor(color)
        }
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
            a is UnifiedChatItem.PlatformDivider && b is UnifiedChatItem.PlatformDivider ->
                a.label == b.label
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
