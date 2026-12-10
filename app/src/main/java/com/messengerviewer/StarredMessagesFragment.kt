package com.messengerviewer

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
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

        val theme = ThemeHelper.getTheme(requireContext())
        binding.rootLayout.setBackgroundColor(ThemeHelper.bg(theme))
        binding.searchBar.setBackgroundColor(ThemeHelper.surface(theme))
        binding.searchInput.setHintTextColor(ThemeHelper.textHint(theme))
        binding.searchInput.setTextColor(ThemeHelper.textPrimary(theme))
        binding.searchInput.background = null
        binding.recyclerView.setBackgroundColor(ThemeHelper.bg(theme))

        val adapter = StarredAdapter { msg ->
            viewModel.performJump(msg.effectiveTimestamp)
        }
        binding.recyclerView.adapter = adapter
        binding.recyclerView.layoutManager = LinearLayoutManager(requireContext())

        viewModel.starredMessages.observe(viewLifecycleOwner) { starred ->
            adapter.submitList(starred)
            binding.tvEmpty.text = "No starred messages"
            binding.tvEmpty.visibility = if (starred.isEmpty()) View.VISIBLE else View.GONE
        }
        
        // Initial load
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
            val theme = ThemeHelper.getTheme(itemView.context)
            
            tvContent.text = msg.textContent ?: (if (msg.hasMedia()) "[Media]" else "[System Message]")
            tvSender.text = "from ${msg.effectiveSenderName}"
            tvDate.text = ThemeHelper.formatDate(msg.effectiveTimestamp)
            
            tvContent.setTextColor(ThemeHelper.textPrimary(theme))
            tvSender.setTextColor(ThemeHelper.textSecondary(theme))
            tvDate.setTextColor(ThemeHelper.textHint(theme))
            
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
