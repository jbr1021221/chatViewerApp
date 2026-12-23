package com.messengerviewer.instagram

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.text.StaticLayout
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.doOnLayout
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.chip.Chip
import com.messengerviewer.ChatChrome
import com.messengerviewer.ConversationViewModel
import com.messengerviewer.MainActivity
import com.messengerviewer.Message
import com.messengerviewer.R
import com.messengerviewer.databinding.FragmentInstagramReelsBinding
import com.messengerviewer.databinding.ItemInstagramReelBinding
import com.messengerviewer.unified.ChatPlatform

internal class InstagramReelsFragment : Fragment(R.layout.fragment_instagram_reels) {
    private val viewModel: ConversationViewModel by activityViewModels()
    private var filterIndex = 0
    private var newestFirst = true
    private var position = 0
    private var consumePending: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        savedInstanceState?.let {
            filterIndex = it.getInt("filter")
            newestFirst = it.getBoolean("newest", true)
            position = it.getInt("position")
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("filter", filterIndex)
        outState.putBoolean("newest", newestFirst)
        outState.putInt("position", position)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentInstagramReelsBinding.bind(view)
        val chrome = ChatChrome(requireContext(), ChatPlatform.INSTAGRAM)
        val adapter = Pages()
        binding.root.setBackgroundColor(chrome.header)
        binding.reelsEmpty.setTextColor(chrome.subtitle)
        binding.reelsSort.setTextColor(chrome.title)
        binding.reelsPosition.setTextColor(chrome.title)

        fun updatePosition() {
            binding.reelsPosition.text = getString(R.string.instagram_reel_position, position + 1, adapter.itemCount)
            binding.reelsPosition.contentDescription = getString(R.string.instagram_reel_page_number, adapter.itemCount)
                .let { "${binding.reelsPosition.text}. $it" }
        }

        fun display(keepCurrent: Boolean) {
            val current = adapter.messages.getOrNull(binding.reelsPager.currentItem).takeIf { keepCurrent }
            val kind = InstagramSharedMedia.filters.getOrNull(filterIndex - 1)
            adapter.messages = viewModel.instagramSharedMedia.pages(kind, newestFirst)
            val retained = adapter.messages.indexOfFirst { it === current }
            val target = (if (keepCurrent) retained.coerceAtLeast(0) else position)
                .coerceIn(0, (adapter.itemCount - 1).coerceAtLeast(0))
            adapter.notifyDataSetChanged()
            binding.reelsPager.setCurrentItem(target, false)
            position = target
            binding.reelsEmpty.isVisible = adapter.itemCount == 0
            binding.reelsPosition.isVisible = adapter.itemCount > 0
            binding.reelsSort.setText(if (newestFirst) R.string.instagram_reel_newest else R.string.instagram_reel_oldest)
            updatePosition()
        }


        consumePending = {
            viewModel.consumeInstagramReelRequest()?.let { requested ->
                filterIndex = 0
                newestFirst = true
                adapter.messages = viewModel.instagramSharedMedia.pages(null, newestFirst)
                val target = adapter.messages.indexOfFirst { it === requested || it == requested }
                adapter.notifyDataSetChanged()
                if (target >= 0) {
                    binding.reelsPager.setCurrentItem(target, false)
                    position = target
                    binding.reelsFilters.check(binding.reelsFilters.getChildAt(0).id)
                    binding.reelsEmpty.isVisible = false
                    binding.reelsPosition.isVisible = true
                    binding.reelsSort.setText(R.string.instagram_reel_newest)
                    updatePosition()
                }
            }
        }

        binding.reelsPager.orientation = ViewPager2.ORIENTATION_VERTICAL
        binding.reelsPager.adapter = adapter
        binding.reelsPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(index: Int) {
                position = index
                updatePosition()
            }
        })
        binding.reelsSort.setOnClickListener {
            newestFirst = !newestFirst
            display(keepCurrent = true)
        }
        binding.reelsPosition.setOnClickListener {
            pickPosition(adapter.itemCount) { binding.reelsPager.setCurrentItem(it, false) }
        }

        val filters = listOf(null) + InstagramSharedMedia.filters
        val labels = listOf(R.string.instagram_reel_all, R.string.instagram_reels,
            R.string.instagram_reel_posts, R.string.instagram_reel_stories)
        val selectedStates = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        binding.reelsFilters.isSingleLine = true
        binding.reelsFilters.isSingleSelection = true
        binding.reelsFilters.isSelectionRequired = true
        val chips = labels.mapIndexed { index, label ->
            Chip(requireContext()).apply {
                id = View.generateViewId()
                isCheckable = true
                isCheckedIconVisible = false
                chipBackgroundColor = ColorStateList(selectedStates, intArrayOf(chrome.title, chrome.panel))
                setTextColor(ColorStateList(selectedStates, intArrayOf(chrome.header, chrome.title)))
                setOnClickListener {
                    if (filterIndex != index) {
                        filterIndex = index
                        display(keepCurrent = true)
                    }
                }
                binding.reelsFilters.addView(this)
                isChecked = index == filterIndex
                text = getString(R.string.instagram_reel_count, getString(label),
                    viewModel.instagramSharedMedia.count(filters[index]))
            }
        }
        viewModel.allMessages.observe(viewLifecycleOwner) {
            chips.forEachIndexed { index, chip ->
                chip.text = getString(R.string.instagram_reel_count, getString(labels[index]),
                    viewModel.instagramSharedMedia.count(filters[index]))
            }
            display(keepCurrent = false)
        }
        viewModel.starredTimestamps.observe(viewLifecycleOwner) {
            if (adapter.itemCount > 0) adapter.notifyItemRangeChanged(0, adapter.itemCount, STAR_CHANGED)
        }
        consumePending?.invoke()
    }

    override fun onResume() {
        super.onResume()
        consumePending?.invoke()
    }

    override fun onDestroyView() {
        consumePending = null
        super.onDestroyView()
    }

    private fun pickPosition(count: Int, onPicked: (Int) -> Unit) {
        val input = EditText(requireContext()).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setSingleLine()
        }
        val dialog = AlertDialog.Builder(requireContext())
            .setTitle(getString(R.string.instagram_reel_page_number, count))
            .setView(input)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok, null)
            .show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val page = input.text.toString().toIntOrNull()
            if (page != null && page in 1..count) {
                onPicked(page - 1)
                dialog.dismiss()
            } else {
                input.error = getString(R.string.instagram_reel_page_invalid, count)
            }
        }
    }

    private fun openLink(url: String) {
        val link = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
        if (!launchLink(Intent(link).setPackage("com.instagram.android")) && !launchLink(link)) {
            Toast.makeText(requireContext(), R.string.instagram_reel_open_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun launchLink(intent: Intent): Boolean = try {
        startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    private inner class Pages : RecyclerView.Adapter<Page>() {
        var messages: List<Message> = emptyList()

        override fun getItemCount() = messages.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Page =
            Page(ItemInstagramReelBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun onBindViewHolder(holder: Page, position: Int) = holder.bind(messages[position])

        override fun onBindViewHolder(holder: Page, position: Int, payloads: MutableList<Any>) {
            if (STAR_CHANGED in payloads) holder.bindStar(messages[position])
            else super.onBindViewHolder(holder, position, payloads)
        }
    }

    private inner class Page(private val binding: ItemInstagramReelBinding) : RecyclerView.ViewHolder(binding.root) {
        init {
            binding.root.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.rgb(46, 38, 63), Color.rgb(19, 19, 23)))
        }

        fun bind(message: Message) = with(binding) {
            val url = requireNotNull(message.shareLink)
            val (title, creator) = when (message.shareKind) {
                InstagramShareKind.POST -> R.string.instagram_post_title to R.string.instagram_post_creator
                InstagramShareKind.STORY -> R.string.instagram_story_title to R.string.instagram_story_creator
                else -> R.string.instagram_reel_title to R.string.instagram_reel_creator
            }
            val owner = message.shareOwner.orEmpty().trim().trimStart('@')
            reelTitle.text = if (owner.isBlank()) getString(title) else getString(creator, owner)
            val caption = message.shareText?.takeIf(String::isNotBlank)
                ?: message.textContent.orEmpty().replace(url, "").trim()
            reelCaption.text = caption
            reelCaption.isVisible = caption.isNotBlank()
            reelCaption.maxLines = COLLAPSED_CAPTION_LINES
            reelMore.isVisible = false
            reelMore.setText(R.string.instagram_reel_more)
            if (reelCaption.isVisible) {
                root.doOnLayout {
                    root.post {
                        if (reelCaption.text != caption) return@post
                        val width = reelCaption.width - reelCaption.totalPaddingLeft - reelCaption.totalPaddingRight
                        if (width <= 0) return@post
                        // TextView can clip paragraphs at maxLines without reporting an ellipsis.
                        val preview = StaticLayout.Builder.obtain(caption, 0, caption.length, reelCaption.paint, width)
                            .setBreakStrategy(reelCaption.breakStrategy)
                            .setHyphenationFrequency(reelCaption.hyphenationFrequency)
                            .setMaxLines(COLLAPSED_CAPTION_LINES + 1)
                            .build()
                        reelMore.isVisible = preview.lineCount > COLLAPSED_CAPTION_LINES
                    }
                }
            }
            reelMore.setOnClickListener {
                val expanded = reelCaption.maxLines == COLLAPSED_CAPTION_LINES
                reelCaption.maxLines = if (expanded) Int.MAX_VALUE else COLLAPSED_CAPTION_LINES
                reelMore.setText(if (expanded) R.string.instagram_reel_less else R.string.instagram_reel_more)
            }
            root.scrollTo(0, 0)
            val sender = message.effectiveSenderName
            reelSender.isVisible = sender.isNotBlank()
            reelSender.text = getString(R.string.instagram_reel_sender, sender)
            reelDate.isVisible = message.effectiveTimestamp > 0
            reelDate.text = DateUtils.formatDateTime(root.context, message.effectiveTimestamp,
                DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_SHOW_TIME)
            val playable = ReelPlayerActivity.canPlay(url)
            reelOpen.setText(if (playable) R.string.instagram_reel_play_here else R.string.instagram_reel_open)
            reelOpen.setOnClickListener {
                if (playable) ReelPlayerActivity.open(root.context, message, (bindingAdapter as Pages).messages)
                else openLink(url)
            }
            reelPlay.setOnClickListener { reelOpen.performClick() }
            reelPlay.contentDescription = reelOpen.text
            reelShowInChat.setOnClickListener { (activity as? MainActivity)?.showInstagramMessage(message) }
            reelCopy.setOnClickListener {
                root.context.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText(getString(R.string.instagram_reel_copy), url))
                if (Build.VERSION.SDK_INT < 33) {
                    Toast.makeText(root.context, R.string.instagram_reel_copied, Toast.LENGTH_SHORT).show()
                }
            }
            reelStar.setOnClickListener { viewModel.toggleStar(root.context, message.effectiveTimestamp) }
            bindStar(message)
        }

        fun bindStar(message: Message) {
            val starred = message.effectiveTimestamp in viewModel.starredTimestamps.value.orEmpty()
            binding.reelStar.setText(if (starred) R.string.instagram_reel_unstar else R.string.instagram_reel_star)
        }
    }

    private companion object {
        const val COLLAPSED_CAPTION_LINES = 6
        const val STAR_CHANGED = "star"
    }
}
