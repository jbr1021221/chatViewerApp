package com.messengerviewer

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.messengerviewer.databinding.FragmentAllMessagesBinding

class StarredMessagesFragment : Fragment() {

    private var _binding: FragmentAllMessagesBinding? = null
    private val binding get() = _binding!!
    private val viewModel: ConversationViewModel by activityViewModels()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentAllMessagesBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.tvEmpty.setText(R.string.archive_no_stars)
        binding.rootLayout.setBackgroundColor(requireContext().getColor(R.color.chat_msg_surface))
        binding.searchBar.setBackgroundColor(requireContext().getColor(R.color.chat_msg_surface))
        binding.searchInput.setHintTextColor(requireContext().getColor(R.color.chat_msg_on_surface_muted))
        binding.searchInput.setTextColor(requireContext().getColor(R.color.chat_msg_on_surface))
        binding.searchInput.setHint(R.string.search_starred_items)
        binding.recyclerView.setBackgroundColor(requireContext().getColor(R.color.chat_msg_surface))

        val adapter = StarredAdapter { msg ->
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
                if (items.isEmpty()) R.string.empty_starred_items else R.string.search_no_matches
            )
            binding.tvEmpty.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
        }

        binding.searchInput.doAfterTextChanged { render(viewModel.starredMessages.value.orEmpty()) }
        viewModel.starredMessages.observe(viewLifecycleOwner, ::render)
        viewModel.loadStarred(requireContext())

    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}

class StarredAdapter(private val onClick: (Message) -> Unit) :
    ListAdapter<Pair<Message, String>, StarredAdapter.StarredVH>(DiffCB()) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): StarredVH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_starred, parent, false)
        return StarredVH(v)
    }

    override fun onBindViewHolder(holder: StarredVH, position: Int) = holder.bind(getItem(position))

    inner class StarredVH(view: View) : RecyclerView.ViewHolder(view) {
        val tvContent: TextView = view.findViewById(R.id.tvContent)
        val tvSender: TextView = view.findViewById(R.id.tvSender)
        val tvDate: TextView = view.findViewById(R.id.tvDate)
        val imgIcon: ImageView = view.findViewById(R.id.imgIcon)

        fun bind(pair: Pair<Message, String>) {
            val msg = pair.first
            
            tvContent.text = msg.textContent ?: (if (msg.hasMedia()) "[Media]" else "[System Message]")
            tvSender.text = "from ${msg.effectiveSenderName}"
            tvDate.text = ThemeHelper.formatDate(msg.effectiveTimestamp)
            
            tvContent.setTextColor(itemView.context.getColor(R.color.chat_msg_on_surface))
            tvSender.setTextColor(itemView.context.getColor(R.color.chat_msg_on_surface_muted))
            tvDate.setTextColor(itemView.context.getColor(R.color.chat_msg_on_surface_muted))
            
            imgIcon.setImageResource(R.drawable.ic_star)
            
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
