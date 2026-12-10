package com.messengerviewer.unified

import android.content.Intent
import android.graphics.Color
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
import com.google.android.material.chip.Chip
import com.messengerviewer.ChatBubbleStyle
import com.messengerviewer.ImageViewerActivity
import com.messengerviewer.VideoPlayerActivity
import com.messengerviewer.databinding.FragmentUnifiedChatBinding

class UnifiedChatFragment : Fragment() {

    private var _binding: FragmentUnifiedChatBinding? = null
    private val binding get() = _binding!!
    private val viewModel: UnifiedChatViewModel by activityViewModels()
    private lateinit var adapter: UnifiedChatAdapter
    private var currentProfile: PersonProfile? = null

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = FragmentUnifiedChatBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        adapter = UnifiedChatAdapter(
            onPlayAudio = { uri -> viewModel.playAudio(uri) },
            onStopAudio = { viewModel.stopAudio() },
            currentPlayingUri = { viewModel.currentPlayingUri.value },
            onOpenImage = { openImage(it) },
            onOpenVideo = { openVideo(it) },
            onOpenDocument = { openDocument(it) }
        )
        ChatBubbleStyle.installScrollGradient(binding.recyclerView)
        binding.recyclerView.adapter = adapter
        binding.recyclerView.layoutManager = LinearLayoutManager(requireContext()).apply {
            stackFromEnd = true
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
        binding.chipMessenger.setOnClickListener {
            if (!isLinked(ChatPlatform.MESSENGER)) {
                showUnlinkedToast(ChatPlatform.MESSENGER)
                selectChip(viewModel.activePlatformFilter.value)
                return@setOnClickListener
            }
            selectChip(ChatPlatform.MESSENGER)
            viewModel.filterByPlatform(ChatPlatform.MESSENGER)
        }
        binding.chipWhatsApp.setOnClickListener {
            if (!isLinked(ChatPlatform.WHATSAPP)) {
                showUnlinkedToast(ChatPlatform.WHATSAPP)
                selectChip(viewModel.activePlatformFilter.value)
                return@setOnClickListener
            }
            selectChip(ChatPlatform.WHATSAPP)
            viewModel.filterByPlatform(ChatPlatform.WHATSAPP)
        }
        binding.chipInstagram.setOnClickListener {
            Toast.makeText(requireContext(), "Instagram is not supported yet", Toast.LENGTH_SHORT).show()
            selectChip(viewModel.activePlatformFilter.value)
        }
    }

    private fun setupSearch() {
        binding.searchInput.addTextChangedListener(object : TextWatcher {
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
            adapter.submitList(items)
            binding.layoutEmpty.visibility =
                if (items.isEmpty() && viewModel.loadingState.value != UnifiedLoadingState.LOADING)
                    View.VISIBLE else View.GONE
            updateEmptyMessage()
            if (items.isNotEmpty()) {
                binding.recyclerView.scrollToPosition(items.size - 1)
            }
        }
    }

    fun toggleSearch() {
        val visible = binding.layoutSearch.visibility == View.VISIBLE
        binding.layoutSearch.visibility = if (visible) View.GONE else View.VISIBLE
        if (!visible) binding.searchInput.requestFocus()
        else {
            binding.searchInput.text?.clear()
            viewModel.searchMessages("")
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun updateChipAvailability() {
        styleChip(binding.chipMessenger, isLinked(ChatPlatform.MESSENGER))
        styleChip(binding.chipWhatsApp, isLinked(ChatPlatform.WHATSAPP))
        styleChip(binding.chipInstagram, false)
        binding.chipAll.alpha = 1f
    }

    private fun styleChip(chip: Chip, linked: Boolean) {
        chip.alpha = if (linked) 1f else 0.45f
        chip.setTextColor(if (linked) Color.rgb(40, 40, 40) else Color.rgb(135, 135, 135))
        chip.isCheckable = true
        chip.isEnabled = true
    }

    private fun isLinked(platform: ChatPlatform): Boolean {
        val profile = currentProfile ?: return false
        return when (platform) {
            ChatPlatform.MESSENGER -> profile.messengerFileUri != null
            ChatPlatform.WHATSAPP -> profile.whatsappFileUri != null
            ChatPlatform.INSTAGRAM -> false
        }
    }

    private fun showUnlinkedToast(platform: ChatPlatform) {
        val name = platform.label()
        Toast.makeText(
            requireContext(),
            "$name is not linked for this chat. Add it from Edit Profile.",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun selectChip(platform: ChatPlatform?) {
        binding.chipAll.isChecked = platform == null
        binding.chipMessenger.isChecked = platform == ChatPlatform.MESSENGER
        binding.chipWhatsApp.isChecked = platform == ChatPlatform.WHATSAPP
        binding.chipInstagram.isChecked = false
    }

    private fun updateEmptyMessage() {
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
