package com.messengerviewer

import android.content.Context
import android.content.res.ColorStateList
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.messengerviewer.databinding.ItemWaCompactVoiceBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

internal data class VoiceNoteProgress(
    val position: Int,
    val duration: Int,
    val playing: Boolean,
    val preparing: Boolean = false,
    val speed: Float = 1f
)

internal fun MediaPlayer.readVoiceSpeed() = runCatching { playbackParams.speed }.getOrDefault(1f)

internal fun MediaPlayer.cycleVoiceSpeed() {
    if (!isPlaying) return
    val next = when {
        readVoiceSpeed() < 1.25f -> 1.5f
        readVoiceSpeed() < 1.75f -> 2f
        else -> 1f
    }
    runCatching { playbackParams = playbackParams.setSpeed(next) }
}

internal suspend fun readVoiceDuration(context: Context, uri: Uri): Int = withContext(Dispatchers.IO) {
    runCatching {
        val metadata = MediaMetadataRetriever()
        try {
            metadata.setDataSource(context, uri)
            metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toIntOrNull() ?: 0
        } finally {
            metadata.release()
        }
    }.getOrDefault(0)
}

internal class WhatsAppVoiceRow(
    private val binding: ItemWaCompactVoiceBinding,
    private val scope: CoroutineScope,
    private val durationFor: suspend (Uri) -> Int,
    private val progressFor: (Uri) -> VoiceNoteProgress?,
    private val togglePlayback: (Uri) -> Unit,
    private val changeSpeed: () -> Unit
) : RecyclerView.ViewHolder(binding.root) {
    private val context get() = binding.root.context
    private var uri: Uri? = null
    private var duration = 0
    private var metadata: Job? = null

    fun bind(media: Uri?, filename: String?, sender: String, sent: Boolean, relink: (() -> Unit)?) {
        binding.bubbleContainer.layoutParams = (binding.bubbleContainer.layoutParams as FrameLayout.LayoutParams).apply {
            width = (context.resources.displayMetrics.widthPixels * .76f).roundToInt()
            gravity = if (sent) Gravity.END else Gravity.START
        }
        binding.tvSender.text = sender
        binding.tvSender.visibility = if (sent || sender.isBlank()) View.GONE else View.VISIBLE
        binding.waveformView.setSeed(filename?.hashCode() ?: 0)
        if (uri != media) {
            metadata?.cancel()
            uri = media
            duration = 0
            if (media != null) metadata = scope.launch {
                duration = durationFor(media)
                render()
            }
        }
        binding.bubbleContainer.setOnClickListener(
            if (media == null && relink != null) View.OnClickListener { relink() } else null
        )
        binding.bubbleContainer.contentDescription =
            if (media == null) listOfNotNull(context.getString(R.string.chat_wa_voice_missing), filename)
                .joinToString(". ") else null
        binding.btnPlay.setOnClickListener { uri?.let(togglePlayback) }
        binding.voiceSpeed.setOnClickListener { changeSpeed(); render() }
        render()
    }

    fun render() {
        val state = uri?.let(progressFor)
        val playing = state?.playing == true
        val total = state?.duration?.takeIf { it > 0 } ?: duration
        val fraction = if (state != null && total > 0) state.position.toFloat() / total else 0f
        val controls = context.getColor(R.color.stitch_wa_secondary)
        val accent = context.getColor(R.color.chat_wa_interaction)
        val speed = when (state?.speed) {
            1.5f -> "1.5×"
            2f -> "2×"
            else -> "1×"
        }
        binding.btnPlay.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        binding.btnPlay.imageTintList = ColorStateList.valueOf(controls)
        binding.btnPlay.contentDescription = context.getString(if (playing)
            R.string.pause_whatsapp_voice else R.string.play_whatsapp_voice)
        binding.btnPlay.isEnabled = uri != null && state?.preparing != true
        binding.btnPlay.alpha = if (binding.btnPlay.isEnabled) 1f else .45f
        binding.waveformView.setVoiceProgress(fraction, accent, context.getColor(R.color.chat_wa_voice_wave),
            showThumb = uri != null, dotsOnly = uri == null)
        binding.voiceDuration.setTextColor(controls)
        binding.voiceDuration.text = when {
            uri == null -> context.getString(R.string.chat_wa_voice_missing)
            playing -> clipTime(state?.position ?: 0)
            total > 0 -> clipTime(total)
            else -> ""
        }
        binding.voiceSpeed.text = speed
        binding.voiceSpeed.contentDescription = context.getString(R.string.chat_wa_voice_speed, speed)
        binding.voiceSpeed.setTextColor(controls)
        binding.voiceSpeed.isVisible = playing
    }

    fun recycle() {
        metadata?.cancel()
        uri = null
        duration = 0
    }

    private fun clipTime(milliseconds: Int): String {
        val seconds = milliseconds / 1000
        return String.format(Locale.getDefault(), "%d:%02d", seconds / 60, seconds % 60)
    }
}
