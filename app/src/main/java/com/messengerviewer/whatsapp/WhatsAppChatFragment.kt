package com.messengerviewer.whatsapp

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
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
        chatAdapter = WhatsAppChatAdapter(viewModel, requireContext(), platform)

        ChatBubbleStyle.installScrollGradient(binding.recyclerView)
        val layoutManager = LinearLayoutManager(requireContext()).apply { stackFromEnd = true }
        binding.recyclerView.apply {
            adapter = chatAdapter
            this.layoutManager = layoutManager
            setBackgroundColor(style.backgroundColor)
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
            binding.progressBar.visibility = if (state == ListLoadingState.LOADING) View.VISIBLE else View.GONE
        }

        // Chat items
        viewModel.chatItems.observe(viewLifecycleOwner) { items ->
            allItems = items
            val query = binding.searchInput.text?.toString()?.trim()?.lowercase() ?: ""
            submitFiltered(query)
            if (items.isNotEmpty() && query.isBlank()) {
                binding.recyclerView.post {
                    binding.recyclerView.scrollToPosition(chatAdapter.itemCount - 1)
                }
            }
        }

        // Audio playback changes → refresh adapter for play/pause icon
        viewModel.currentPlayingUri.observe(viewLifecycleOwner) {
            chatAdapter.notifyDataSetChanged()
        }

        // Search
        binding.searchInput.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString()?.trim()?.lowercase() ?: ""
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
                        item.message.textContent?.lowercase()?.contains(query) == true ||
                        item.message.senderName.lowercase().contains(query)
                    is WhatsAppChatItem.SystemMessage -> item.text.lowercase().contains(query)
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
            }
        }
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
