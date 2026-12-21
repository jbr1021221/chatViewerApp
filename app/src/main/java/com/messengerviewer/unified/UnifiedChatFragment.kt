package com.messengerviewer.unified

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.recyclerview.widget.LinearLayoutManager
import com.messengerviewer.ChatSearchResults
import com.messengerviewer.ChatStylePreference
import com.messengerviewer.ChatChrome
import com.messengerviewer.ChatIntro
import com.messengerviewer.R
import com.messengerviewer.ChatBubbleStyle
import com.messengerviewer.ImageViewerActivity
import com.messengerviewer.VideoPlayerActivity
import com.messengerviewer.databinding.FragmentUnifiedChatBinding

class UnifiedChatFragment : Fragment() {

    private var _binding: FragmentUnifiedChatBinding? = null
    private val binding get() = _binding!!
    private val viewModel: UnifiedChatViewModel by activityViewModels()
    private lateinit var searchResults: ChatSearchResults
    private lateinit var adapter: UnifiedChatAdapter
    private var intro: ChatIntro? = null
    private var currentProfile: PersonProfile? = null

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = FragmentUnifiedChatBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        searchResults = ChatSearchResults(binding.searchResults.root, binding.recyclerView)
        val selection = ChatStylePreference.read(requireContext())
        val skin = selection.forSource(ChatPlatform.MESSENGER)
        val chrome = ChatChrome(requireContext(), skin)
        chrome.wallpaper(binding.recyclerView)
        chrome.composer(requireActivity(), binding.composer, binding.searchResults, searchResults)
        chrome.empty(binding.tvEmptyMessage)
        adapter = UnifiedChatAdapter(
            onPlayAudio = { uri -> viewModel.playAudio(uri) },
            onStopAudio = { viewModel.stopAudio() },
            currentPlayingUri = { viewModel.currentPlayingUri.value },
            onOpenImage = { openImage(it) },
            onOpenVideo = { openVideo(it) },
            onOpenDocument = { openDocument(it) },
            bubbleOverride = when (selection) {
                ChatStylePreference.MESSENGER, ChatStylePreference.INSTAGRAM -> skin
                else -> null
            },
            messengerChrome = chrome.isMessenger
        )
        ChatBubbleStyle.installScrollGradient(binding.recyclerView)
        intro = if (chrome.isMessenger) ChatIntro(chrome) else null
        binding.recyclerView.adapter = intro?.prependTo(adapter) ?: adapter
        binding.recyclerView.layoutManager = LinearLayoutManager(requireContext()).apply {
            stackFromEnd = !chrome.isMessenger
        }

        setupChips()
        setupSearch()
        observeViewModel()
    }

    private fun setupChips() {
        binding.chipAll.isChecked = true

        binding.chipAll.setOnClickListener {
            selectChip(null)
            viewModel.filterByPlatform(null)
        }
        binding.chipMessenger.setOnClickListener { viewModel.filterByPlatform(ChatPlatform.MESSENGER) }
        binding.chipWhatsApp.setOnClickListener { viewModel.filterByPlatform(ChatPlatform.WHATSAPP) }
    }

    private fun setupSearch() {
        binding.composer.searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                viewModel.searchMessages(s?.toString() ?: "")
            }
        })
    }

    private fun observeViewModel() {
        viewModel.currentProfile.observe(viewLifecycleOwner) { profile ->
            currentProfile = profile
            updateChipAvailability()
        }

        viewModel.activePlatformFilter.observe(viewLifecycleOwner) { platform ->
            selectChip(platform)
            updateEmptyMessage()
        }

        viewModel.loadingState.observe(viewLifecycleOwner) { state ->
            binding.layoutLoading.visibility =
                if (state == UnifiedLoadingState.LOADING) View.VISIBLE else View.GONE
            updateEmptyMessage()
        }

        viewModel.currentPlayingUri.observe(viewLifecycleOwner) {
            adapter.notifyDataSetChanged()
        }

        viewModel.chatItems.observe(viewLifecycleOwner) { items ->
            val query = binding.composer.searchInput.text.toString().trim()
            intro?.display(if (query.isBlank() && items.isNotEmpty()) currentProfile?.displayName else null)
            val previousQuery = adapter.searchQuery
            adapter.searchQuery = query
            adapter.submitList(items) {
                if (_binding != null) {
                    if (previousQuery != query) adapter.notifyDataSetChanged()
                    searchResults.show(query, if (query.isBlank()) emptyList() else items.indices.filter {
                        items[it] is UnifiedChatItem.MessageItem
                    })
                    if (query.isBlank() && items.isNotEmpty()) {
                        binding.recyclerView.scrollToPosition(intro?.displayPosition(items.lastIndex) ?: items.lastIndex)
                    }
                }
            }
            binding.layoutEmpty.visibility =
                if (items.isEmpty() && viewModel.loadingState.value != UnifiedLoadingState.LOADING)
                    View.VISIBLE else View.GONE
            updateEmptyMessage()

        }
    }

    fun toggleSearch() {
        val input = binding.composer.searchInput
        input.requestFocus()
        androidx.core.view.WindowCompat.getInsetsController(requireActivity().window, input)
            .show(androidx.core.view.WindowInsetsCompat.Type.ime())
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun updateChipAvailability() {
        binding.chipMessenger.visibility = if (isLinked(ChatPlatform.MESSENGER)) View.VISIBLE else View.GONE
        binding.chipWhatsApp.visibility = if (isLinked(ChatPlatform.WHATSAPP)) View.VISIBLE else View.GONE
    }

    private fun isLinked(platform: ChatPlatform): Boolean {
        val profile = currentProfile ?: return false
        return when (platform) {
            ChatPlatform.MESSENGER -> profile.messengerFileUri != null
            ChatPlatform.WHATSAPP -> profile.whatsappFileUri != null
            ChatPlatform.INSTAGRAM -> false
        }
    }

    private fun selectChip(platform: ChatPlatform?) {
        binding.chipAll.isChecked = platform == null
        binding.chipMessenger.isChecked = platform == ChatPlatform.MESSENGER
        binding.chipWhatsApp.isChecked = platform == ChatPlatform.WHATSAPP
    }

    private fun updateEmptyMessage() {
        if (binding.composer.searchInput.text.isNotBlank()) {
            binding.tvEmptyMessage.setText(R.string.chat_no_results)
            return
        }
        binding.tvEmptyMessage.text = when (viewModel.activePlatformFilter.value) {
            null -> "No messages found"
            ChatPlatform.MESSENGER -> "No Messenger messages found"
            ChatPlatform.WHATSAPP -> "No WhatsApp messages found"
            ChatPlatform.INSTAGRAM -> "Instagram is not supported yet"
        }
    }

    private fun openImage(uri: String) {
        startActivity(Intent(requireContext(), ImageViewerActivity::class.java).apply {
            putExtra("uri", uri)
            putStringArrayListExtra("uris", arrayListOf(uri))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        })
    }

    private fun openVideo(uri: String) {
        startActivity(Intent(requireContext(), VideoPlayerActivity::class.java).apply {
            putExtra("uri", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        })
    }

    private fun openDocument(uri: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse(uri), "*/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
        } catch (_: Exception) {
            Toast.makeText(requireContext(), "No app can open this file", Toast.LENGTH_SHORT).show()
        }
    }

    private fun ChatPlatform.label(): String = when (this) {
        ChatPlatform.MESSENGER -> "Messenger"
        ChatPlatform.WHATSAPP -> "WhatsApp"
        ChatPlatform.INSTAGRAM -> "Instagram"
    }
}
