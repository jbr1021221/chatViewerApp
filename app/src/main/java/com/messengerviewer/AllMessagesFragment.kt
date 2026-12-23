package com.messengerviewer

import android.graphics.Color
import com.messengerviewer.instagram.instagramArchiveDate
import com.messengerviewer.instagram.instagramDisplayTitle
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import android.content.res.ColorStateList
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.recyclerview.widget.LinearLayoutManager
import com.messengerviewer.unified.ChatPlatform
import androidx.recyclerview.widget.RecyclerView
import com.messengerviewer.databinding.FragmentMessengerChatBinding

class AllMessagesFragment : Fragment() {

    private var _binding: FragmentMessengerChatBinding? = null
    private val binding get() = _binding!!
    private val viewModel: ConversationViewModel by activityViewModels()
    private lateinit var searchResults: ChatSearchResults
    private lateinit var platform: ChatPlatform
    private lateinit var adapter: ChatAdapter
    private var intro: ChatIntro? = null
    private val standaloneInstagram get() = (activity as? MainActivity)?.isInstagramArchive == true

    private var floatingDateHideRunnable: Runnable? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentMessengerChatBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val prefs = requireContext().getSharedPreferences("settings", 0)
        val hideSenderName = prefs.getBoolean("hide_sender_name", false)
        val theme = ThemeHelper.getTheme(requireContext())
        platform = (activity as? MainActivity)?.timelinePlatform
            ?: ChatStylePreference.read(requireContext()).forSource(ChatPlatform.MESSENGER)
        val chatStyle = ChatBubbleStyle(requireContext(), platform)

        binding.rootLayout.setBackgroundColor(chatStyle.backgroundColor)
        val chrome = ChatChrome(requireContext(), platform)
        binding.btnScrollTop.backgroundTintList = ColorStateList.valueOf(chrome.panel)
        binding.btnScrollTop.imageTintList = ColorStateList.valueOf(chrome.accent)
        chrome.empty(binding.tvEmpty)
        chatStyle.floatingDate(binding.tvFloatingDate)
        searchResults = ChatSearchResults(binding.searchResults.root, binding.recyclerView)
        chrome.composer(requireActivity(), binding.composer, binding.searchResults, searchResults, standaloneInstagram)
        if (prefs.getBoolean("has_custom_wallpaper", false)) {
            val file = java.io.File(requireContext().filesDir, "chat_wallpaper.jpg")
            if (file.exists()) {
                binding.ivWallpaper.visibility = View.VISIBLE
                binding.ivWallpaper.setImageURI(android.net.Uri.fromFile(file))
                binding.ivWallpaper.setColorFilter(android.graphics.Color.argb(51, 0, 0, 0))
                binding.recyclerView.setBackgroundColor(android.graphics.Color.TRANSPARENT)
            } else {
                binding.ivWallpaper.visibility = View.GONE
                chrome.wallpaper(binding.recyclerView)
            }
        } else {
            binding.ivWallpaper.visibility = View.GONE
            chrome.wallpaper(binding.recyclerView)
        }

        adapter = ChatAdapter(viewModel, hideSenderName, theme, platform)
        intro = if (chrome.isMessenger || standaloneInstagram) {
            ChatIntro(chrome, standaloneInstagram, (activity as? MainActivity)?.instagramUsername)
        } else null
        val layoutManager = LinearLayoutManager(requireContext()).apply { stackFromEnd = !chrome.isMessenger }
        ChatBubbleStyle.installScrollGradient(binding.recyclerView)
        binding.recyclerView.adapter = intro?.prependTo(adapter) ?: adapter
        binding.recyclerView.layoutManager = layoutManager
        binding.recyclerView.itemAnimator = null

        binding.btnScrollTop.setOnClickListener {
            if (adapter.itemCount > 0) binding.recyclerView.scrollToPosition(
                intro?.displayPosition(adapter.itemCount - 1) ?: (adapter.itemCount - 1)
            )
            binding.btnScrollTop.visibility = View.GONE
        }

        binding.recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                val displayPosition = layoutManager.findLastVisibleItemPosition()
                val lastVisible = intro?.timelinePosition(displayPosition) ?: displayPosition
                binding.btnScrollTop.visibility = if (lastVisible >= 0 && lastVisible < adapter.itemCount - 3) View.VISIBLE else View.GONE
                updateFloatingDate(layoutManager)
            }
        })

        viewModel.allMessages.observe(viewLifecycleOwner) { messages ->
            updateMessages(messages, binding.composer.searchInput.text.toString().trim())
        }

        binding.composer.searchInput.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                updateMessages(viewModel.allMessages.value ?: emptyList(), s.toString().trim())
            }
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })

        viewModel.jumpToTarget.observe(viewLifecycleOwner) { targetTs ->
            if (targetTs != null) {
                jumpToTimestamp(targetTs)
            }
        }

        viewModel.exactJumpTarget.observe(viewLifecycleOwner) { message ->
            if (message != null) {
                val query = binding.composer.searchInput.text
                if (query.isNotEmpty()) query.clear() else completeExactJump()
            }
        }

        viewModel.currentPlayingUri.observe(viewLifecycleOwner) {
            adapter.refreshVisibleVoiceRows(binding.recyclerView)
        }

        viewModel.archiveOwner.observe(viewLifecycleOwner) {
            updateMessages(viewModel.allMessages.value.orEmpty(), binding.composer.searchInput.text.toString().trim(), scrollToLatest = false)
        }

        viewModel.starredTimestamps.observe(viewLifecycleOwner) {
            updateMessages(viewModel.allMessages.value.orEmpty(), binding.composer.searchInput.text.toString().trim(), scrollToLatest = false)
        }
    }

    private fun completeExactJump(): Boolean {
        val message = viewModel.exactJumpTarget.value ?: return false
        val pos = exactTimelinePosition(adapter.currentList, message)
        if (pos < 0) return false
        val current = _binding ?: return false
        val displayPosition = intro?.displayPosition(pos) ?: pos
        val layout = current.recyclerView.layoutManager as LinearLayoutManager
        layout.scrollToPositionWithOffset(displayPosition, 0)
        highlightItem(displayPosition)
        viewModel.finishInstagramJump()
        return true
    }

    private fun jumpToTimestamp(ts: Long) {
        val current = _binding ?: return
        if (current.composer.searchInput.text.isNotEmpty()) current.composer.searchInput.text.clear()
        val pos = adapter.currentList.indexOfFirst {
            it is ChatItem.MessageItem && it.message.effectiveTimestamp >= ts
        }
        if (pos < 0) return

        val layoutManager = binding.recyclerView.layoutManager as LinearLayoutManager
        val displayPosition = intro?.displayPosition(pos) ?: pos
        layoutManager.scrollToPositionWithOffset(displayPosition, 200)
        highlightItem(displayPosition)
    }

    private fun highlightItem(pos: Int) {
        binding.recyclerView.postDelayed({
            val vh = _binding?.recyclerView?.findViewHolderForAdapterPosition(pos)
            val view = vh?.itemView ?: return@postDelayed
            
            val theme = ThemeHelper.getTheme(requireContext())
            // Subtle theme-colored flash matching the chosen theme's primary color
            val primary = ThemeHelper.primary(theme)
            val highlightColor = Color.argb(51, Color.red(primary), Color.green(primary), Color.blue(primary))
            
            val anim = android.animation.ValueAnimator.ofObject(
                android.animation.ArgbEvaluator(),
                highlightColor,
                Color.TRANSPARENT
            )
            anim.duration = 2000
            anim.addUpdateListener { animator ->
                view.setBackgroundColor(animator.animatedValue as Int)
            }
            anim.start()
        }, 400) // Delay slightly for scroll completion
    }

    fun focusSearch() {
        val search = _binding?.composer?.searchInput ?: return
        search.requestFocus()
        androidx.core.view.WindowCompat.getInsetsController(requireActivity().window, search)
            .show(androidx.core.view.WindowInsetsCompat.Type.ime())
    }

    private fun updateFloatingDate(layoutManager: LinearLayoutManager) {
        val displayPosition = layoutManager.findFirstVisibleItemPosition()
        val firstVisible = intro?.timelinePosition(displayPosition) ?: displayPosition
        if (firstVisible < 0) {
            binding.tvFloatingDate.visibility = View.GONE
            return
        }
        val dateText = (firstVisible downTo 0).firstNotNullOfOrNull { index ->
            (adapter.currentList.getOrNull(index) as? ChatItem.DateHeader)?.dayText
        } ?: return
        binding.tvFloatingDate.text = dateText
        binding.tvFloatingDate.visibility = View.VISIBLE
        floatingDateHideRunnable?.let { binding.tvFloatingDate.removeCallbacks(it) }
        floatingDateHideRunnable = Runnable { binding.tvFloatingDate.visibility = View.GONE }
        binding.tvFloatingDate.postDelayed(floatingDateHideRunnable!!, 1500)
    }

    private fun updateMessages(messages: List<Message>, query: String, scrollToLatest: Boolean = true) {
        val conversation = viewModel.conversation.value
        val owner = viewModel.archiveOwner.value.orEmpty().ifBlank {
            if (viewModel.isInstagramArchive) "" else conversation?.participants?.firstOrNull()?.name.orEmpty()
        }
        val filtered = if (query.isEmpty()) messages
        else messages.filter {
            it.textContent?.contains(query, ignoreCase = true) == true ||
                    it.shareText?.contains(query, ignoreCase = true) == true ||
                    it.shareOwner?.contains(query, ignoreCase = true) == true ||
                    it.shareLink?.contains(query, ignoreCase = true) == true ||
                    it.effectiveSenderName.contains(query, ignoreCase = true)
        }
        
        adapter.searchQuery = query
        val dateLabel: ((ZonedDateTime) -> String)? = if (standaloneInstagram) {
            val now = LocalDate.now(ZoneId.systemDefault())
            val today = getString(R.string.instagram_archive_today)
            val yesterday = getString(R.string.instagram_archive_yesterday)
            val label: (ZonedDateTime) -> String = {
                instagramArchiveDate(it, now, Locale.getDefault(), true, today, yesterday)
            }
            label
        } else null
        val newItems = buildMessengerTimeline(filtered, owner, platform, viewModel.baseFolderUri.value.orEmpty(),
            viewModel.starredTimestamps.value.orEmpty(), instagramDateLabel = dateLabel)
        intro?.let { header ->
            val hideName = requireContext().getSharedPreferences("settings", 0)
                .getBoolean("hide_participant_name", false)
            val title = conversation?.title?.ifBlank { conversation.threadName }
            val participant = if (standaloneInstagram && title != null) {
                instagramDisplayTitle(title, conversation.participants.map { it.name }, owner, title)
            } else title?.replace(Regex("_\\d+$"), "")?.replace("_", " ")
            header.display(participant.takeIf { !hideName && query.isEmpty() && newItems.isNotEmpty() })
        }
        adapter.submitList(newItems) {
            if (!completeExactJump() && scrollToLatest && query.isEmpty() && newItems.isNotEmpty()) {
                binding.recyclerView.scrollToPosition(
                    intro?.displayPosition(newItems.lastIndex) ?: newItems.lastIndex
                )
            }
        }
        
        binding.tvEmpty.setText(if (query.isBlank()) R.string.chat_empty_archive else R.string.chat_no_results)
        binding.tvEmpty.visibility = if (newItems.isEmpty()) View.VISIBLE else View.GONE
        if (query.isEmpty()) searchResults.show(query, emptyList())
        else searchResults.show(query, newItems.indices.filter { newItems[it] is ChatItem.MessageItem })
    }

    override fun onDestroyView() {
        floatingDateHideRunnable?.let { _binding?.tvFloatingDate?.removeCallbacks(it) }
        floatingDateHideRunnable = null
        super.onDestroyView()
        _binding = null
    }
}
