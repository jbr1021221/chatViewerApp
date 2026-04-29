package com.messengerviewer

import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.messengerviewer.databinding.FragmentVideoBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class VideoMessagesFragment : Fragment() {

    private var _binding: FragmentVideoBinding? = null
    private val binding get() = _binding!!
    private val viewModel: ConversationViewModel by activityViewModels()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentVideoBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val theme = ThemeHelper.getTheme(requireContext())
        binding.root.setBackgroundColor(ThemeHelper.bg(theme))
        binding.recyclerView.setBackgroundColor(ThemeHelper.bg(theme))

        val adapter = VideoAdapter(viewModel, theme)
        binding.recyclerView.adapter = adapter
        binding.recyclerView.layoutManager = GridLayoutManager(requireContext(), 2)

        viewModel.videoMessages.observe(viewLifecycleOwner) { messages ->
            adapter.submitList(messages)
            binding.tvEmpty.visibility = if (messages.isEmpty()) View.VISIBLE else View.GONE
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}

class VideoAdapter(private val viewModel: ConversationViewModel, private val theme: Int = ThemeHelper.THEME_UILILY) :
    ListAdapter<Pair<Message, String>, VideoAdapter.VideoVH>(DiffCB()) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VideoVH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_video, parent, false)
        return VideoVH(v, theme)
    }

    override fun onBindViewHolder(holder: VideoVH, position: Int) {
        holder.bind(getItem(position), viewModel)
    }

    class VideoVH(view: View, private val theme: Int) : RecyclerView.ViewHolder(view) {
        private val ivThumbnail: ImageView = view.findViewById(R.id.ivThumbnail)
        private val ivPlay: ImageView = view.findViewById(R.id.ivPlayOverlay)
        private val tvSender: TextView = view.findViewById(R.id.tvSender)
        private val tvTime: TextView = view.findViewById(R.id.tvTime)

        fun bind(pair: Pair<Message, String>, viewModel: ConversationViewModel) {
            val (msg, _) = pair
            tvSender.text = msg.effectiveSenderName
            tvTime.text = viewModel.formatDate(msg.effectiveTimestamp)

            // Apply active theme to card
            val cardView = itemView as? androidx.cardview.widget.CardView
            cardView?.setCardBackgroundColor(ThemeHelper.surface(theme))
            tvSender.setTextColor(ThemeHelper.primary(theme))
            tvTime.setTextColor(ThemeHelper.textSecondary(theme))

            // Get first mp4 video URI from media array
            val videoItem = msg.media?.firstOrNull { mediaItem ->
                val uri = mediaItem.effectiveUri.lowercase()
                uri.endsWith(".mp4") || uri.endsWith(".mov") || uri.endsWith(".avi") || uri.endsWith(".3gp")
            } ?: msg.effectiveVideos?.firstOrNull()

            val resolvedUri = videoItem?.let { viewModel.resolveMediaUri(it.effectiveUri) }

            ivThumbnail.setImageResource(R.drawable.ic_video_placeholder)
            ivPlay.visibility = View.GONE

            if (resolvedUri != null) {
                val tag = resolvedUri
                ivThumbnail.tag = tag

                // Extract thumbnail via MediaMetadataRetriever on background thread
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val retriever = MediaMetadataRetriever()
                        retriever.setDataSource(ivThumbnail.context, Uri.parse(resolvedUri))
                        val bitmap: Bitmap? = retriever.frameAtTime
                        retriever.release()
                        withContext(Dispatchers.Main) {
                            if (ivThumbnail.tag == tag) {
                                if (bitmap != null) ivThumbnail.setImageBitmap(bitmap)
                                ivPlay.visibility = View.VISIBLE
                            }
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            if (ivThumbnail.tag == tag) ivPlay.visibility = View.VISIBLE
                        }
                    }
                }

                itemView.setOnClickListener { v ->
                    val ctx = v.context
                    val menu = androidx.appcompat.widget.PopupMenu(ctx, v)
                    menu.menu.add("Play")
                    menu.menu.add("Jump to Chat")
                    menu.setOnMenuItemClickListener { item ->
                        when (item.title) {
                            "Play" -> {
                                val intent = Intent(ctx, VideoPlayerActivity::class.java)
                                intent.putExtra("uri", resolvedUri)
                                ctx.startActivity(intent)
                            }
                            "Jump to Chat" -> {
                                viewModel.performJump(msg.effectiveTimestamp)
                            }
                        }
                        true
                    }
                    menu.show()
                }
            }
        }
    }

    class DiffCB : DiffUtil.ItemCallback<Pair<Message, String>>() {
        override fun areItemsTheSame(a: Pair<Message, String>, b: Pair<Message, String>) =
            a.first.effectiveTimestamp == b.first.effectiveTimestamp
        override fun areContentsTheSame(a: Pair<Message, String>, b: Pair<Message, String>) = a == b
    }
}