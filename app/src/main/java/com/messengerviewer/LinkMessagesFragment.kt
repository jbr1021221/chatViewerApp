package com.messengerviewer

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.messengerviewer.databinding.FragmentAllMessagesBinding
import com.messengerviewer.databinding.ItemLinkBinding

class LinkMessagesFragment : Fragment() {

    private var _binding: FragmentAllMessagesBinding? = null
    private val binding get() = _binding!!
    private val viewModel: ConversationViewModel by activityViewModels()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        // Reuse fragment_all_messages as it's just a search bar + recyclerview
        _binding = FragmentAllMessagesBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val theme = ThemeHelper.getTheme(requireContext())
        binding.rootLayout.setBackgroundColor(ThemeHelper.bg(theme))
        binding.searchBar.setBackgroundColor(ThemeHelper.surface(theme))
        binding.searchInput.setHintTextColor(ThemeHelper.textHint(theme))
        binding.searchInput.setTextColor(ThemeHelper.textPrimary(theme))
        binding.searchInput.background = null
        binding.recyclerView.setBackgroundColor(ThemeHelper.bg(theme))

        val adapter = LinkAdapter { msg ->
            viewModel.performJump(msg.effectiveTimestamp)
        }
        binding.recyclerView.adapter = adapter
        binding.recyclerView.layoutManager = LinearLayoutManager(requireContext())

        viewModel.linkMessages.observe(viewLifecycleOwner) { links ->
            adapter.submitList(links)
            binding.tvEmpty.text = "No links found"
            binding.tvEmpty.visibility = if (links.isEmpty()) View.VISIBLE else View.GONE
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}

class LinkAdapter(private val onClick: (Message) -> Unit) :
    ListAdapter<Pair<Message, String>, LinkAdapter.LinkVH>(DiffCB()) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): LinkVH {
        val binding = ItemLinkBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return LinkVH(binding)
    }

    override fun onBindViewHolder(holder: LinkVH, position: Int) = holder.bind(getItem(position))

    inner class LinkVH(val binding: ItemLinkBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(pair: Pair<Message, String>) {
            val msg = pair.first
            val theme = ThemeHelper.getTheme(itemView.context)
            
            // Extract URL from text (simple)
            val urlRegex = Regex("(https?://[\\w\\d\\.#\\?&%\\-=/]+)")
            val url = urlRegex.find(msg.textContent ?: "")?.value ?: "Link"
            
            binding.tvUrl.text = url
            binding.tvSender.text = "from ${msg.effectiveSenderName}"
            binding.tvDate.text = ThemeHelper.formatDate(msg.effectiveTimestamp)
            
            binding.tvUrl.setTextColor(if (theme == ThemeHelper.THEME_UILILY) ThemeHelper.primary(theme) else ThemeHelper.primaryLight(theme))
            binding.tvSender.setTextColor(ThemeHelper.textSecondary(theme))
            binding.tvDate.setTextColor(ThemeHelper.textHint(theme))
            
            binding.imgIcon.setImageResource(R.drawable.ic_link)
            
            itemView.setOnClickListener { onClick(msg) }
        }
    }

    private class DiffCB : DiffUtil.ItemCallback<Pair<Message, String>>() {
        override fun areItemsTheSame(old: Pair<Message, String>, new: Pair<Message, String>) =
            old.first.effectiveTimestamp == new.first.effectiveTimestamp
        override fun areContentsTheSame(old: Pair<Message, String>, new: Pair<Message, String>) =
            old.first == new.first
    }
}
