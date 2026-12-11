package com.messengerviewer

import android.graphics.Color
import android.content.res.ColorStateList
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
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
        platform = ChatStylePreference.read(requireContext()).forSource(ChatPlatform.MESSENGER)
        val chatStyle = ChatBubbleStyle(requireContext(), platform)

        binding.rootLayout.setBackgroundColor(chatStyle.backgroundColor)
        binding.searchBar.setBackgroundColor(chatStyle.backgroundColor)
        val accent = when (platform) {
            ChatPlatform.MESSENGER -> R.color.stitch_msg_blue
            ChatPlatform.WHATSAPP -> R.color.stitch_wa_green
            ChatPlatform.INSTAGRAM -> R.color.stitch_ig_purple
        }
        val inputFill = when (platform) {
            ChatPlatform.MESSENGER -> R.color.stitch_msg_received
            ChatPlatform.WHATSAPP -> R.color.stitch_wa_bar
            ChatPlatform.INSTAGRAM -> R.color.stitch_ig_received
        }
        fun color(id: Int) = ContextCompat.getColor(requireContext(), id)
        val inputText = when (platform) {
            ChatPlatform.MESSENGER -> R.color.stitch_msg_text
            ChatPlatform.WHATSAPP -> R.color.stitch_wa_text
            ChatPlatform.INSTAGRAM -> R.color.stitch_ig_text
        }
        binding.searchInput.setHintTextColor(ThemeHelper.textSecondary(theme))
        binding.searchInput.setTextColor(color(inputText))
        binding.searchInput.backgroundTintList = ColorStateList.valueOf(color(inputFill))
        binding.searchInput.compoundDrawableTintList = ColorStateList.valueOf(color(accent))
        binding.jumpToDate.backgroundTintList = ColorStateList.valueOf(color(accent))
        binding.jumpToDate.imageTintList = ColorStateList.valueOf(Color.WHITE)
        binding.btnScrollTop.backgroundTintList = ColorStateList.valueOf(color(inputFill))
        binding.btnScrollTop.imageTintList = ColorStateList.valueOf(color(accent))
        binding.jumpToDate.setOnClickListener { (requireActivity() as MainActivity).showDatePicker() }
        searchResults = ChatSearchResults(view.findViewById(R.id.searchResults), binding.recyclerView)
        if (prefs.getBoolean("has_custom_wallpaper", false)) {
            val file = java.io.File(requireContext().filesDir, "chat_wallpaper.jpg")
            if (file.exists()) {
                binding.ivWallpaper.visibility = View.VISIBLE
                binding.ivWallpaper.setImageURI(android.net.Uri.fromFile(file))
                binding.ivWallpaper.setColorFilter(android.graphics.Color.argb(51, 0, 0, 0))
                binding.recyclerView.setBackgroundColor(android.graphics.Color.TRANSPARENT)
            } else {
                binding.ivWallpaper.visibility = View.GONE
                binding.recyclerView.setBackgroundColor(chatStyle.backgroundColor)
            }
        } else {
            binding.ivWallpaper.visibility = View.GONE
            binding.recyclerView.setBackgroundColor(chatStyle.backgroundColor)
        }

        adapter = ChatAdapter(viewModel, hideSenderName, theme, platform)
        val layoutManager = LinearLayoutManager(requireContext()).apply { stackFromEnd = true }
        ChatBubbleStyle.installScrollGradient(binding.recyclerView)
        binding.recyclerView.adapter = adapter
        binding.recyclerView.layoutManager = layoutManager
        binding.recyclerView.itemAnimator = null

        binding.btnScrollTop.setOnClickListener {
            if (adapter.itemCount > 0) binding.recyclerView.scrollToPosition(adapter.itemCount - 1)
            binding.btnScrollTop.visibility = View.GONE
        }

        binding.recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                val lastVisible = layoutManager.findLastVisibleItemPosition()
                binding.btnScrollTop.visibility = if (lastVisible >= 0 && lastVisible < adapter.itemCount - 3) View.VISIBLE else View.GONE
                updateFloatingDate(layoutManager)
            }
        })

        viewModel.allMessages.observe(viewLifecycleOwner) { messages ->
            updateMessages(messages, binding.searchInput.text.toString().trim())
        }

        binding.searchInput.addTextChangedListener(object : TextWatcher {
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

        viewModel.currentPlayingUri.observe(viewLifecycleOwner) {
            adapter.refreshVisibleVoiceRows(binding.recyclerView)
        }

        viewModel.archiveOwner.observe(viewLifecycleOwner) {
            updateMessages(viewModel.allMessages.value.orEmpty(), binding.searchInput.text.toString().trim(), scrollToLatest = false)
        }

        viewModel.starredTimestamps.observe(viewLifecycleOwner) {
            updateMessages(viewModel.allMessages.value.orEmpty(), binding.searchInput.text.toString().trim(), scrollToLatest = false)
        }
    }

    private fun jumpToTimestamp(ts: Long) {
        val current = _binding ?: return
        if (current.searchInput.text.isNotEmpty()) current.searchInput.text.clear()
        val pos = adapter.currentList.indexOfFirst {
            it is ChatItem.MessageItem && it.message.effectiveTimestamp >= ts
        }
        if (pos < 0) return

        val layoutManager = binding.recyclerView.layoutManager as LinearLayoutManager
        layoutManager.scrollToPositionWithOffset(pos, 200)
        highlightItem(pos)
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
        val search = _binding?.searchInput ?: return
        search.requestFocus()
        androidx.core.view.WindowCompat.getInsetsController(requireActivity().window, search)
            .show(androidx.core.view.WindowInsetsCompat.Type.ime())
    }

    private fun updateFloatingDate(layoutManager: LinearLayoutManager) {
        val firstVisible = layoutManager.findFirstVisibleItemPosition()
        if (firstVisible < 0) return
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
            conversation?.participants?.firstOrNull()?.name.orEmpty()
        }
        val filtered = if (query.isEmpty()) messages
        else messages.filter {
            it.textContent?.contains(query, ignoreCase = true) == true ||
                    it.effectiveSenderName.contains(query, ignoreCase = true)
        }
        
        adapter.searchQuery = query
        val newItems = buildMessengerTimeline(filtered, owner, platform, viewModel.baseFolderUri.value.orEmpty(),
            viewModel.starredTimestamps.value.orEmpty())
        adapter.submitList(newItems) {
            if (scrollToLatest && query.isEmpty() && newItems.isNotEmpty()) {
                binding.recyclerView.scrollToPosition(newItems.size - 1)
            }
        }
        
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