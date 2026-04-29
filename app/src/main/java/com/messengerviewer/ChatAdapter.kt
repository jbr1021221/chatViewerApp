package com.messengerviewer

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.net.Uri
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ChatAdapter(
    private val viewModel: ConversationViewModel,
    private val myName: String,
    private val hideSenderName: Boolean = false,
    private val theme: Int = ThemeHelper.THEME_UILILY
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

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
            VIEW_DATE -> DateHeaderViewHolder(inflater.inflate(R.layout.item_date_header, parent, false), theme)
            else -> MessageViewHolder(
                if (theme != ThemeHelper.THEME_UILILY) inflater.inflate(R.layout.item_message_modern, parent, false)
                else inflater.inflate(R.layout.item_message, parent, false),
                theme
            )
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = getItem(position)) {
            is ChatItem.DateHeader -> (holder as DateHeaderViewHolder).bind(item)
            is ChatItem.MessageItem -> (holder as MessageViewHolder).bind(item, viewModel, myName, hideSenderName)
        }
    }

    class DateHeaderViewHolder(view: View, private val theme: Int) : RecyclerView.ViewHolder(view) {
        private val tvDate: TextView = view.findViewById(R.id.tvDate)
        fun bind(item: ChatItem.DateHeader) {
            tvDate.text = item.dateText
            if (theme != ThemeHelper.THEME_UILILY) {
                tvDate.setTextColor(ThemeHelper.primary(theme))
                tvDate.textSize = 11f
                tvDate.letterSpacing = 0.12f
            }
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

        fun bind(item: ChatItem.MessageItem, viewModel: ConversationViewModel, myName: String, hideSenderName: Boolean) {
            val msg = item.message
            val ctx = itemView.context

            tvAvatar.text = item.senderInitial.uppercase()
            tvSender.text = msg.effectiveSenderName
            tvTime.text = viewModel.formatTime(msg.effectiveTimestamp)

            val text = msg.textContent
            tvContent.visibility = if (!text.isNullOrEmpty()) View.VISIBLE else View.GONE
            if (!text.isNullOrEmpty()) tvContent.text = text

            val reactionsText = msg.reactions?.joinToString(" ") { it.reaction } ?: ""
            tvReactions.visibility = if (reactionsText.isNotEmpty()) View.VISIBLE else View.GONE
            tvReactions.text = reactionsText

            // Reply UI
            repliedToContainer?.let { container ->
                val reply = msg.repliedTo
                if (reply != null) {
                    container.visibility = View.VISIBLE
                    tvRepliedSender?.text = reply.senderName
                    tvRepliedContent?.text = reply.content
                    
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

            // Reset layout direction to support RTL/LTR switching properly
            rootLayout.layoutDirection = View.LAYOUT_DIRECTION_LOCALE

            if (item.isSent) {
                // Sent by ME → RIGHT side
                rootLayout.layoutDirection = View.LAYOUT_DIRECTION_RTL
                applyStyledBubble(bubbleContainer, isSent = true, theme = theme)
                tvContent.setTextColor(Color.WHITE)
                tvSender.visibility = View.GONE
                tvAvatar.visibility = View.GONE
                tvTime.setTextColor(if (theme != ThemeHelper.THEME_UILILY) ThemeHelper.textSecondary(theme) else Color.parseColor("#E0E0E0"))
            } else {
                // Sent by OTHERS → LEFT side
                rootLayout.layoutDirection = View.LAYOUT_DIRECTION_LTR
                applyStyledBubble(bubbleContainer, isSent = false, theme = theme)
                tvContent.setTextColor(ThemeHelper.textPrimary(theme))
                tvSender.visibility = if (hideSenderName) View.GONE else View.VISIBLE
                tvAvatar.visibility = View.VISIBLE
                tvTime.setTextColor(ThemeHelper.textSecondary(theme))
                tvSender.setTextColor(ThemeHelper.primary(theme))

                // Theme-consistent avatar color
                val avatarBg = tvAvatar.background as? GradientDrawable
                avatarBg?.setColor(ThemeHelper.getAvatarColor(msg.senderName ?: "J", theme != ThemeHelper.THEME_UILILY))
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
                        if (isVideo) addVideoButton(ctx, resolved, mediaContainer)
                        else addAudioPlayer(ctx, resolved, mediaContainer)
                    }
                    uriLower.endsWith(".mov") || uriLower.endsWith(".avi") ||
                    uriLower.endsWith(".mkv") || uriLower.endsWith(".3gp") ->
                        addVideoButton(ctx, resolved, mediaContainer)
                    uriLower.endsWith(".mp3") || uriLower.endsWith(".m4a") ||
                    uriLower.endsWith(".aac") || uriLower.endsWith(".ogg") ||
                    uriLower.endsWith(".wav") || uriLower.endsWith(".opus") ->
                        addAudioPlayer(ctx, resolved, mediaContainer)
                }
            }

            if (msg.media.isNullOrEmpty()) {
                val images = (msg.effectivePhotos ?: emptyList()) + (msg.gifs ?: emptyList()) + listOfNotNull(msg.sticker)
                images.forEach { addImageView(ctx, viewModel.resolveMediaUri(it.effectiveUri), mediaContainer) }
                msg.effectiveVideos?.forEach { addVideoButton(ctx, viewModel.resolveMediaUri(it.effectiveUri), mediaContainer) }
                msg.effectiveAudio?.forEach { addAudioPlayer(ctx, viewModel.resolveMediaUri(it.effectiveUri), mediaContainer) }
            }

            mediaContainer.visibility = if (mediaContainer.childCount > 0) View.VISIBLE else View.GONE
        }

        private fun applyStyledBubble(view: View, isSent: Boolean, theme: Int) {
            val d = GradientDrawable()
            d.shape = GradientDrawable.RECTANGLE
            val r = (18 * view.context.resources.displayMetrics.density)
            val smallr = (4 * view.context.resources.displayMetrics.density)

            if (isSent) {
                when (theme) {
                    ThemeHelper.THEME_AURORA -> {
                        d.colors = intArrayOf(Color.parseColor(ThemeHelper.AURORA_BUBBLE_SENT_START), Color.parseColor(ThemeHelper.AURORA_BUBBLE_SENT_END))
                        d.gradientType = GradientDrawable.LINEAR_GRADIENT
                        d.orientation = GradientDrawable.Orientation.TL_BR
                    }
                    ThemeHelper.THEME_MODERN_LIGHT -> d.setColor(Color.parseColor(ThemeHelper.MODERN_LIGHT_BUBBLE_SENT))
                    ThemeHelper.THEME_MODERN_DARK -> d.setColor(Color.parseColor(ThemeHelper.MODERN_DARK_BUBBLE_SENT))
                    else -> d.setColor(Color.parseColor(ThemeHelper.UILILY_BUBBLE_SENT))
                }
                d.cornerRadii = floatArrayOf(r, r, r, r, smallr, smallr, r, r)
            } else {
                when (theme) {
                    ThemeHelper.THEME_AURORA -> d.setColor(Color.parseColor(ThemeHelper.AURORA_BUBBLE_RECV))
                    ThemeHelper.THEME_MODERN_LIGHT -> d.setColor(Color.parseColor(ThemeHelper.MODERN_LIGHT_BUBBLE_RECV))
                    ThemeHelper.THEME_MODERN_DARK -> d.setColor(Color.parseColor(ThemeHelper.MODERN_DARK_BUBBLE_RECV))
                    else -> d.setColor(Color.parseColor(ThemeHelper.UILILY_BUBBLE_RECV))
                }
                d.cornerRadii = floatArrayOf(r, r, r, r, r, r, smallr, smallr)
            }
            view.background = d
        }

        private fun addImageView(ctx: Context, resolved: String?, container: LinearLayout) {
            val sizePx = (220 * ctx.resources.displayMetrics.density).toInt()
            
            val frame = android.widget.FrameLayout(ctx)
            val params = LinearLayout.LayoutParams(sizePx, sizePx)
            params.setMargins(0, 8, 0, 4)
            frame.layoutParams = params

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

        private fun addVideoButton(ctx: Context, resolved: String?, container: LinearLayout) {
            val btn = createMediaButton(ctx, if (resolved != null) "▶  Play Video" else "🎥 Video (not found)")
            if (resolved != null) btn.setOnClickListener {
                ctx.startActivity(Intent(ctx, VideoPlayerActivity::class.java).putExtra("uri", resolved))
            }
            container.addView(btn)
        }

        private fun addAudioPlayer(ctx: Context, resolved: String?, container: LinearLayout) {
            val audioView = LayoutInflater.from(ctx).inflate(R.layout.item_audio_player, container, false)
            val btnPlay = audioView.findViewById<ImageButton>(R.id.btnPlay)
            val tvDuration = audioView.findViewById<TextView>(R.id.tvDuration)
            val waveform = audioView.findViewById<WaveformView>(R.id.waveform)

            val aurora = ThemeHelper.isAurora(ctx)
            
            // Apply theme colors to inner audio view
            val cardBg = audioView.background as? GradientDrawable
            cardBg?.setColor(if (aurora) Color.parseColor("#2D2D2D") else Color.parseColor("#F5F5F5"))
            tvDuration.setTextColor(ThemeHelper.textSecondary(aurora))
            waveform.setWaveColor(if (aurora) Color.parseColor("#A78BFA") else Color.parseColor("#D81B60"))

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

        private fun createMediaButton(ctx: Context, label: String): TextView {
            val tv = TextView(ctx)
            val params = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            params.setMargins(0, 8, 0, 4)
            tv.layoutParams = params
            tv.text = label
            tv.setPadding(24, 16, 24, 16)
            tv.setBackgroundResource(R.drawable.bg_media_button)
            tv.setTextColor(Color.WHITE)
            return tv
        }
    }

}