package com.messengerviewer

import android.content.Intent
import android.graphics.BitmapFactory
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
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.messengerviewer.databinding.FragmentImagesBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*

data class ImageGroup(
    val dateLabel: String,
    val items: List<Pair<Message, MediaItem>>,
    var isExpanded: Boolean = true
)

class ImageMessagesFragment : Fragment() {

    private var _binding: FragmentImagesBinding? = null
    private val binding get() = _binding!!
    private val viewModel: ConversationViewModel by activityViewModels()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentImagesBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val theme = ThemeHelper.getTheme(requireContext())

        // Apply theme to the Images tab
        binding.root.setBackgroundColor(ThemeHelper.bg(theme))
        binding.recyclerView.setBackgroundColor(ThemeHelper.bg(theme))
        // Expand/Collapse button bar background
        binding.layoutActions.setBackgroundColor(ThemeHelper.surface(theme))
        // Style the expand button
        binding.btnExpandAll.backgroundTintList =
            ThemeHelper.tint(ThemeHelper.primary(theme))

        val adapter = ImageGroupAdapter(viewModel, theme)
        binding.recyclerView.adapter = adapter
        binding.recyclerView.layoutManager = LinearLayoutManager(requireContext())

        viewModel.imageMessages.observe(viewLifecycleOwner) { messages ->
            val groups = groupByDate(messages)
            adapter.submitList(groups)
            binding.tvEmpty.visibility = if (messages.isEmpty()) View.VISIBLE else View.GONE
        }

        binding.btnExpandAll.setOnClickListener {
            val current = adapter.currentList
            val allExpanded = current.all { it.isExpanded }
            val updated = current.map { it.copy(isExpanded = !allExpanded) }
            adapter.submitList(updated)
            binding.btnExpandAll.text = if (allExpanded) "Expand All" else "Collapse All"
        }
    }

    private fun groupByDate(messages: List<Pair<Message, String>>): List<ImageGroup> {
        val sdf = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault())
        val grouped = mutableMapOf<String, MutableList<Pair<Message, MediaItem>>>()

        messages.forEach { (msg, _) ->
            val date = sdf.format(Date(msg.effectiveTimestamp))
            val group = grouped.getOrPut(date) { mutableListOf() }
            val allMedia = msg.effectivePhotos.orEmpty() + listOfNotNull(msg.sticker)
            allMedia.forEach { media -> group.add(Pair(msg, media)) }
        }

        return grouped.map { (date, items) -> ImageGroup(date, items) }
            .sortedByDescending { it.dateLabel }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}

class ImageGroupAdapter(private val viewModel: ConversationViewModel, private val theme: Int = ThemeHelper.THEME_UILILY) :
    ListAdapter<ImageGroup, ImageGroupAdapter.GroupVH>(DiffCB()) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): GroupVH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_image_group, parent, false)
        return GroupVH(v, viewModel, theme)
    }

    override fun onBindViewHolder(holder: GroupVH, position: Int) {
        val item = getItem(position)
        holder.bind(item) {
            val updated = currentList.toMutableList()
            updated[position] = item.copy(isExpanded = !item.isExpanded)
            submitList(updated)
        }
    }

    class GroupVH(view: View, private val viewModel: ConversationViewModel, private val theme: Int) : RecyclerView.ViewHolder(view) {
        private val tvDate: TextView = view.findViewById(R.id.tvDate)
        private val tvCount: TextView = view.findViewById(R.id.tvCount)
        private val tvToggle: TextView = view.findViewById(R.id.tvToggle)
        private val rvImages: RecyclerView = view.findViewById(R.id.rvImages)
        private val headerLayout: View = view.findViewById(R.id.headerLayout)

        fun bind(group: ImageGroup, onToggle: () -> Unit) {
            tvDate.text = group.dateLabel
            tvCount.text = "${group.items.size} photos"
            tvToggle.text = if (group.isExpanded) "▲" else "▼"
            rvImages.visibility = if (group.isExpanded) View.VISIBLE else View.GONE
            headerLayout.setOnClickListener { onToggle() }

            if (theme == ThemeHelper.THEME_AURORA || theme == ThemeHelper.THEME_MODERN_DARK) {
                headerLayout.setBackgroundColor(ThemeHelper.primary(theme))
                rvImages.setBackgroundColor(ThemeHelper.surface(theme))
                tvDate.setTextColor(android.graphics.Color.WHITE)
                tvCount.setTextColor(android.graphics.Color.parseColor("#CCFFFFFF"))
            } else if (theme == ThemeHelper.THEME_MODERN_LIGHT) {
                headerLayout.setBackgroundColor(ThemeHelper.primary(theme))
                rvImages.setBackgroundColor(ThemeHelper.surface(theme))
                tvDate.setTextColor(android.graphics.Color.WHITE)
                tvCount.setTextColor(android.graphics.Color.parseColor("#CCFFFFFF"))
            } else {
                // UIlily light colors for the section header
                headerLayout.setBackgroundColor(ThemeHelper.primary(theme))
                rvImages.setBackgroundColor(ThemeHelper.bg(theme))
                tvDate.setTextColor(android.graphics.Color.WHITE)
                tvCount.setTextColor(android.graphics.Color.parseColor("#CCFFFFFF"))
            }

            val adapter = ImageThumbnailAdapter(viewModel)
            rvImages.adapter = adapter
            rvImages.layoutManager = GridLayoutManager(itemView.context, 3)
            adapter.submitList(group.items)
        }
    }

    class DiffCB : DiffUtil.ItemCallback<ImageGroup>() {
        override fun areItemsTheSame(a: ImageGroup, b: ImageGroup) = a.dateLabel == b.dateLabel
        override fun areContentsTheSame(a: ImageGroup, b: ImageGroup) = a == b
    }
}

class ImageThumbnailAdapter(private val viewModel: ConversationViewModel) :
    ListAdapter<Pair<Message, MediaItem>, ImageThumbnailAdapter.ThumbVH>(DiffCB()) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ThumbVH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_image_thumb, parent, false)
        return ThumbVH(v)
    }

    override fun onBindViewHolder(holder: ThumbVH, position: Int) {
        holder.bind(getItem(position), viewModel)
    }

    class ThumbVH(view: View) : RecyclerView.ViewHolder(view) {
        private val iv: ImageView = view.findViewById(R.id.ivThumb)

        fun bind(pair: Pair<Message, MediaItem>, viewModel: ConversationViewModel) {
            val (_, media) = pair
            val resolvedUri = viewModel.resolveMediaUri(media.effectiveUri)

            // Reset to placeholder
            iv.setImageResource(R.drawable.ic_image_placeholder)
            iv.setOnClickListener(null)

            if (resolvedUri == null) return

            // Use tag to avoid recycled view issues
            val tag = resolvedUri
            iv.tag = tag

            // Load via ContentResolver — works with SAF content:// URIs
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val ctx = iv.context
                    val uri = Uri.parse(resolvedUri)
                    val thumbSize = (120 * ctx.resources.displayMetrics.density).toInt()

                    // Two-pass decode: first get dimensions, then decode scaled
                    val bitmap = ctx.contentResolver.openInputStream(uri)?.use { stream ->
                        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeStream(stream, null, opts)
                        val scale = maxOf(opts.outWidth / thumbSize, opts.outHeight / thumbSize, 1)
                        scale
                    }?.let { scale ->
                        ctx.contentResolver.openInputStream(uri)?.use { stream ->
                            val opts2 = BitmapFactory.Options().apply { inSampleSize = scale }
                            BitmapFactory.decodeStream(stream, null, opts2)
                        }
                    }

                    withContext(Dispatchers.Main) {
                        if (iv.tag == tag && bitmap != null) {
                            iv.setImageBitmap(bitmap)
                            iv.setOnClickListener { v ->
                                val menu = androidx.appcompat.widget.PopupMenu(ctx, v)
                                menu.menu.add("View")
                                menu.menu.add("Jump to Chat")
                                menu.setOnMenuItemClickListener { item ->
                                    when (item.title) {
                                        "View" -> {
                                            val allUris = viewModel.getAllMediaUris(ctx)
                                            val intent = Intent(ctx, ImageViewerActivity::class.java).apply {
                                                putExtra("uri", resolvedUri)
                                                putStringArrayListExtra("uris", ArrayList(allUris))
                                            }
                                            ctx.startActivity(intent)
                                        }
                                        "Jump to Chat" -> {
                                            viewModel.performJump(pair.first.effectiveTimestamp)
                                        }
                                    }
                                    true
                                }
                                menu.show()
                            }
                        }
                    }
                } catch (e: Exception) {
                    android.util.Log.e("MEDIA", "Thumb load failed: $resolvedUri → ${e.message}")
                }
            }
        }
    }

    class DiffCB : DiffUtil.ItemCallback<Pair<Message, MediaItem>>() {
        override fun areItemsTheSame(a: Pair<Message, MediaItem>, b: Pair<Message, MediaItem>) =
            a.second.effectiveUri == b.second.effectiveUri
        override fun areContentsTheSame(a: Pair<Message, MediaItem>, b: Pair<Message, MediaItem>) = a == b
    }
}