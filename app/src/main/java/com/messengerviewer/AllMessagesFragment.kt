package com.messengerviewer

import android.graphics.Color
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
import com.messengerviewer.databinding.FragmentAllMessagesBinding

class AllMessagesFragment : Fragment() {

    private var _binding: FragmentAllMessagesBinding? = null
    private val binding get() = _binding!!
    private val viewModel: ConversationViewModel by activityViewModels()
    private lateinit var searchResults: ChatSearchResults
    private lateinit var adapter: ChatAdapter

    private var floatingDateHideRunnable: Runnable? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentAllMessagesBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val prefs = requireContext().getSharedPreferences("settings", 0)
        val hideSenderName = prefs.getBoolean("hide_sender_name", false)
        val theme = ThemeHelper.getTheme(requireContext())
        val platform = ChatStylePreference.read(requireContext()).forSource(ChatPlatform.MESSENGER)
        val chatStyle = ChatBubbleStyle(requireContext(), platform)

        // Apply theme to fragment backgrounds and search bar
        binding.rootLayout.setBackgroundColor(ThemeHelper.bg(theme))
        binding.searchBar.setBackgroundColor(ThemeHelper.surface(theme))
        binding.searchInput.setHintTextColor(ThemeHelper.textHint(theme))
        binding.searchInput.setTextColor(ThemeHelper.textPrimary(theme))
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
        val layoutManager = LinearLayoutManager(requireContext())
        ChatBubbleStyle.installScrollGradient(binding.recyclerView)
        binding.recyclerView.adapter = adapter
        binding.recyclerView.layoutManager = layoutManager
        binding.recyclerView.itemAnimator = null

        binding.btnScrollTop.setOnClickListener {
            binding.recyclerView.scrollToPosition(0)
            binding.btnScrollTop.visibility = View.GONE
        }

        binding.recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                val firstVisible = layoutManager.findFirstVisibleItemPosition()
                binding.btnScrollTop.visibility = if (firstVisible > 10) View.VISIBLE else View.GONE
                updateFloatingDate(layoutManager)
            }
        })

        viewModel.allMessages.observe(viewLifecycleOwner) { messages ->
            updateMessages(messages, binding.searchInput.text.toString())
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
            adapter.notifyDataSetChanged()
        }

        viewModel.starredTimestamps.observe(viewLifecycleOwner) {
            updateMessages(viewModel.allMessages.value ?: emptyList(), binding.searchInput.text.toString())
        }
    }

    private fun jumpToTimestamp(ts: Long) {
        val list = adapter.currentList
        if (list.isEmpty()) {
            // Data might not be processed yet, retry once after a short delay
            binding.root.postDelayed({ jumpToTimestamp(ts) }, 600)
            return
        }

        // Find best match in the currently loaded list (nano-sec fast)
        val pos = list.indexOfFirst {
            it is ChatItem.MessageItem && it.message.effectiveTimestamp >= ts
        }
        if (pos < 0) return

        val layoutManager = binding.recyclerView.layoutManager as LinearLayoutManager
        layoutManager.scrollToPositionWithOffset(pos, 200)
        highlightItem(pos)
    }

    private fun highlightItem(pos: Int) {
        binding.recyclerView.postDelayed({
            val vh = binding.recyclerView.findViewHolderForAdapterPosition(pos)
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
        val dateText = (firstVisible downTo 0)
            .map { adapter.currentList.getOrNull(it) }
            .filterIsInstance<ChatItem.DateHeader>()
            .firstOrNull()?.dateText ?: return
        binding.tvFloatingDate.text = dateText
        binding.tvFloatingDate.visibility = View.VISIBLE
        floatingDateHideRunnable?.let { binding.tvFloatingDate.removeCallbacks(it) }
        floatingDateHideRunnable = Runnable { binding.tvFloatingDate.visibility = View.GONE }
        binding.tvFloatingDate.postDelayed(floatingDateHideRunnable!!, 1500)
    }

    private fun updateMessages(messages: List<Message>, query: String) {
        val conversation = viewModel.conversation.value
        val myName = conversation?.participants?.lastOrNull()?.name ?: ""
        val filtered = if (query.isEmpty()) messages
        else messages.filter {
            it.textContent?.contains(query, ignoreCase = true) == true ||
                    it.effectiveSenderName.contains(query, ignoreCase = true)
        }
        
        adapter.searchQuery = query
        val newItems = buildChatItems(filtered, myName)
        adapter.submitList(newItems) {
            if (query.isEmpty() && newItems.isNotEmpty()) {
                binding.recyclerView.scrollToPosition(newItems.size - 1)
            }
        }
        
        binding.tvEmpty.visibility = if (newItems.isEmpty()) View.VISIBLE else View.GONE
        if (query.isEmpty()) searchResults.show(query, emptyList())
        else searchResults.show(query, newItems.indices.filter { newItems[it] is ChatItem.MessageItem })
    }

    private fun buildChatItems(messages: List<Message>, myName: String): List<ChatItem> {
        val items = mutableListOf<ChatItem>()
        var lastDate = ""
        messages.forEach { msg ->
            val dateStr = viewModel.formatDate(msg.effectiveTimestamp)
            if (dateStr != lastDate) {
                items.add(ChatItem.DateHeader(dateStr))
                lastDate = dateStr
            }
            // MY messages → LEFT (isSent = false), OTHER person → RIGHT (isSent = true)
            val isSent = msg.effectiveSenderName != myName
            val initial = msg.effectiveSenderName.firstOrNull()?.toString() ?: "?"
            val isStarred = viewModel.starredTimestamps.value?.contains(msg.effectiveTimestamp) == true
            items.add(ChatItem.MessageItem(msg, isSent, initial, viewModel.baseFolderUri.value ?: "", isStarred))
        }
        return items
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}