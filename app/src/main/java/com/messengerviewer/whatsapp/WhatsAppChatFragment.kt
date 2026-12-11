package com.messengerviewer.whatsapp

import android.os.Bundle
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.messengerviewer.R
import com.messengerviewer.ChatSearchResults
import com.messengerviewer.ChatBubbleStyle
import com.messengerviewer.ChatStylePreference
import com.messengerviewer.unified.ChatPlatform
import com.messengerviewer.ListLoadingState
import com.messengerviewer.databinding.FragmentWhatsappChatBinding

class WhatsAppChatFragment : Fragment() {

    private var _binding: FragmentWhatsappChatBinding? = null
    private val binding get() = _binding!!
    private val viewModel: WhatsAppViewModel by activityViewModels()
    private lateinit var searchResults: ChatSearchResults
    private lateinit var chatAdapter: WhatsAppChatAdapter
    private var allItems: List<WhatsAppChatItem> = emptyList()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentWhatsappChatBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        searchResults = ChatSearchResults(view.findViewById(R.id.searchResults), binding.recyclerView)
        val platform = ChatStylePreference.read(requireContext()).forSource(ChatPlatform.WHATSAPP)
        val style = ChatBubbleStyle(requireContext(), platform)
        val activity = requireActivity() as WhatsAppChatActivity
        val whatsApp = platform == ChatPlatform.WHATSAPP
        binding.jumpToDate.setOnClickListener { activity.showJumpToDate() }
        binding.relinkAttachments.setOnClickListener { activity.linkAttachmentFolder() }
        applyChatPalette(style, whatsApp)
        chatAdapter = WhatsAppChatAdapter(viewModel, requireContext(), platform)

        ChatBubbleStyle.installScrollGradient(binding.recyclerView)
        val layoutManager = LinearLayoutManager(requireContext()).apply { stackFromEnd = true }
        binding.recyclerView.apply {
            adapter = chatAdapter
            this.layoutManager = layoutManager

        }

        // Scroll to bottom FAB
        binding.fabScrollDown.hide()
        binding.recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                val lm = rv.layoutManager as LinearLayoutManager
                val last = lm.findLastVisibleItemPosition()
                val total = chatAdapter.itemCount
                if (total > 0 && last < total - 3) binding.fabScrollDown.show()
                else binding.fabScrollDown.hide()

                // Update floating date label
                val first = lm.findFirstVisibleItemPosition()
                if (first >= 0) updateFloatingDate(first)
            }
        })
        binding.fabScrollDown.setOnClickListener {
            binding.recyclerView.scrollToPosition(chatAdapter.itemCount - 1)
        }

        // Loading state
        viewModel.loadingState.observe(viewLifecycleOwner) { state ->
            binding.progressBar.isVisible = state == ListLoadingState.LOADING
            if (state == ListLoadingState.ERROR) {
                binding.chatEmpty.setText(R.string.whatsapp_load_error)
                binding.chatEmpty.isVisible = true
            } else {
                binding.chatEmpty.isVisible = false
            }
        }

        viewModel.missingAttachments.observe(viewLifecycleOwner) { count ->
            binding.relinkAttachments.isVisible = count > 0
            binding.relinkAttachments.text = resources.getQuantityString(R.plurals.whatsapp_missing_attachments, count, count)
            if (viewModel.loadingState.value == ListLoadingState.SUCCESS || allItems.isNotEmpty()) {
                chatAdapter.notifyDataSetChanged()
            }
        }

        // Chat items
        viewModel.chatItems.observe(viewLifecycleOwner) { items ->
            allItems = items
            val query = binding.searchInput.text.toString().trim()
            submitFiltered(query)
            if (items.isNotEmpty() && query.isBlank()) {
                binding.recyclerView.post {
                    binding.recyclerView.scrollToPosition(chatAdapter.itemCount - 1)
                }
            }
        }

        viewModel.playback.observe(viewLifecycleOwner) {
            chatAdapter.refreshVisibleVoiceRows(binding.recyclerView)
        }

        // Search
        binding.searchInput.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                val q = s.toString().trim()
                submitFiltered(q)
            }
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })
    }

    private fun submitFiltered(query: String) {
        val filtered = if (query.isEmpty()) {
            allItems
        } else {
            allItems.filter { item ->
                when (item) {
                    is WhatsAppChatItem.MessageItem ->
                        item.message.textContent?.contains(query, ignoreCase = true) == true ||
                            item.message.mediaFileName?.contains(query, ignoreCase = true) == true ||
                            item.message.senderName.contains(query, ignoreCase = true)
                    is WhatsAppChatItem.SystemMessage -> item.text.contains(query, ignoreCase = true)
                    is WhatsAppChatItem.DateHeader -> false
                }
            }
        }
        val previousQuery = chatAdapter.searchQuery
        chatAdapter.searchQuery = query
        chatAdapter.submitList(filtered) {
            if (_binding != null) {
                if (previousQuery != query) chatAdapter.notifyDataSetChanged()
                searchResults.show(query, if (query.isBlank()) emptyList() else filtered.indices.toList())
                if (viewModel.loadingState.value != ListLoadingState.ERROR) {
                    binding.chatEmpty.setText(R.string.whatsapp_empty_search)
                    binding.chatEmpty.isVisible = query.isNotBlank() && filtered.isEmpty()
                }
            }
        }
    }

    private fun applyChatPalette(style: ChatBubbleStyle, whatsApp: Boolean) {
        val context = requireContext()
        fun color(id: Int) = ContextCompat.getColor(context, id)
        val chrome = color(if (whatsApp) R.color.stitch_wa_background else R.color.stitch_surface)
        val panel = color(if (whatsApp) R.color.stitch_wa_header else R.color.stitch_surface_container_high)
        val input = color(if (whatsApp) R.color.stitch_wa_bar else R.color.stitch_surface_container_high)
        val text = color(if (whatsApp) R.color.stitch_wa_text else R.color.stitch_on_surface)
        val muted = color(if (whatsApp) R.color.stitch_wa_secondary else R.color.stitch_on_surface_variant)
        val accent = color(if (whatsApp) R.color.stitch_wa_green else R.color.stitch_primary)
        binding.layoutSearch.setBackgroundColor(chrome)
        binding.searchInput.setTextColor(text)
        binding.searchInput.setHintTextColor(muted)
        binding.searchInput.compoundDrawableTintList = ColorStateList.valueOf(muted)
        binding.searchInput.backgroundTintList = ColorStateList.valueOf(if (whatsApp && input == chrome) panel else input)
        binding.jumpToDate.backgroundTintList = ColorStateList.valueOf(accent)
        binding.jumpToDate.imageTintList = ColorStateList.valueOf(
            color(if (whatsApp) R.color.stitch_pure_black else R.color.stitch_on_primary)
        )
        binding.fabScrollDown.backgroundTintList = ColorStateList.valueOf(panel)
        binding.fabScrollDown.imageTintList = ColorStateList.valueOf(muted)
        binding.chatEmpty.setTextColor(muted)
        style.separator(binding.tvFloatingDate)

        val fill = GradientDrawable().apply { setColor(style.backgroundColor) }
        val tile = ContextCompat.getDrawable(context, R.drawable.ic_archive_doodles)
        binding.recyclerView.background = if (whatsApp && tile != null) {
            val bitmap = Bitmap.createBitmap(tile.intrinsicWidth, tile.intrinsicHeight, Bitmap.Config.ARGB_8888)
            tile.setBounds(0, 0, bitmap.width, bitmap.height)
            tile.alpha = 19
            tile.draw(Canvas(bitmap))
            LayerDrawable(arrayOf(fill, BitmapDrawable(resources, bitmap).apply {
                setTileModeXY(Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            }))
        } else fill
    }

    fun focusSearch() {
        val input = _binding?.searchInput ?: return
        input.requestFocus()
        androidx.core.view.WindowCompat.getInsetsController(requireActivity().window, input)
            .show(androidx.core.view.WindowInsetsCompat.Type.ime())
    }

    fun jumpToTimestamp(timestamp: Long) {
        val input = _binding?.searchInput ?: return
        input.text?.clear()
        val index = allItems.indexOfFirst {
            it is WhatsAppChatItem.MessageItem && it.message.timestamp >= timestamp
        }
        if (index >= 0) chatAdapter.submitList(allItems) {
            _binding?.recyclerView?.scrollToPosition(index)
        }
    }

    private fun updateFloatingDate(firstVisiblePosition: Int) {
        if (firstVisiblePosition < 0 || firstVisiblePosition >= chatAdapter.currentList.size) return
        for (i in firstVisiblePosition downTo 0) {
            val item = chatAdapter.currentList.getOrNull(i)
            if (item is WhatsAppChatItem.DateHeader) {
                binding.tvFloatingDate.text = item.dateLabel
                binding.tvFloatingDate.visibility = View.VISIBLE
                return
            }
        }
        binding.tvFloatingDate.visibility = View.GONE
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
