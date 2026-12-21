package com.messengerviewer.unified

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Patterns
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.messengerviewer.ChatBubbleStyle
import com.messengerviewer.ChatChrome
import com.messengerviewer.ChatIntro
import com.messengerviewer.ChatSearchResults
import com.messengerviewer.ChatStylePreference
import com.messengerviewer.ImageViewerActivity
import com.messengerviewer.R
import com.messengerviewer.VideoPlayerActivity
import com.messengerviewer.databinding.FragmentUnifiedChatBinding
import com.messengerviewer.showArchiveDatePicker
import java.text.DateFormat
import java.util.Date

class UnifiedChatFragment : Fragment() {
    private var _binding: FragmentUnifiedChatBinding? = null
    private val binding get() = _binding!!
    private val viewModel: UnifiedChatViewModel by activityViewModels()
    private lateinit var searchResults: ChatSearchResults
    private lateinit var adapter: UnifiedChatAdapter
    private lateinit var layout: LinearLayoutManager
    private var intro: ChatIntro? = null
    private val sourceChips = linkedMapOf<UnifiedFilter.Source, Chip>()
    private var lastTimeline: UnifiedTimeline? = null
    private var matches: List<String> = emptyList()
    private var restoredMatch: String? = null
    private var restoredAnchor: Anchor? = null
    private var pendingJump: String? = null

    private data class Anchor(val id: String, val offset: Int)

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentUnifiedChatBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val selection = ChatStylePreference.read(requireContext())
        val skin = selection.forSource(ChatPlatform.MESSENGER)
        val chrome = ChatChrome(requireContext(), skin)
        restoredMatch = savedInstanceState?.getString("match")
        restoredAnchor = savedInstanceState?.getString("anchor")?.let {
            Anchor(it, savedInstanceState.getInt("offset"))
        }
        pendingJump = savedInstanceState?.getString("jump")
        binding.composer.searchInput.setText(viewModel.searchQuery)
        searchResults = ChatSearchResults(binding.searchResults.root, binding.recyclerView)
        chrome.wallpaper(binding.recyclerView)
        chrome.composer(requireActivity(), binding.composer, binding.searchResults, searchResults)
        chrome.empty(binding.tvEmptyMessage)
        adapter = UnifiedChatAdapter(
            onPlayAudio = viewModel::playAudio,
            onStopAudio = viewModel::stopAudio,
            currentPlayingUri = { viewModel.currentPlayingUri.value },
            onOpenImage = { openMedia(it, ImageViewerActivity::class.java) },
            onOpenVideo = { openMedia(it, VideoPlayerActivity::class.java) },
            onOpenDocument = ::openDocument,
            bubbleOverride = when (selection) {
                ChatStylePreference.MESSENGER, ChatStylePreference.INSTAGRAM -> skin
                else -> null
            },
            messengerChrome = chrome.isMessenger,
            onStarMenu = ::messageActions
        ).apply { stateRestorationPolicy = RecyclerView.Adapter.StateRestorationPolicy.PREVENT_WHEN_EMPTY }
        ChatBubbleStyle.installScrollGradient(binding.recyclerView)
        intro = if (chrome.isMessenger) ChatIntro(chrome) else null
        layout = LinearLayoutManager(requireContext()).apply { stackFromEnd = !chrome.isMessenger }
        binding.recyclerView.adapter = intro?.prependTo(adapter) ?: adapter
        binding.recyclerView.layoutManager = layout
        binding.recyclerView.itemAnimator = null

        binding.chipAll.setOnClickListener { viewModel.selectFilter(UnifiedFilter.All); selectChips() }
        binding.chipMessenger.setOnClickListener {
            viewModel.selectFilter(UnifiedFilter.Platform(ChatPlatform.MESSENGER)); selectChips()
        }
        binding.chipWhatsApp.setOnClickListener {
            viewModel.selectFilter(UnifiedFilter.Platform(ChatPlatform.WHATSAPP)); selectChips()
        }
        binding.composer.searchInput.doAfterTextChanged { viewModel.searchMessages(it.toString()) }

        viewModel.currentProfile.observe(viewLifecycleOwner) { profile ->
            profile ?: return@observe
            adapter.sourceLabels = profile.sources.orEmpty().associate { it.id to it.label }
            adapter.receivedName = profile.displayName.takeIf { profile.useDisplayNameForReceived }
            adapter.notifyDataSetChanged()
            setupChips(profile.sources.orEmpty())
        }
        viewModel.currentPlayingUri.observe(viewLifecycleOwner) { adapter.notifyDataSetChanged() }
        viewModel.starred.observe(viewLifecycleOwner) {
            adapter.starredIds = it
            adapter.notifyDataSetChanged()
        }
        viewModel.unavailableSources.observe(viewLifecycleOwner) { unavailable ->
            binding.unavailableSources.isVisible = unavailable.isNotEmpty()
            binding.unavailableSources.text = resources.getQuantityString(
                R.plurals.unified_unavailable_sources, unavailable.size, unavailable.size
            )
            binding.unavailableSources.setOnClickListener { relink(unavailable) }
        }
        viewModel.sourcesRemaining.observe(viewLifecycleOwner) {
            binding.loadingSources.isVisible = it > 0
            updateEmpty()
        }
        viewModel.timeline.observe(viewLifecycleOwner, ::renderTimeline)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (_binding != null) {
            val anchor = currentAnchor() ?: restoredAnchor
            outState.putString("anchor", anchor?.id)
            outState.putInt("offset", anchor?.offset ?: 0)
            outState.putString("match", matches.getOrNull(searchResults.selectedIndex) ?: restoredMatch)
            outState.putString("jump", pendingJump)
        }
        super.onSaveInstanceState(outState)
    }

    private fun setupChips(sources: List<UnifiedSource>) {
        val platforms = sources.groupingBy { it.platform }.eachCount()
        binding.chipMessenger.isVisible = ChatPlatform.MESSENGER in platforms
        binding.chipWhatsApp.isVisible = ChatPlatform.WHATSAPP in platforms
        sourceChips.values.forEach(binding.chipGroup::removeView)
        sourceChips.clear()
        val spacing = (6 * resources.displayMetrics.density).toInt()
        sources.filter { (platforms[it.platform] ?: 0) > 1 }.forEach { source ->
            val filter = UnifiedFilter.Source(source.id)
            val chip = layoutInflater.inflate(R.layout.item_unified_source_chip, binding.chipGroup, false) as Chip
            chip.text = source.label
            chip.setOnClickListener { viewModel.selectFilter(filter); selectChips() }
            sourceChips[filter] = chip
            binding.chipGroup.addView(chip, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = spacing })
        }
        selectChips()
    }

    private fun selectChips() {
        val filter = viewModel.filter
        binding.chipAll.isChecked = filter == UnifiedFilter.All
        binding.chipMessenger.isChecked = filter == UnifiedFilter.Platform(ChatPlatform.MESSENGER)
        binding.chipWhatsApp.isChecked = filter == UnifiedFilter.Platform(ChatPlatform.WHATSAPP)
        sourceChips.forEach { (key, chip) -> chip.isChecked = filter == key }
    }

    private fun currentAnchor(): Anchor? {
        val first = layout.findFirstVisibleItemPosition()
        val last = layout.findLastVisibleItemPosition()
        if (first < 0) return null
        for (position in first..last) {
            val index = intro?.timelinePosition(position) ?: position
            val message = (adapter.currentList.getOrNull(index) as? UnifiedChatItem.MessageItem)?.message ?: continue
            val row = layout.findViewByPosition(position) ?: continue
            return Anchor(message.id, layout.getDecoratedTop(row) - binding.recyclerView.paddingTop)
        }
        return null
    }

    private fun renderTimeline(timeline: UnifiedTimeline) {
        val previous = lastTimeline
        val sameView = previous != null && previous.query == timeline.query && previous.filter == timeline.filter
        val anchor = restoredAnchor ?: if (sameView) currentAnchor() else null
        val previousQuery = adapter.searchQuery
        adapter.searchQuery = timeline.query
        intro?.display(if (timeline.query.isBlank() && timeline.items.isNotEmpty())
            viewModel.currentProfile.value?.displayName else null)
        adapter.submitList(timeline.items) {
            if (_binding == null) return@submitList
            lastTimeline = timeline
            selectChips()
            if (previousQuery != timeline.query) adapter.notifyDataSetChanged()
            val rows = if (timeline.query.isBlank()) emptyList() else timeline.items.mapIndexedNotNull { i, item ->
                (item as? UnifiedChatItem.MessageItem)?.let { i to it.message.id }
            }
            val match = restoredMatch ?: if (sameView) matches.getOrNull(searchResults.selectedIndex) else null
            val index = rows.indexOfFirst { it.second == match }
            matches = rows.map { it.second }
            val jump = pendingJump?.let { targetPosition(timeline, it) }
            val anchorPosition = anchor?.let { targetPosition(timeline, it.id) }
            searchResults.show(timeline.query, rows.map { displayPosition(it.first) },
                selectedIndex = index.coerceAtLeast(0), scroll = index < 0 && anchorPosition == null && jump == null)
            if (jump != null) {
                pendingJump = null
                layout.scrollToPositionWithOffset(jump, 0)
            } else if (anchorPosition != null) {
                layout.scrollToPositionWithOffset(anchorPosition, anchor.offset)
            } else if (timeline.query.isBlank() && timeline.items.isNotEmpty() && (!sameView || previous?.items.isNullOrEmpty())) {
                binding.recyclerView.scrollToPosition(displayPosition(timeline.items.lastIndex))
            }
            if (timeline.items.isNotEmpty()) {
                restoredAnchor = null
                restoredMatch = null
            }
            updateEmpty()
        }
    }

    private fun displayPosition(index: Int): Int = intro?.displayPosition(index) ?: index

    private fun targetPosition(timeline: UnifiedTimeline, id: String): Int? {
        val visibleId = timeline.aliases[id] ?: id
        return timeline.items.indexOfFirst { it is UnifiedChatItem.MessageItem && it.message.id == visibleId }
            .takeIf { it >= 0 }?.let(::displayPosition)
    }

    private fun updateEmpty() {
        if (_binding == null) return
        binding.tvEmptyMessage.setText(if (viewModel.searchQuery.isNotBlank()) R.string.chat_no_results
            else R.string.chat_empty_archive)
        binding.layoutEmpty.isVisible = adapter.currentList.isEmpty() && (viewModel.sourcesRemaining.value ?: 0) == 0
    }

    fun toggleSearch() {
        if (_binding == null) return
        val input = binding.composer.searchInput
        input.requestFocus()
        WindowCompat.getInsetsController(requireActivity().window, input).show(WindowInsetsCompat.Type.ime())
    }

    private fun relink(sources: List<UnifiedSource>) {
        if (sources.size == 1) {
            (activity as? UnifiedChatActivity)?.editSources(sources.first().id)
        } else if (sources.isNotEmpty()) {
            MaterialAlertDialogBuilder(requireContext()).setTitle("Relink source")
                .setItems(sources.map { it.label }.toTypedArray()) { _, index ->
                    (activity as? UnifiedChatActivity)?.editSources(sources[index].id)
                }.show()
        }
    }

    private fun messageActions(message: UnifiedMessage) {
        val starred = message.id in viewModel.starred.value.orEmpty()
        MaterialAlertDialogBuilder(requireContext()).setItems(arrayOf(if (starred) "Unstar" else "Star")) { _, _ ->
            viewModel.toggleStar(message.id)
        }.show()
    }

    fun showShared() {
        val categories = arrayOf("Photos", "Videos", "Voice", "Documents", "Links", "Starred")
        MaterialAlertDialogBuilder(requireContext()).setTitle("Shared items")
            .setItems(categories) { _, index ->
                if (index == 5) showStarred() else {
                    val messages = viewModel.allMessages.value.orEmpty()
                    val type = listOf(UnifiedMediaType.IMAGE, UnifiedMediaType.VIDEO, UnifiedMediaType.AUDIO,
                        UnifiedMediaType.FILE).getOrNull(index)
                    showMessageList(categories[index], if (type != null) messages.filter { it.mediaType == type }
                        else messages.filter { it.textContent?.let { text -> Patterns.WEB_URL.matcher(text).find() } == true })
                }
            }.show()
    }

    fun showStarred() = showMessageList("Starred", viewModel.starredMessages())

    private fun showMessageList(title: String, messages: List<UnifiedMessage>) {
        val ordered = messages.asReversed()
        val format = DateFormat.getDateInstance(DateFormat.MEDIUM)
        val labels = viewModel.currentProfile.value?.sources.orEmpty().associate { it.id to it.label }
        val builder = MaterialAlertDialogBuilder(requireContext()).setTitle(title)
            .setNegativeButton(android.R.string.cancel, null)
        if (ordered.isEmpty()) builder.setMessage(if (title == "Starred")
            "Long-press a message and choose Star" else "No items in this archive")
        else builder.setItems(ordered.map {
            val detail = it.textContent?.take(140) ?: it.mediaFileName ?: it.mediaType.name
            "${labels[it.sourceId] ?: it.platform.sourceName} · ${format.format(Date(it.timestamp))}\n$detail"
        }.toTypedArray()) { _, index -> jumpTo(ordered[index].id) }
        builder.show()
    }

    fun showDates() {
        val rows = viewModel.allMessages.value.orEmpty()
        if (rows.none { it.timestamp > 0 }) {
            Toast.makeText(requireContext(), "No dated messages", Toast.LENGTH_SHORT).show()
            return
        }
        showArchiveDatePicker(requireContext(), rows.map { it.timestamp }) { day ->
            rows.firstOrNull { it.timestamp >= day }?.let { jumpTo(it.id) }
        }
    }

    private fun jumpTo(id: String) {
        pendingJump = id
        val current = lastTimeline
        if (current?.filter == UnifiedFilter.All && current.query.isBlank()) {
            targetPosition(current, id)?.let {
                pendingJump = null
                layout.scrollToPositionWithOffset(it, 0)
            }
        }
        if (pendingJump != null) {
            binding.searchResults.searchClose.performClick()
            viewModel.selectFilter(UnifiedFilter.All)
        }
    }

    override fun onDestroyView() {
        _binding = null
        lastTimeline = null
        matches = emptyList()
        sourceChips.clear()
        super.onDestroyView()
    }

    private fun openMedia(uri: String, target: Class<*>) {
        startActivity(Intent(requireContext(), target).apply {
            putExtra("uri", uri)
            if (target == ImageViewerActivity::class.java) putStringArrayListExtra("uris", arrayListOf(uri))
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
}
