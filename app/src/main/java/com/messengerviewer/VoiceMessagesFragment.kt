package com.messengerviewer

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.messengerviewer.databinding.FragmentVoiceBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class VoiceMessagesFragment : Fragment() {

    private var _binding: FragmentVoiceBinding? = null
    private val binding get() = _binding!!
    private val viewModel: ConversationViewModel by activityViewModels()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentVoiceBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // Apply theme to fragment backgrounds
        val theme = ThemeHelper.getTheme(requireContext())
        binding.root.setBackgroundColor(ThemeHelper.bg(theme))
        binding.recyclerView.setBackgroundColor(ThemeHelper.bg(theme))

        val adapter = VoiceAdapter(viewModel, theme)
        binding.recyclerView.adapter = adapter
        binding.recyclerView.layoutManager = LinearLayoutManager(requireContext())

        viewModel.voiceMessages.observe(viewLifecycleOwner) { messages ->
            adapter.submitList(messages)
            binding.tvEmpty.visibility = if (messages.isEmpty()) View.VISIBLE else View.GONE
        }

        viewModel.currentPlayingUri.observe(viewLifecycleOwner) { uri ->
            // This will trigger re-bind or we can notify adapter
            adapter.notifyDataSetChanged()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}

class VoiceAdapter(
    private val viewModel: ConversationViewModel,
    private val theme: Int = ThemeHelper.THEME_UILILY
) : ListAdapter<Pair<Message, String>, VoiceAdapter.VoiceVH>(DiffCB()) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VoiceVH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_voice, parent, false)
        return VoiceVH(v, theme)
    }

    override fun onBindViewHolder(holder: VoiceVH, position: Int) {
        holder.bind(getItem(position), viewModel)
    }

    class VoiceVH(view: View, private val theme: Int) : RecyclerView.ViewHolder(view) {
        private val tvSender: TextView = view.findViewById(R.id.tvSender)
        private val tvTime: TextView = view.findViewById(R.id.tvTime)
        private val tvDuration: TextView = view.findViewById(R.id.tvDuration)
        private val btnPlay: ImageButton = view.findViewById(R.id.btnPlay)
        private val waveform: WaveformView = view.findViewById(R.id.waveform)
        private var mediaPlayer: MediaPlayer? = null
        private var isPlaying = false

        fun bind(pair: Pair<Message, String>, viewModel: ConversationViewModel) {
            val (msg, _) = pair
            tvSender.text = msg.effectiveSenderName
            tvTime.text = "${viewModel.formatDate(msg.effectiveTimestamp)} ${viewModel.formatTime(msg.effectiveTimestamp)}"
            tvDuration.text = "--:--"

            waveform.setSeed(msg.effectiveTimestamp.toInt())
            waveform.setWaveColor(if (theme == ThemeHelper.THEME_UILILY) android.graphics.Color.parseColor("#D81B60") else ThemeHelper.primary(theme))

            // Apply active theme to item card
            itemView.setBackgroundColor(ThemeHelper.surface(theme))
            tvSender.setTextColor(ThemeHelper.primary(theme))
            tvTime.setTextColor(ThemeHelper.textSecondary(theme))
            tvDuration.setTextColor(ThemeHelper.textPrimary(theme))
            // Play button tint
            val bg = btnPlay.background as? GradientDrawable
            bg?.setColor(ThemeHelper.primary(theme))

            // Get audio URI — from media array (mp4 voice) or legacy audioFiles
            val resolvedUri = run {
                // First try mp4s that are voice (from mp4TypeCache)
                val mp4Voice = msg.media?.firstOrNull { item ->
                    val uri = item.effectiveUri.lowercase()
                    uri.endsWith(".mp4") && {
                        val resolved = viewModel.resolveMediaUri(item.effectiveUri)
                        resolved != null && viewModel.mp4TypeCache[resolved] == false
                    }()
                }?.let { viewModel.resolveMediaUri(it.effectiveUri) }

                // Then try non-mp4 audio
                mp4Voice ?: msg.effectiveAudio?.firstOrNull()
                    ?.let { viewModel.resolveMediaUri(it.effectiveUri) }
                // Legacy field
                ?: msg.audioFiles?.firstOrNull()
                    ?.let { viewModel.resolveMediaUri(it.effectiveUri) }
            }

            if (resolvedUri != null) {
                btnPlay.isEnabled = true
                
                // Update play/pause icon based on global state
                val isCurrentlyPlaying = viewModel.currentPlayingUri.value == resolvedUri
                btnPlay.setImageResource(if (isCurrentlyPlaying) R.drawable.ic_pause else R.drawable.ic_play)

                itemView.setOnLongClickListener { v ->
                    val ctx = v.context
                    val menu = androidx.appcompat.widget.PopupMenu(ctx, v)
                    menu.menu.add("Jump to Chat")
                    menu.setOnMenuItemClickListener { item ->
                        if (item.title == "Jump to Chat") {
                            viewModel.performJump(msg.effectiveTimestamp)
                        }
                        true
                    }
                    menu.show()
                    true
                }

                // Pre-load duration using MediaMetadataRetriever (no need to play first)
                val tag = resolvedUri
                tvDuration.tag = tag
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val retriever = android.media.MediaMetadataRetriever()
                        retriever.setDataSource(itemView.context, Uri.parse(resolvedUri))
                        val durationMs = retriever.extractMetadata(
                            android.media.MediaMetadataRetriever.METADATA_KEY_DURATION
                        )?.toLongOrNull() ?: 0L
                        retriever.release()
                        val s = (durationMs / 1000).toInt()
                        val formatted = String.format("%02d:%02d", s / 60, s % 60)
                        withContext(Dispatchers.Main) {
                            if (tvDuration.tag == tag) tvDuration.text = formatted
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            if (tvDuration.tag == tag) tvDuration.text = "--:--"
                        }
                    }
                }

                btnPlay.setOnClickListener {
                    viewModel.playAudio(itemView.context, resolvedUri) {
                        // On complete
                        btnPlay.setImageResource(R.drawable.ic_play)
                    }
                }
            } else {
                btnPlay.isEnabled = false
                tvDuration.text = "Not found"
            }
        }
    }

    class DiffCB : DiffUtil.ItemCallback<Pair<Message, String>>() {
        override fun areItemsTheSame(a: Pair<Message, String>, b: Pair<Message, String>) =
            a.first.effectiveTimestamp == b.first.effectiveTimestamp
        override fun areContentsTheSame(a: Pair<Message, String>, b: Pair<Message, String>) = a == b
    }
}