package com.messengerviewer

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    }

    override fun getItemViewType(position: Int) = when (getItem(position)) {
        is ChatItem.DateHeader -> VIEW_DATE
        is ChatItem.MessageItem -> VIEW_MESSAGE
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            VIEW_DATE -> DateHeaderViewHolder(inflater.inflate(R.layout.item_date_header, parent, false))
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

    inner class DateHeaderViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val tvDate: TextView = view.findViewById(R.id.tvDate)
        private val style = ChatBubbleStyle(view.context, chatPlatform)

        fun bind(item: ChatItem.DateHeader) {
            tvDate.text = item.dateText
            style.separator(tvDate)
        }
    }

    inner class MessageViewHolder(view: View, private val theme: Int) : RecyclerView.ViewHolder(view) {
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

        private val style = ChatBubbleStyle(view.context, chatPlatform)

        fun bind(item: ChatItem.MessageItem, stackedAbove: Boolean, stackedBelow: Boolean) {
            val msg = item.message
            val ctx = itemView.context

            tvAvatar.text = item.senderInitial.uppercase()
            tvSender.text = msg.effectiveSenderName

            val text = msg.textContent
            tvContent.visibility = if (!text.isNullOrEmpty()) View.VISIBLE else View.GONE
            tvContent.text = text.orEmpty()
            val missedCall = ChatBubbleStyle.isMissedCall(text)
            tvContent.setCompoundDrawablesRelativeWithIntrinsicBounds(
                if (missedCall) R.drawable.ic_missed_call else 0, 0, 0, 0
            )
            style.body(tvContent, item.isSent, linkify = true, missedCall = missedCall)
            highlightChatMatches(tvContent, searchQuery)

            val reactionsText = msg.reactions?.joinToString(" ") { it.reaction } ?: ""
            tvReactions.visibility = if (reactionsText.isNotEmpty()) View.VISIBLE else View.GONE
            tvReactions.text = reactionsText
            style.reaction(tvReactions)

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
                val menu = androidx.appcompat.widget.PopupMenu(ctx, it)
                menu.menu.add(if (item.isStarred) "Unstar" else "Star")
                menu.setOnMenuItemClickListener { menuItem ->
                    if (menuItem.title == "Star" || menuItem.title == "Unstar") {
                        viewModel.toggleStar(ctx, msg.effectiveTimestamp)
                    }
                    true
                }
                menu.show()
                true
            }

            val rootLayout = itemView as LinearLayout

            rootLayout.layoutDirection = if (item.isSent) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            bubbleContainer.layoutDirection = View.LAYOUT_DIRECTION_LTR
            tvSender.visibility = if (item.isSent || hideSenderName || stackedAbove) View.GONE else View.VISIBLE
            tvAvatar.visibility = if (item.isSent) View.GONE else if (stackedBelow) View.INVISIBLE else View.VISIBLE
            style.sender(tvSender, item.isSent)
            highlightChatMatches(tvSender, searchQuery)
            if (!item.isSent) {
                val avatarBg = tvAvatar.background.mutate() as? GradientDrawable
                avatarBg?.setColor(ThemeHelper.getAvatarColor(msg.effectiveSenderName, theme != ThemeHelper.THEME_UILILY))
            }

            mediaContainer.removeAllViews()
            msg.media?.forEach { mediaItem ->
                val rawUri = mediaItem.effectiveUri
                val uriLower = rawUri.lowercase()
                val resolved = viewModel.resolveMediaUri(rawUri)
                when {
                    uriLower.endsWith(".jpg") || uriLower.endsWith(".jpeg") ||
                    uriLower.endsWith(".png") || uriLower.endsWith(".gif") ||
                    uriLower.endsWith(".webp") -> addImageView(ctx, resolved, mediaContainer)
                    uriLower.endsWith(".mp4") -> {
                        val isVideo = resolved?.let { viewModel.isMp4Video(it) } ?: true
                        if (isVideo) addVideoButton(ctx, resolved, mediaContainer, item.isSent)
                        else addAudioPlayer(ctx, resolved, mediaContainer, item.isSent)
                    }
                    uriLower.endsWith(".mov") || uriLower.endsWith(".avi") ||
                    uriLower.endsWith(".mkv") || uriLower.endsWith(".3gp") ->
                        addVideoButton(ctx, resolved, mediaContainer, item.isSent)
                    uriLower.endsWith(".mp3") || uriLower.endsWith(".m4a") ||
                    uriLower.endsWith(".aac") || uriLower.endsWith(".ogg") ||
                    uriLower.endsWith(".wav") || uriLower.endsWith(".opus") ->
                        addAudioPlayer(ctx, resolved, mediaContainer, item.isSent)
                }
            }

            if (msg.media.isNullOrEmpty()) {
                val images = (msg.effectivePhotos ?: emptyList()) + (msg.gifs ?: emptyList()) + listOfNotNull(msg.sticker)
                images.forEach { addImageView(ctx, viewModel.resolveMediaUri(it.effectiveUri), mediaContainer) }
                msg.effectiveVideos?.forEach { addVideoButton(ctx, viewModel.resolveMediaUri(it.effectiveUri), mediaContainer, item.isSent) }
                msg.effectiveAudio?.forEach { addAudioPlayer(ctx, viewModel.resolveMediaUri(it.effectiveUri), mediaContainer, item.isSent) }
            }

            mediaContainer.visibility = if (mediaContainer.childCount > 0) View.VISIBLE else View.GONE
            val bubbleType = when {
                !text.isNullOrBlank() || msg.repliedTo != null || mediaContainer.childCount != 1 -> ChatBubbleStyle.Content.TEXT
                mediaContainer.getChildAt(0) is FrameLayout -> ChatBubbleStyle.Content.VISUAL
                mediaContainer.getChildAt(0).findViewById<WaveformView>(R.id.waveform) != null -> ChatBubbleStyle.Content.VOICE
                else -> ChatBubbleStyle.Content.TEXT
            }
            style.bubble(rootLayout, bubbleContainer, item.isSent, stackedAbove, stackedBelow, bubbleType)
            style.time(tvTime, msg.effectiveTimestamp, item.isSent, bareBubble = bubbleType == ChatBubbleStyle.Content.VISUAL)
        }

        private fun addImageView(ctx: Context, resolved: String?, container: LinearLayout) {
            val sizePx = (220 * ctx.resources.displayMetrics.density).toInt()
            
            val frame = android.widget.FrameLayout(ctx)
            val params = LinearLayout.LayoutParams(sizePx, sizePx)
            params.setMargins(0, 8, 0, 4)
            frame.layoutParams = params
            style.mediaPreview(frame, false)

            val iv = ImageView(ctx)
            iv.layoutParams = android.widget.FrameLayout.LayoutParams(sizePx, sizePx)
            iv.scaleType = ImageView.ScaleType.CENTER_CROP
            iv.setImageResource(R.drawable.ic_image_placeholder)
            
            val progress = android.widget.ProgressBar(ctx)
            val pSize = (40 * ctx.resources.displayMetrics.density).toInt()
            val pParams = android.widget.FrameLayout.LayoutParams(pSize, pSize, android.view.Gravity.CENTER)
            progress.layoutParams = pParams
            
            frame.addView(iv)
            frame.addView(progress)
            container.addView(frame)

            if (resolved == null) {
                progress.visibility = View.GONE
                return
            }
            
            val tag = resolved
            iv.tag = tag
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val uri = Uri.parse(resolved)
                    val bitmap = ctx.contentResolver.openInputStream(uri)?.use { s ->
                        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeStream(s, null, o)
                        maxOf(o.outWidth / sizePx, o.outHeight / sizePx, 1)
                    }?.let { scale ->
                        ctx.contentResolver.openInputStream(uri)?.use { s ->
                            BitmapFactory.decodeStream(s, null, BitmapFactory.Options().apply { inSampleSize = scale })
                        }
                    }
                    withContext(Dispatchers.Main) {
                        if (iv.tag == tag && bitmap != null) {
                            iv.setImageBitmap(bitmap)
                            progress.visibility = View.GONE
                            iv.setOnClickListener {
                                val allUris = viewModel.getAllMediaUris(ctx)
                                val intent = Intent(ctx, ImageViewerActivity::class.java).apply {
                                    putExtra("uri", resolved)
                                    putStringArrayListExtra("uris", ArrayList(allUris))
                                }
                                ctx.startActivity(intent)
                            }
                        }
                    }
                } catch (e: Exception) { 
                    android.util.Log.e("MEDIA", "Image load failed: ${e.message}")
                    withContext(Dispatchers.Main) { progress.visibility = View.GONE }
                }
            }
        }

        private fun addVideoButton(ctx: Context, resolved: String?, container: LinearLayout, sent: Boolean) {
            if (resolved == null) {
                val label = TextView(ctx).apply {
                    text = ctx.getString(R.string.missing_video)
                    style.body(this, sent)
                }
                container.addView(label)
                return
            }
            val width = ctx.resources.getDimensionPixelSize(R.dimen.media_image_size)
            val preview = FrameLayout(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(width, width * 9 / 16)
            }
            style.mediaPreview(preview, false)
            val thumbnail = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
            preview.addView(thumbnail, FrameLayout.LayoutParams(-1, -1))
            Glide.with(thumbnail).load(Uri.parse(resolved)).centerCrop()
                .placeholder(R.drawable.ic_video_placeholder)
                .error(R.drawable.ic_video_placeholder).into(thumbnail)
            val play = ImageView(ctx).apply {
                setImageResource(R.drawable.ic_play_circle)
                imageTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            }
            val actionSize = ctx.resources.getDimensionPixelSize(R.dimen.stitch_space_section)
            preview.addView(play, FrameLayout.LayoutParams(actionSize, actionSize, Gravity.CENTER))
            preview.contentDescription = ctx.getString(R.string.play_archived_video)
            preview.setOnClickListener {
                ctx.startActivity(Intent(ctx, VideoPlayerActivity::class.java).putExtra("uri", resolved))
            }
            container.addView(preview)
        }

        private fun addAudioPlayer(ctx: Context, resolved: String?, container: LinearLayout, sent: Boolean) {
            val audioView = LayoutInflater.from(ctx).inflate(R.layout.item_audio_player, container, false)
            val btnPlay = audioView.findViewById<ImageButton>(R.id.btnPlay)
            val tvDuration = audioView.findViewById<TextView>(R.id.tvDuration)
            val waveform = audioView.findViewById<WaveformView>(R.id.waveform)

            audioView.background = null
            style.body(tvDuration, sent)
            style.voice(btnPlay, waveform, sent)

            if (resolved != null) {
                btnPlay.isEnabled = true
                waveform.setSeed(resolved.hashCode())
                
                // Update icon based on global state
                val isCurrentlyPlaying = viewModel.currentPlayingUri.value == resolved
                btnPlay.setImageResource(if (isCurrentlyPlaying) R.drawable.ic_pause else R.drawable.ic_play)

                btnPlay.setOnClickListener {
                    viewModel.playAudio(ctx, resolved) {
                        btnPlay.setImageResource(R.drawable.ic_play)
                    }
                }

                // Pre-load duration
                val tag = resolved
                tvDuration.tag = tag
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val retriever = android.media.MediaMetadataRetriever()
                        retriever.setDataSource(ctx, Uri.parse(resolved))
                        val durationMs = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                        retriever.release()
                        val s = (durationMs / 1000).toInt()
                        withContext(Dispatchers.Main) {
                            if (tvDuration.tag == tag) tvDuration.text = String.format("%d:%02d", s / 60, s % 60)
                        }
                    } catch (e: Exception) {}
                }
            } else {
                btnPlay.isEnabled = false
                tvDuration.text = "Not found"
            }
            container.addView(audioView)
        }

    }
}
