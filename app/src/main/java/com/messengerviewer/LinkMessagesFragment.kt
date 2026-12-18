package com.messengerviewer

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.core.widget.doAfterTextChanged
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

        binding.tvEmpty.setText(R.string.archive_no_links)
        binding.rootLayout.setBackgroundColor(requireContext().getColor(R.color.chat_msg_surface))
        binding.searchBar.setBackgroundColor(requireContext().getColor(R.color.chat_msg_surface))
        binding.searchInput.setHintTextColor(requireContext().getColor(R.color.chat_msg_on_surface_muted))
        binding.searchInput.setTextColor(requireContext().getColor(R.color.chat_msg_on_surface))
        binding.searchInput.setHint(R.string.search_link_items)
        binding.recyclerView.setBackgroundColor(requireContext().getColor(R.color.chat_msg_surface))

        val adapter = LinkAdapter { msg ->
            viewModel.performJump(msg.effectiveTimestamp)
        }
        binding.recyclerView.adapter = adapter
        binding.recyclerView.layoutManager = LinearLayoutManager(requireContext())

        fun render(items: List<Pair<Message, String>>) {
            val query = binding.searchInput.text.toString().trim()
            val filtered = if (query.isEmpty()) items else items.filter { (message, label) ->
                message.textContent?.contains(query, ignoreCase = true) == true ||
                    message.effectiveSenderName.contains(query, ignoreCase = true) ||
                    label.contains(query, ignoreCase = true)
            }
            adapter.submitList(filtered)
            binding.tvEmpty.setText(
                if (items.isEmpty()) R.string.empty_link_items else R.string.search_no_matches
            )
            binding.tvEmpty.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
        }

        binding.searchInput.doAfterTextChanged { render(viewModel.linkMessages.value.orEmpty()) }
        viewModel.linkMessages.observe(viewLifecycleOwner, ::render)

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
            
            // Extract URL from text (simple)
            val urlRegex = Regex("(https?://[\\w\\d\\.#\\?&%\\-=/]+)")
            val url = urlRegex.find(msg.textContent ?: "")?.value ?: "Link"
            
            binding.tvUrl.text = url
            binding.tvSender.text = "from ${msg.effectiveSenderName}"
            binding.tvDate.text = ThemeHelper.formatDate(msg.effectiveTimestamp)
            
            binding.tvUrl.setTextColor(itemView.context.getColor(R.color.inbox_messenger_action))
            binding.tvSender.setTextColor(itemView.context.getColor(R.color.chat_msg_on_surface_muted))
            binding.tvDate.setTextColor(itemView.context.getColor(R.color.chat_msg_on_surface_muted))
            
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
