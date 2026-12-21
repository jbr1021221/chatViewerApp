package com.messengerviewer.unified

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.util.Patterns
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.core.graphics.ColorUtils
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
import com.messengerviewer.databinding.ChatComposerBinding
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
    private lateinit var chrome: ChatChrome
    private lateinit var composer: ChatComposerBinding
    private lateinit var skin: ChatPlatform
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
        val host = requireActivity() as UnifiedChatActivity
        skin = host.chatSkin.value ?: ChatStylePreference.read(requireContext()).unifiedPlatform(
            viewModel.currentProfile.value?.sources.orEmpty(), viewModel.allMessages.value.orEmpty()
        )
        chrome = ChatChrome(requireContext(), skin)
        composer = binding.composer
        restoredMatch = savedInstanceState?.getString("match")
        restoredAnchor = savedInstanceState?.getString("anchor")?.let {
            Anchor(it, savedInstanceState.getInt("offset"))
        }
        pendingJump = savedInstanceState?.getString("jump")
        searchResults = ChatSearchResults(binding.searchResults.root, binding.recyclerView)
        attachComposer(viewModel.searchQuery, false)
        applyChrome()
        adapter = UnifiedChatAdapter(
            onPlayAudio = viewModel::playAudio,
            onStopAudio = viewModel::stopAudio,
            currentPlayingUri = { viewModel.currentPlayingUri.value },
            onOpenImage = { openMedia(it, ImageViewerActivity::class.java) },
            onOpenVideo = { openMedia(it, VideoPlayerActivity::class.java) },
            onOpenDocument = ::openDocument,
            skin = skin,
            onStarMenu = ::messageActions
        ).apply { stateRestorationPolicy = RecyclerView.Adapter.StateRestorationPolicy.PREVENT_WHEN_EMPTY }
        ChatBubbleStyle.installScrollGradient(binding.recyclerView)
        intro = ChatIntro(ChatChrome(requireContext(), ChatPlatform.MESSENGER))
        layout = LinearLayoutManager(requireContext()).apply { stackFromEnd = !chrome.isMessenger }
        binding.recyclerView.adapter = intro?.prependTo(adapter) ?: adapter
        binding.recyclerView.layoutManager = layout
        binding.recyclerView.itemAnimator = null

        binding.chipAll.setOnClickListener { viewModel.selectFilter(UnifiedFilter.All); selectChips(); followVisiblePlatform() }
        binding.chipMessenger.setOnClickListener {
            viewModel.selectFilter(UnifiedFilter.Platform(ChatPlatform.MESSENGER)); selectChips(); followVisiblePlatform()
        }
        binding.chipWhatsApp.setOnClickListener {
            viewModel.selectFilter(UnifiedFilter.Platform(ChatPlatform.WHATSAPP)); selectChips(); followVisiblePlatform()
        }
        binding.unifiedLatest.setOnClickListener {
            val index = adapter.currentList.lastIndex
            if (index >= 0) binding.recyclerView.scrollToPosition(displayPosition(index))
        }
        binding.recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                binding.unifiedLatest.isVisible = recyclerView.canScrollVertically(1)
            }

            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                // Switch only once scrolling settles, so the header and composer do not flicker.
                if (newState == RecyclerView.SCROLL_STATE_IDLE) followVisiblePlatform()
            }
        })
        host.chatSkin.observe(viewLifecycleOwner, ::switchSkin)

        viewModel.currentProfile.observe(viewLifecycleOwner) { profile ->
            profile ?: return@observe
            adapter.showSourceGlyph = profile.sources.orEmpty().size > 1
            adapter.receivedName = profile.displayName.takeIf { profile.useDisplayNameForReceived }
            adapter.notifyDataSetChanged()
            setupChips(profile.sources.orEmpty())
        }
        viewModel.allMessages.observe(viewLifecycleOwner) { rows ->
            val participants = mutableMapOf<String, MutableSet<String>>()
            rows.forEach { row ->
                if (row.senderName.isNotBlank()) participants.getOrPut(row.sourceId) { mutableSetOf() }.add(row.senderName)
            }
            val groups = participants.filterValues { it.size >= 3 }.keys
            val showGlyph = viewModel.currentProfile.value?.sources.orEmpty().size > 1 ||
                rows.asSequence().map { it.platform }.distinct().take(2).count() > 1
            if (adapter.groupSources != groups || adapter.showSourceGlyph != showGlyph) {
                adapter.groupSources = groups
                adapter.showSourceGlyph = showGlyph
                adapter.notifyDataSetChanged()
            }
        }
        viewModel.currentPlayingUri.observe(viewLifecycleOwner) { adapter.notifyDataSetChanged() }
        viewModel.starred.observe(viewLifecycleOwner) {
            adapter.starredIds = it
            adapter.notifyDataSetChanged()
        }
        viewModel.unavailableSources.observe(viewLifecycleOwner) { unavailable ->
            binding.unavailableSources.isVisible = unavailable.isNotEmpty()
            binding.unavailableText.text = resources.getQuantityString(
                R.plurals.unified_unavailable_sources, unavailable.size, unavailable.size
            )
            binding.relinkSource.setOnClickListener { relink(unavailable) }
        }
        viewModel.sourcesRemaining.observe(viewLifecycleOwner) {
            binding.loadingSources.isVisible = it > 0
            updateEmpty()
        }
        viewModel.timeline.observe(viewLifecycleOwner, ::renderTimeline)
    }

    override fun onResume() {
        super.onResume()
        if (::chrome.isInitialized && chrome.isWhatsApp) displayWallpaper()
    }

    private fun attachComposer(text: String, focused: Boolean) {
        composer.searchInput.setText(text)
        composer.searchInput.setSelection(text.length)
        chrome.composer(requireActivity(), composer, binding.searchResults, searchResults)
        composer.searchInput.doAfterTextChanged { viewModel.searchMessages(it.toString()) }
        if (focused) {
            composer.searchInput.requestFocus()
            val input = composer.searchInput
            input.post {
                if (input.isAttachedToWindow && input.hasFocus()) {
                    WindowCompat.getInsetsController(requireActivity().window, input).show(WindowInsetsCompat.Type.ime())
                }
            }
        }
    }

    /**
     * In Auto the header, composer and wallpaper follow the platform of the messages on screen.
     * A platform chip locks them to that platform. A fixed Chat style in Settings locks them too.
     */
    private fun followVisiblePlatform() {
        if (_binding == null || !::adapter.isInitialized) return
        if (ChatStylePreference.read(requireContext()) != ChatStylePreference.AUTO) return
        val target = (viewModel.filter as? UnifiedFilter.Platform)?.platform ?: run {
            val first = layout.findFirstVisibleItemPosition()
            val last = layout.findLastVisibleItemPosition()
            if (first < 0 || last < 0) return
            if (adapter.currentList.isEmpty()) return
            val middle = (first + last) / 2
            val index = (intro?.timelinePosition(middle) ?: middle).coerceIn(0, adapter.currentList.lastIndex)
            adapter.platformAt(index)
        } ?: return
        if (target != skin) {
            val host = requireActivity() as UnifiedChatActivity
            host.skinFollowsScroll = true
            host.chatSkin.value = target
        }
    }

    private fun switchSkin(updated: ChatPlatform) {
        if (skin == updated) return
        val anchor = currentAnchor()
        val match = matches.getOrNull(searchResults.selectedIndex)
        val text = composer.searchInput.text.toString()
        val focused = composer.searchInput.hasFocus()
        val old = composer.root
        val parent = old.parent as ViewGroup
        val index = parent.indexOfChild(old)
        val params = old.layoutParams
        parent.removeView(old)
        composer = ChatComposerBinding.inflate(layoutInflater, parent, false)
        composer.root.id = old.id
        parent.addView(composer.root, index, params)
        skin = updated
        chrome = ChatChrome(requireContext(), updated)
        layout.stackFromEnd = !chrome.isMessenger
        adapter.skin = updated
        attachComposer(text, focused)
        applyChrome()
        setupChips(viewModel.currentProfile.value?.sources.orEmpty())
        restoredAnchor = anchor ?: restoredAnchor
        restoredMatch = match ?: restoredMatch
        adapter.notifyDataSetChanged()
        lastTimeline?.let(::renderTimeline)
    }

    private fun displayWallpaper() {
        if (chrome.isWhatsApp) chrome.whatsappWallpaper(binding.recyclerView, binding.unifiedWallpaper)
        else {
            binding.unifiedWallpaper.isVisible = false
            chrome.wallpaper(binding.recyclerView)
        }
    }

    private fun applyChrome() {
        binding.root.setBackgroundColor(chrome.surface)
        displayWallpaper()
        chrome.empty(binding.tvEmptyMessage)
        binding.filterStrip.setBackgroundColor(chrome.header)
        val label = binding.unavailableText
        if (chrome.isWhatsApp) {
            val style = ChatBubbleStyle(requireContext(), skin)
            style.separator(label, system = true)
            label.background = null
            binding.unavailableSources.setBackgroundResource(R.drawable.chat_system_chip)
            chrome.scrollToLatestButton(binding.unifiedLatest)
        } else {
            label.setTextColor(chrome.subtitle)
            binding.unavailableSources.background = GradientDrawable().apply {
                cornerRadius = resources.getDimension(R.dimen.stitch_radius_sm)
                setColor(chrome.panel)
            }
            binding.unifiedLatest.customSize = 0
            binding.unifiedLatest.rotation = 180f
            binding.unifiedLatest.setImageResource(R.drawable.ic_scroll_top)
            binding.unifiedLatest.backgroundTintList = ColorStateList.valueOf(chrome.panel)
            binding.unifiedLatest.imageTintList = ColorStateList.valueOf(chrome.accent)
        }
        binding.relinkSource.setTextColor(chrome.accent)
    }

    private fun styleChip(chip: Chip) {
        val dark = ColorUtils.calculateLuminance(chrome.header) < .5
        val selected = when (skin) {
            ChatPlatform.WHATSAPP -> requireContext().getColor(R.color.stitch_wa_sent)
            ChatPlatform.MESSENGER -> ColorUtils.blendARGB(chrome.header, chrome.accent, if (dark) .45f else .18f)
            ChatPlatform.INSTAGRAM -> if (dark) Color.WHITE else Color.BLACK
        }
        val selectedText = if (skin == ChatPlatform.INSTAGRAM) {
            if (dark) Color.BLACK else Color.WHITE
        } else chrome.title
        val neutral = ColorUtils.blendARGB(chrome.header, chrome.title, if (dark) .10f else .06f)
        val state = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        chip.chipBackgroundColor = ColorStateList(state, intArrayOf(selected, neutral))
        chip.setTextColor(ColorStateList(state, intArrayOf(selectedText, chrome.title)))
        chip.chipStrokeColor = ColorStateList.valueOf(ColorUtils.blendARGB(chrome.header, chrome.title, .16f))
        chip.isCheckedIconVisible = false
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
        (listOf(binding.chipAll, binding.chipWhatsApp, binding.chipMessenger) + sourceChips.values)
            .forEach(::styleChip)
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
        intro?.display(if (chrome.isMessenger && timeline.query.isBlank() && timeline.items.isNotEmpty())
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
        val input = composer.searchInput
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
        val label = viewModel.currentProfile.value?.sources.orEmpty().firstOrNull { it.id == message.sourceId }
            ?.label ?: message.platform.sourceName
        MaterialAlertDialogBuilder(requireContext()).setTitle(getString(R.string.unified_starred_source, label))
            .setItems(arrayOf(if (starred) "Unstar" else "Star")) { _, _ ->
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
