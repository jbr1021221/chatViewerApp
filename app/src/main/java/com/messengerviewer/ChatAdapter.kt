package com.messengerviewer

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.Patterns
import android.text.format.DateUtils
import androidx.core.content.ContextCompat
import androidx.core.widget.TextViewCompat
import androidx.lifecycle.viewModelScope
import android.net.Uri
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import android.view.Gravity
import android.widget.FrameLayout
import com.messengerviewer.unified.ChatPlatform
import com.messengerviewer.instagram.hasInstagramShareCard
import com.messengerviewer.instagram.instagramShareCaption
import com.messengerviewer.instagram.instagramShareFallbackTitle
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

class ChatAdapter(
    private val viewModel: ConversationViewModel,
    private val hideSenderName: Boolean = false,
    private val theme: Int = ThemeHelper.THEME_UILILY,
    private val chatPlatform: ChatPlatform = ChatPlatform.MESSENGER
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    var searchQuery: String = ""

    var currentList: List<ChatItem> = emptyList()
        private set

    fun submitList(newItems: List<ChatItem>, commitCallback: (() -> Unit)? = null) {
        currentList = newItems
        notifyDataSetChanged()
        commitCallback?.invoke()
    }

    override fun getItemCount() = currentList.size

    fun getItem(position: Int) = currentList[position]

    companion object {
        const val VIEW_DATE = 0
        const val VIEW_MESSAGE = 1
        private val visualImageExtensions = setOf("jpg", "jpeg", "png", "gif", "webp")
        private val visualVideoExtensions = setOf("mp4", "mov", "avi", "mkv", "3gp")
        private val audioExtensions = setOf("mp3", "m4a", "aac", "ogg", "wav", "opus", "aiff")
    }

    override fun getItemViewType(position: Int) = when (getItem(position)) {
        is ChatItem.DateHeader -> VIEW_DATE
        is ChatItem.MessageItem -> VIEW_MESSAGE
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            VIEW_DATE -> DateHeaderViewHolder(inflater.inflate(
                when {
                    viewModel.isInstagramArchive -> R.layout.item_instagram_archive_date
                    chatPlatform == ChatPlatform.MESSENGER -> R.layout.item_messenger_date_header
                    else -> R.layout.item_date_header
                }, parent, false
            ))
            else -> MessageViewHolder(inflater.inflate(R.layout.item_message_modern, parent, false), theme)
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = getItem(position)) {
            is ChatItem.DateHeader -> (holder as DateHeaderViewHolder).bind(item)
            is ChatItem.MessageItem -> {
                fun stacksWith(index: Int): Boolean {
                    val neighbor = currentList.getOrNull(index) as? ChatItem.MessageItem ?: return false
                    return neighbor.isSent == item.isSent &&
                        neighbor.message.effectiveSenderName == item.message.effectiveSenderName &&
                        ChatBubbleStyle.sameGroup(neighbor.message.effectiveTimestamp, item.message.effectiveTimestamp)
                }
                (holder as MessageViewHolder).bind(item, stacksWith(position - 1), stacksWith(position + 1))
            }
        }
    }

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        if (holder is MessageViewHolder) holder.clearMedia()
        super.onViewRecycled(holder)
    }

    fun refreshVisibleVoiceRows(list: RecyclerView) {
        for (index in 0 until list.childCount) {
            (list.getChildViewHolder(list.getChildAt(index)) as? MessageViewHolder)?.refreshVoice()
        }
    }

    inner class DateHeaderViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val tvDate: TextView = view.findViewById(R.id.tvDate)
        private val style = ChatBubbleStyle(view.context, chatPlatform, standaloneInstagram = viewModel.isInstagramArchive)

        fun bind(item: ChatItem.DateHeader) {
            tvDate.text = if (chatPlatform == ChatPlatform.MESSENGER)
                item.dateText.replace(" · ", ", ") else item.dateText
            if (viewModel.isInstagramArchive) style.separator(tvDate, regularWeight = true)
            else style.separator(tvDate)
        }
    }

    inner class MessageViewHolder(view: View, private val theme: Int) : RecyclerView.ViewHolder(view) {
        private val column: LinearLayout = view.findViewById(R.id.messageColumn)
        private val metadata: LinearLayout = view.findViewById(R.id.messageMetadata)
        private val imageRequests = mutableListOf<ImageView>()
        private val mediaJobs = mutableListOf<Job>()

        private val tvAvatar: TextView = view.findViewById(R.id.tvAvatar)
        private val tvSender: TextView = view.findViewById(R.id.tvSender)
        private val tvContent: TextView = view.findViewById(R.id.tvContent)
        private val tvTime: TextView = view.findViewById(R.id.tvTime)
        private val tvReactions: TextView = view.findViewById(R.id.tvReactions)
        private val mediaContainer: LinearLayout = view.findViewById(R.id.mediaContainer)
        private val bubbleContainer: LinearLayout = view.findViewById(R.id.bubbleContainer)
        private val repliedToContainer: LinearLayout? = view.findViewById(R.id.repliedToContainer)
        private val tvRepliedSender: TextView? = view.findViewById(R.id.tvRepliedSender)
        private val tvRepliedContent: TextView? = view.findViewById(R.id.tvRepliedContent)
        private val ivStar: ImageView? = view.findViewById(R.id.ivStar)

        private val style = ChatBubbleStyle(view.context, chatPlatform, standaloneInstagram = viewModel.isInstagramArchive)

        fun bind(item: ChatItem.MessageItem, stackedAbove: Boolean, stackedBelow: Boolean) {
            val msg = item.message
            val ctx = itemView.context

            tvSender.text = msg.effectiveSenderName

            clearMedia()
            val deleted = msg.isUnsent || (!msg.hasMedia() && isUnsentNotice(msg.textContent, msg.effectiveSenderName))
            val shareCard = viewModel.isInstagramArchive && !deleted && msg.hasInstagramShareCard()
            val bubbleStyle = style.forNotice(deleted)
            val callDuration = msg.callDurationSeconds.takeIf { viewModel.isInstagramArchive }
            val text = when {
                deleted -> bubbleStyle.unsentLabel(item.isSent)
                callDuration == 0L -> ctx.getString(R.string.instagram_missed_call)
                callDuration != null -> ctx.getString(R.string.instagram_call_duration, DateUtils.formatElapsedTime(callDuration))
                else -> msg.textContent
            }
            val messenger = chatPlatform == ChatPlatform.MESSENGER
            val emojiOnly = messenger && text != null && isStandaloneMessengerEmoji(text) &&
                !msg.hasMedia() && msg.repliedTo == null
            val archivedLink = if (!shareCard && !msg.isUnsent && msg.type.equals("link", ignoreCase = true)) {
                findArchivedLink(text)
            } else null
            tvContent.visibility = if (!shareCard && archivedLink == null && (!text.isNullOrEmpty() || msg.type == "link")) View.VISIBLE else View.GONE
            tvContent.text = text.orEmpty().ifEmpty {
                if (msg.type == "link" && archivedLink == null) ctx.getString(R.string.messenger_unavailable_link) else ""
            }
            val missedCall = callDuration == 0L || ChatBubbleStyle.isMissedCall(text)
            bubbleStyle.body(tvContent, item.isSent, linkify = archivedLink == null && !deleted, missedCall = missedCall)
            bubbleStyle.messageNotice(tvContent, item.isSent, deleted, missedCall)
            if (!deleted && callDuration != null && !missedCall) {
                val icon = ctx.getDrawable(R.drawable.chat_call)?.mutate()?.apply {
                    setTint(tvContent.currentTextColor)
                }
                tvContent.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, null, null, null)
            }
            if (emojiOnly) {
                tvContent.textSize = 32f
                TextViewCompat.setLineHeight(tvContent, dp(36))
            }
            highlightChatMatches(tvContent, searchQuery)

            val reactionsText = msg.reactions.orEmpty().map { it.reaction }.filter { it.isNotBlank() }.distinct().joinToString(" ")
            tvReactions.visibility = if (reactionsText.isNotEmpty()) View.VISIBLE else View.GONE
            tvReactions.text = reactionsText
            style.reaction(tvReactions)
            if (messenger) {
                tvReactions.background = GradientDrawable().apply {
                    setColor(color(R.color.stitch_msg_background))
                    setStroke(dp(1), color(R.color.stitch_msg_received))
                    cornerRadius = dp(24).toFloat()
                }
            }

            // Reply UI
            repliedToContainer?.let { container ->
                val reply = msg.repliedTo
                if (reply != null) {
                    container.visibility = View.VISIBLE
                    tvRepliedSender?.text = reply.senderName
                    tvRepliedContent?.text = reply.content
                    style.reply(container, tvRepliedSender, tvRepliedContent, item.isSent)
                    
                    // Jump to original message logic
                    // We look for a message with the same content/sender as the reply
                    // This is an approximation since IDs aren't always clear
                    container.setOnClickListener {
                        viewModel.allMessages.value?.find { 
                            it.effectiveSenderName == reply.senderName && 
                            it.textContent == reply.content 
                        }?.let { original ->
                            viewModel.performJump(original.effectiveTimestamp)
                        }
                    }
                } else {
                    container.visibility = View.GONE
                }
            }

            // Star UI
            ivStar?.visibility = if (item.isStarred) View.VISIBLE else View.GONE

            bubbleContainer.setOnLongClickListener {
                val themed = androidx.appcompat.view.ContextThemeWrapper(ctx, R.style.ChatPopupTheme)
                val menu = androidx.appcompat.widget.PopupMenu(themed, it)
                val label = if (item.isStarred) R.string.chat_unstar else R.string.chat_star
                menu.menu.add(label).setIcon(R.drawable.ic_star)
                menu.setForceShowIcon(true)
                menu.setOnMenuItemClickListener {
                    viewModel.toggleStar(ctx, msg.effectiveTimestamp)
                    true
                }
                menu.show()
                true
            }

            val rootLayout = itemView as LinearLayout

            rootLayout.layoutDirection = if (item.isSent) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            column.layoutDirection = View.LAYOUT_DIRECTION_LTR
            bubbleContainer.layoutDirection = View.LAYOUT_DIRECTION_LTR
            tvSender.visibility = if (item.isSent || hideSenderName || stackedAbove) View.GONE else View.VISIBLE
            tvAvatar.visibility = if (item.isSent) View.GONE else if (stackedBelow) View.INVISIBLE else View.VISIBLE
            style.sender(tvSender, item.isSent)
            if (messenger) {
                TextViewCompat.setTextAppearance(tvSender, R.style.TextAppearance_Stitch_LabelSm)
                tvSender.setTextColor(color(R.color.stitch_msg_secondary))
            }
            highlightChatMatches(tvSender, searchQuery)
            if (!item.isSent && viewModel.isInstagramArchive) {
                tvAvatar.text = null
                tvAvatar.backgroundTintList = null
                tvAvatar.setBackgroundResource(R.drawable.ic_instagram_archive_person)
            } else if (!item.isSent) {
                style.senderAvatar(tvAvatar, item.senderInitial.uppercase(),
                    ThemeHelper.getAvatarColor(msg.effectiveSenderName, theme != ThemeHelper.THEME_UILILY))
            }

            var visualCount = 0
            var voiceCount = 0
            if (!msg.isUnsent) for (attachment in msg.getAllMediaItems()) {
                val rawUri = attachment.effectiveUri
                val extension = rawUri.substringBefore('?').substringAfterLast('.', "").lowercase(Locale.ROOT)
                val resolved = viewModel.resolveMediaUri(rawUri)
                when {
                    viewModel.isInstagramArchive && attachment in msg.effectiveAudioFiles.orEmpty() -> {
                        addAudio(resolved, item.isSent)
                        voiceCount++
                    }
                    viewModel.isInstagramArchive && attachment in msg.videos.orEmpty() -> {
                        addVisual(resolved, video = true, thumbnailUri = attachment.thumbnail?.uri)
                        visualCount++
                    }
                    extension in visualImageExtensions -> {
                        addVisual(resolved, video = false, thumbnailUri = attachment.thumbnail?.uri)
                        visualCount++
                    }
                    extension in visualVideoExtensions -> {
                        if (extension == "mp4" && resolved != null && !viewModel.isMp4Video(resolved)) {
                            addAudio(resolved, item.isSent)
                            voiceCount++
                        } else {
                            addVisual(resolved, video = true, thumbnailUri = attachment.thumbnail?.uri)
                            visualCount++
                        }
                    }
                    extension in audioExtensions -> {
                        addAudio(resolved, item.isSent)
                        voiceCount++
                    }
                    else -> addAttachmentLabel(resolved, item.isSent)
                }
            }

            archivedLink?.let { addLinkCard(it, text.orEmpty(), item.isSent) }
            if (shareCard) {
                addInstagramShareCard(msg, item.isSent)
                visualCount++
            }
            if (viewModel.isInstagramArchive && msg.isAttachmentOmitted && !shareCard) {
                val caption = TextView(ctx).apply {
                    TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Stitch_LabelSm)
                    setText(R.string.instagram_attachment_omitted)
                    setTextColor(color(if (item.isSent) R.color.instagram_attachment_caption_sent else R.color.chat_ig_on_surface_muted))
                    maxWidth = tvContent.maxWidth
                }
                mediaContainer.addView(caption)
            }
            mediaContainer.visibility = if (mediaContainer.childCount > 0) View.VISIBLE else View.GONE

            val hasOnlyMedia = tvContent.visibility != View.VISIBLE && msg.repliedTo == null &&
                mediaContainer.childCount > 0
            val bubbleType = when {
                hasOnlyMedia && visualCount == mediaContainer.childCount -> ChatBubbleStyle.Content.VISUAL
                hasOnlyMedia && voiceCount == 1 && mediaContainer.childCount == 1 -> ChatBubbleStyle.Content.VOICE
                else -> ChatBubbleStyle.Content.TEXT
            }
            bubbleStyle.bubble(rootLayout, bubbleContainer, item.isSent, stackedAbove, stackedBelow, bubbleType)
            if (emojiOnly) {
                bubbleContainer.background = null
                tvContent.setTextColor(color(R.color.stitch_msg_secondary))
                bubbleContainer.setPadding(dp(4), dp(2), dp(4), dp(2))
            }
            val inlineNoticeTime = deleted && chatPlatform == ChatPlatform.WHATSAPP
            tvTime.visibility = if (messenger || inlineNoticeTime || viewModel.isInstagramArchive) View.GONE else View.VISIBLE
            metadata.visibility = if (tvTime.visibility == View.VISIBLE || item.isStarred) View.VISIBLE else View.GONE
            bubbleStyle.time(tvTime, msg.effectiveTimestamp, item.isSent, bareBubble = true)
            if (inlineNoticeTime) tvContent.appendInlineTime(tvTime, deleted = true)
            bubbleContainer.contentDescription = if (messenger) {
                val label = text ?: if (voiceCount > 0) ctx.getString(R.string.play_whatsapp_voice) else ""
                listOf(label, tvTime.text.toString()).filter(String::isNotEmpty).joinToString(", ")
                    .ifEmpty { null }
            } else null
        }

        private fun addInstagramShareCard(message: Message, sent: Boolean) {
            val ctx = itemView.context
            val width = minOf(dp(240), (ctx.resources.displayMetrics.widthPixels * .62f).roundToInt())
            val height = (width * 1.55f).roundToInt()
            val caption = instagramShareCaption(message.shareText)
            val owner = message.shareOwner.orEmpty().trim().trimStart('@')
            val title = if (owner.isNotBlank()) "@$owner" else message.instagramShareFallbackTitle()

            val card = FrameLayout(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(width, height)
                background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(0xFF392A50.toInt(), 0xFF111015.toInt())).apply {
                    cornerRadius = dp(16).toFloat()
                }
                clipToOutline = true
                contentDescription = listOf(title, caption.take(80)).filter(String::isNotBlank).joinToString(", ")
                setOnClickListener { (ctx as? MainActivity)?.showInstagramReel(message) }
                setOnLongClickListener { bubbleContainer.performLongClick() }
            }

            val top = LinearLayout(ctx).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(12), dp(12), 0)
            }
            top.addView(ImageView(ctx).apply {
                setImageResource(R.drawable.ic_instagram_archive_person)
            }, LinearLayout.LayoutParams(dp(26), dp(26)))
            top.addView(TextView(ctx).apply {
                text = title
                setTextColor(Color.WHITE)
                textSize = 13f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
            card.addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))

            card.addView(ImageView(ctx).apply {
                setImageResource(if (message.shareKind == com.messengerviewer.instagram.InstagramShareKind.POST)
                    R.drawable.ic_photo else R.drawable.ic_instagram_reel_play)
                imageTintList = ColorStateList.valueOf(Color.WHITE)
                setPadding(dp(8), dp(8), dp(8), dp(8))
            }, FrameLayout.LayoutParams(dp(62), dp(62), Gravity.CENTER))

            if (caption.isNotBlank()) {
                card.addView(TextView(ctx).apply {
                    text = caption
                    setTextColor(Color.WHITE)
                    textSize = 13f
                    maxLines = 4
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setPadding(dp(12), dp(26), dp(12), dp(12))
                    background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                        intArrayOf(Color.TRANSPARENT, 0xD9000000.toInt()))
                }, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
            }

            fun decorativeIcon(drawable: Int) = ImageView(ctx).apply {
                setImageResource(drawable)
                imageTintList = ColorStateList.valueOf(Color.WHITE)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(0xFF77737C.toInt())
                }
                setPadding(dp(8), dp(8), dp(8), dp(8))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            val actions = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                addView(decorativeIcon(R.drawable.chat_send), LinearLayout.LayoutParams(dp(36), dp(36)))
                addView(decorativeIcon(R.drawable.ic_instagram_remix), LinearLayout.LayoutParams(dp(36), dp(36)).apply {
                    topMargin = dp(8)
                })
            }
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutDirection = View.LAYOUT_DIRECTION_LTR
            }
            val actionParams = LinearLayout.LayoutParams(dp(36), -2)
            val cardParams = LinearLayout.LayoutParams(width, height)
            if (sent) {
                actionParams.marginEnd = dp(8)
                row.addView(actions, actionParams)
                row.addView(card, cardParams)
            } else {
                actionParams.marginStart = dp(8)
                row.addView(card, cardParams)
                row.addView(actions, actionParams)
            }
            mediaContainer.addView(row)
        }

        private fun addVisual(resolved: String?, video: Boolean, thumbnailUri: String?) {
            val ctx = itemView.context
            val width = dp(if (video) 192 else 224)
            val height = dp(if (video) 144 else 190)
            val frame = FrameLayout(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(width, height).apply {
                    if (mediaContainer.childCount > 0) topMargin = dp(2)
                }
            }
            style.mediaPreview(frame, false)
            val placeholder = if (video) R.drawable.ic_video_placeholder else R.drawable.ic_image_placeholder
            val image = ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageResource(placeholder)
            }
            frame.addView(image, FrameLayout.LayoutParams(-1, -1))
            if (resolved == null) {
                frame.contentDescription = ctx.getString(R.string.messenger_media_unavailable)
                image.visibility = View.GONE
                val missing = TextView(ctx).apply {
                    setText(R.string.chat_missing_media)
                    setTextColor(ChatChrome(ctx, chatPlatform).text)
                    gravity = Gravity.CENTER
                    setCompoundDrawablesRelativeWithIntrinsicBounds(0, R.drawable.ic_warning, 0, 0)
                    compoundDrawablePadding = dp(8)
                }
                frame.addView(missing, FrameLayout.LayoutParams(-1, -1))
            } else {
                val thumbnail = thumbnailUri?.let(viewModel::resolveMediaUri) ?: resolved
                Glide.with(image).load(Uri.parse(thumbnail)).centerCrop()
                    .placeholder(placeholder).error(placeholder).into(image)
                imageRequests.add(image)
                frame.contentDescription = ctx.getString(if (video) R.string.play_archived_video else R.string.messenger_view_attachment)
                frame.setOnClickListener {
                    if (video) {
                        ctx.startActivity(Intent(ctx, VideoPlayerActivity::class.java).putExtra("uri", resolved))
                    } else {
                        ctx.startActivity(Intent(ctx, ImageViewerActivity::class.java).apply {
                            putExtra("uri", resolved)
                            putStringArrayListExtra("uris", ArrayList(viewModel.getAllMediaUris(ctx)))
                        })
                    }
                }
                if (video) {
                    val play = ImageView(ctx).apply {
                        setImageResource(R.drawable.ic_play)
                        imageTintList = ColorStateList.valueOf(Color.WHITE)
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(0x99000000.toInt())
                        }
                        setPadding(dp(8), dp(8), dp(8), dp(8))
                    }
                    frame.addView(play, FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER))
                    val duration = TextView(ctx).apply {
                        TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Stitch_LabelSm)
                        setTextColor(Color.WHITE)
                        background = GradientDrawable().apply { cornerRadius = dp(8).toFloat(); setColor(0x99000000.toInt()) }
                        setPadding(dp(5), dp(2), dp(5), dp(2))
                        visibility = View.GONE
                    }
                    frame.addView(duration, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply {
                        bottomMargin = dp(6)
                        marginStart = dp(8)
                    })
                    mediaJobs += viewModel.viewModelScope.launch {
                        val ms = viewModel.mediaDuration(ctx, resolved)
                        if (ms > 0) {
                            duration.text = durationLabel(ms)
                            duration.visibility = View.VISIBLE
                        }
                    }
                }
            }
            frame.setOnLongClickListener { bubbleContainer.performLongClick() }
            mediaContainer.addView(frame)
        }

        private fun addAudio(resolved: String?, sent: Boolean) {
            val ctx = itemView.context
            val voice = LayoutInflater.from(ctx).inflate(R.layout.item_messenger_voice, mediaContainer, false)
            val play = voice.findViewById<ImageButton>(R.id.btnPlay)
            val duration = voice.findViewById<TextView>(R.id.tvDuration)
            val waveform = voice.findViewById<WaveformView>(R.id.waveform)
            val tint = if (sent && chatPlatform != ChatPlatform.WHATSAPP) Color.WHITE else
                color(if (chatPlatform == ChatPlatform.WHATSAPP) R.color.stitch_wa_secondary else R.color.stitch_msg_text)
            play.imageTintList = ColorStateList.valueOf(tint)
            duration.setTextColor(tint)
            waveform.setWaveColor(androidx.core.graphics.ColorUtils.setAlphaComponent(tint, 110))
            if (viewModel.isInstagramArchive) instagramVoice(voice, play, waveform, duration, resolved, sent)
            if (resolved == null) {
                play.isEnabled = false
                duration.setText(R.string.missing_whatsapp_voice)
            } else {
                voice.tag = resolved
                waveform.setSeed(resolved.hashCode())
                play.setOnClickListener { viewModel.playAudio(ctx, resolved) {} }
                mediaJobs += viewModel.viewModelScope.launch {
                    val ms = viewModel.mediaDuration(ctx, resolved)
                    if (ms > 0) duration.text = durationLabel(ms)
                }
            }
            play.setOnLongClickListener { bubbleContainer.performLongClick() }
            mediaContainer.addView(voice)
            refreshVoice()
        }

        /**
         * Instagram's voice note: a filled play arrow, a dense waveform that fills in as it plays,
         * and the time left while playing. White on sent bubbles, the text colour on received ones.
         */
        private fun instagramVoice(voice: View, play: ImageButton, waveform: WaveformView, duration: TextView,
                                   resolved: String?, sent: Boolean) {
            val ink = if (sent) Color.WHITE else color(R.color.chat_ig_on_surface)
            val faded = androidx.core.graphics.ColorUtils.setAlphaComponent(ink, 115)
            voice.setPadding(dp(2), dp(2), dp(8), dp(2))
            play.layoutParams = play.layoutParams.apply { width = dp(36); height = dp(36) }
            play.setPadding(dp(6), dp(6), dp(6), dp(6))
            play.imageTintList = ColorStateList.valueOf(ink)
            waveform.layoutParams = (waveform.layoutParams as LinearLayout.LayoutParams).apply {
                width = dp(132); height = dp(26); marginStart = dp(2)
            }
            waveform.setBars(2.5f, 4.5f)
            waveform.setVoiceProgress(0f, ink, faded, showThumb = false)
            duration.setTextColor(ink)
            duration.textSize = 14f
            duration.typeface = android.graphics.Typeface.DEFAULT_BOLD
            (duration.layoutParams as LinearLayout.LayoutParams).marginStart = dp(10)
            if (resolved == null) return
            val tick = object : Runnable {
                override fun run() {
                    val progress = viewModel.audioProgress(resolved)
                    waveform.setVoiceProgress(progress?.let { it.first.toFloat() / it.second } ?: 0f,
                        ink, faded, showThumb = false)
                    if (progress != null) {
                        duration.text = durationLabel((progress.second - progress.first).coerceAtLeast(0).toLong())
                        voice.postDelayed(this, 50)
                    } else {
                        mediaJobs += viewModel.viewModelScope.launch {
                            val ms = viewModel.mediaDuration(voice.context, resolved)
                            if (ms > 0) duration.text = durationLabel(ms)
                        }
                    }
                }
            }
            voice.setTag(R.id.voiceTick, tick)
        }

        fun refreshVoice() {
            for (index in 0 until mediaContainer.childCount) {
                val row = mediaContainer.getChildAt(index)
                val uri = row.tag as? String ?: continue
                (row.getTag(R.id.voiceTick) as? Runnable)?.let { tick ->
                    row.removeCallbacks(tick)
                    when {
                        viewModel.currentPlayingUri.value == uri -> row.post(tick)
                        row.isAttachedToWindow -> tick.run()
                        else -> Unit
                    }
                }
                val play = row.findViewById<ImageButton>(R.id.btnPlay) ?: continue
                val playing = viewModel.currentPlayingUri.value == uri
                play.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
                play.contentDescription = itemView.context.getString(
                    if (playing) R.string.pause_whatsapp_voice else R.string.play_whatsapp_voice
                )
            }
        }

        private fun findArchivedLink(text: String?): Uri? {
            if (text.isNullOrBlank()) return null
            val matcher = Patterns.WEB_URL.matcher(text)
            while (matcher.find()) {
                val uri = Uri.parse(matcher.group().trimEnd('.', ',', ')'))
                if (uri.scheme in setOf("https", "http") && !uri.host.isNullOrBlank()) return uri
            }
            return null
        }

        private fun addLinkCard(uri: Uri, text: String, sent: Boolean) {
            val ctx = itemView.context
            val card = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                minimumWidth = dp(152)
                background = GradientDrawable().apply {
                    cornerRadius = dp(10).toFloat()
                    setColor(when {
                        chatPlatform == ChatPlatform.WHATSAPP -> color(R.color.chat_link_card)
                        sent -> 0x22FFFFFF
                        else -> 0x10000000
                    })
                }
                setPadding(dp(8), dp(8), dp(8), dp(8))
            }
            val label = TextView(ctx).apply {
                this.text = text.replace(uri.toString(), "").trim().ifEmpty { uri.host.orEmpty() }
                style.body(this, sent)
                highlightChatMatches(this, searchQuery)
            }
            val address = TextView(ctx).apply {
                this.text = uri.toString()
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Stitch_LabelSm)
                maxWidth = (resources.displayMetrics.widthPixels * 0.68f).roundToInt()
                setTextColor(if (sent && chatPlatform != ChatPlatform.WHATSAPP) Color.WHITE
                    else color(R.color.stitch_msg_secondary))
                highlightChatMatches(this, searchQuery)
            }
            card.addView(label)
            card.addView(address)
            card.setOnClickListener {
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
            }
            card.setOnLongClickListener { bubbleContainer.performLongClick() }
            mediaContainer.addView(card)
        }

        private fun addAttachmentLabel(resolved: String?, sent: Boolean) {
            val ctx = itemView.context
            val label = TextView(ctx).apply {
                setText(if (resolved == null) R.string.messenger_media_unavailable else R.string.messenger_view_attachment)
                style.body(this, sent)
            }
            if (resolved != null) label.setOnClickListener {
                runCatching {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(resolved)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                }
            }
            label.setOnLongClickListener { bubbleContainer.performLongClick() }
            mediaContainer.addView(label)
        }

        fun clearMedia() {
            mediaJobs.forEach { it.cancel() }
            mediaJobs.clear()
            imageRequests.forEach { Glide.with(it.context.applicationContext).clear(it) }
            imageRequests.clear()
            for (index in 0 until mediaContainer.childCount) {
                val row = mediaContainer.getChildAt(index)
                (row.getTag(R.id.voiceTick) as? Runnable)?.let(row::removeCallbacks)
            }
            mediaContainer.removeAllViews()
        }

        private fun durationLabel(milliseconds: Long): String {
            val seconds = milliseconds / 1000
            return String.format(Locale.getDefault(), "%d:%02d", seconds / 60, seconds % 60)
        }

        private fun color(id: Int) = ContextCompat.getColor(itemView.context, id)
        private fun dp(value: Int) = (value * itemView.resources.displayMetrics.density).roundToInt()
    }
}
