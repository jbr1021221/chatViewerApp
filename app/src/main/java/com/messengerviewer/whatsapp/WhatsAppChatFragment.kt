package com.messengerviewer.whatsapp

import android.os.Bundle
import android.content.res.ColorStateList
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.messengerviewer.ChatChrome
import com.messengerviewer.whatsappSearchableText
import com.messengerviewer.ChatIntro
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
    private lateinit var chrome: ChatChrome
    private lateinit var chatAdapter: WhatsAppChatAdapter
    private var intro: ChatIntro? = null
    private var allItems: List<WhatsAppChatItem> = emptyList()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentWhatsappChatBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        searchResults = ChatSearchResults(binding.searchResults.root, binding.recyclerView)
        val platform = ChatStylePreference.read(requireContext()).forSource(ChatPlatform.WHATSAPP)
        val style = ChatBubbleStyle(requireContext(), platform)
        val activity = requireActivity() as WhatsAppChatActivity
        chrome = ChatChrome(activity, platform)
        binding.relinkAttachments.apply {
            setOnClickListener { activity.linkAttachmentFolder() }
            backgroundTintList = ColorStateList.valueOf(chrome.panel)
            setTextColor(chrome.text)
            iconTint = ColorStateList.valueOf(chrome.accent)
            cornerRadius = resources.getDimensionPixelSize(R.dimen.stitch_radius_lg)
        }
        if (!chrome.isWhatsApp) chrome.wallpaper(binding.recyclerView)
        chrome.composer(activity, binding.composer, binding.searchResults, searchResults)
        chrome.empty(binding.chatEmpty)
        binding.fabScrollDown.backgroundTintList = ColorStateList.valueOf(chrome.panel)
        binding.fabScrollDown.imageTintList = ColorStateList.valueOf(chrome.accent)
        chrome.scrollToLatestButton(binding.fabScrollDown)
        style.floatingDate(binding.tvFloatingDate)
        chatAdapter = WhatsAppChatAdapter(viewModel, requireContext(), platform, activity::linkAttachmentFolder)

        ChatBubbleStyle.installScrollGradient(binding.recyclerView)
        intro = if (chrome.isMessenger) ChatIntro(chrome) else null
        val layoutManager = LinearLayoutManager(requireContext()).apply { stackFromEnd = !chrome.isMessenger }
        binding.recyclerView.apply {
            adapter = intro?.prependTo(chatAdapter) ?: chatAdapter
            this.layoutManager = layoutManager

        }

        val hideDate = Runnable { _binding?.tvFloatingDate?.visibility = View.GONE }

        // Scroll to bottom FAB
        binding.fabScrollDown.hide()
        binding.recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                val lm = rv.layoutManager as LinearLayoutManager
                val lastPosition = lm.findLastVisibleItemPosition()
                val last = intro?.timelinePosition(lastPosition) ?: lastPosition
                val total = chatAdapter.itemCount
                val canReturn = if (chrome.isWhatsApp) rv.canScrollVertically(1) else last < total - 3
                if (total > 0 && canReturn) binding.fabScrollDown.show()
                else binding.fabScrollDown.hide()

                // Update floating date label
                val firstPosition = lm.findFirstVisibleItemPosition()
                val first = intro?.timelinePosition(firstPosition) ?: firstPosition
                if (first >= 0 && (!chrome.isWhatsApp || (dy != 0 &&
                        chatAdapter.currentList.getOrNull(first) !is WhatsAppChatItem.DateHeader))) {
                    updateFloatingDate(first)
                } else if (chrome.isWhatsApp || intro != null) binding.tvFloatingDate.visibility = View.GONE
                if (chrome.isWhatsApp || platform == ChatPlatform.MESSENGER) {
                    binding.tvFloatingDate.removeCallbacks(hideDate)
                    binding.tvFloatingDate.postDelayed(hideDate, 1500)
                }
            }
        })
        fun scrollToLatest() {
            val last = chatAdapter.itemCount - 1
            binding.recyclerView.scrollToPosition(intro?.displayPosition(last) ?: last)
        }
        binding.fabScrollDown.setOnClickListener { scrollToLatest() }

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

        if (chrome.isWhatsApp) {
            viewModel.conversation.observe(viewLifecycleOwner) { chatAdapter.refreshSenderVisibility() }
            viewModel.starredTimestamps.observe(viewLifecycleOwner) { chatAdapter.notifyDataSetChanged() }
        }

        // Chat items
        viewModel.chatItems.observe(viewLifecycleOwner) { items ->
            allItems = items
            val query = binding.composer.searchInput.text.toString().trim()
            submitFiltered(query)
            if (items.isNotEmpty() && query.isBlank()) {
                binding.recyclerView.post { if (_binding != null) scrollToLatest() }
            }
        }

        viewModel.playback.observe(viewLifecycleOwner) {
            chatAdapter.refreshVisibleVoiceRows(binding.recyclerView)
        }

        // Search
        binding.composer.searchInput.addTextChangedListener(object : TextWatcher {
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
                        whatsappSearchableText(item.message.textContent)?.contains(query, ignoreCase = true) == true ||
                            item.message.mediaFileName?.contains(query, ignoreCase = true) == true ||
                            item.message.senderName.contains(query, ignoreCase = true)
                    is WhatsAppChatItem.SystemMessage -> item.text.contains(query, ignoreCase = true)
                    is WhatsAppChatItem.DateHeader -> false
                }
            }
        }
        intro?.display(if (query.isEmpty() && filtered.isNotEmpty())
            requireActivity().intent.getStringExtra("contact_name") else null)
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

    fun focusSearch() {
        val input = _binding?.composer?.searchInput ?: return
        input.requestFocus()
        androidx.core.view.WindowCompat.getInsetsController(requireActivity().window, input)
            .show(androidx.core.view.WindowInsetsCompat.Type.ime())
    }

    fun jumpToTimestamp(timestamp: Long) {
        val input = _binding?.composer?.searchInput ?: return
        input.text?.clear()
        val index = allItems.indexOfFirst {
            it is WhatsAppChatItem.MessageItem && it.message.timestamp >= timestamp
        }
        if (index >= 0) chatAdapter.submitList(allItems) {
            _binding?.recyclerView?.scrollToPosition(intro?.displayPosition(index) ?: index)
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

    override fun onResume() {
        super.onResume()
        if (chrome.isWhatsApp) {
            chrome.whatsappWallpaper(binding.recyclerView, binding.whatsappWallpaper)
            chatAdapter.refreshSenderVisibility()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
