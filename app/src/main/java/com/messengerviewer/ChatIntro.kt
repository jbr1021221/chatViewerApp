package com.messengerviewer

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import com.messengerviewer.instagram.archiveDp
import com.messengerviewer.instagram.archivePill
import com.messengerviewer.instagram.openInstagramArchiveLink
import android.view.ViewGroup
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.RecyclerView
import com.messengerviewer.databinding.ItemChatIntroBinding

/** A presentation row kept separate from the searchable archive items. */
internal class ChatIntro(
    private val chrome: ChatChrome,
    private val instagram: Boolean = false,
    private val username: String? = null
) :
    RecyclerView.Adapter<ChatIntro.Holder>() {

    private var name: String? = null

    fun prependTo(timeline: RecyclerView.Adapter<*>): RecyclerView.Adapter<*> =
        ConcatAdapter(this, timeline)

    fun display(participant: String?) {
        val newName = participant?.takeIf { it.isNotBlank() }
        val oldName = name
        if (oldName == newName) return
        name = newName
        when {
            newName == null -> notifyItemRemoved(0)
            oldName == null -> notifyItemInserted(0)
            else -> notifyItemChanged(0)
        }
    }

    fun timelinePosition(position: Int): Int = position - itemCount

    fun displayPosition(position: Int): Int = if (position < 0) position else position + itemCount

    override fun getItemCount(): Int = if (name == null) 0 else 1

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemChatIntroBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        binding.introAvatar.backgroundTintList = ColorStateList.valueOf(chrome.accent)
        binding.introName.setTextColor(chrome.title)
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val participant = name.orEmpty()
        holder.binding.introName.text = participant
        if (instagram) {
            val binding = holder.binding
            val context = binding.root.context
            binding.introAvatar.layoutParams = binding.introAvatar.layoutParams.apply {
                width = context.archiveDp(160)
                height = width
            }
            binding.introAvatar.backgroundTintList = null
            binding.introAvatar.setBackgroundResource(R.drawable.ic_instagram_archive_person)
            binding.introName.textSize = 20f
            binding.introUsername.text = username
            binding.introUsername.setTextColor(chrome.subtitle)
            binding.introUsername.visibility = if (username == null) View.GONE else View.VISIBLE
            binding.introProfile.visibility = binding.introUsername.visibility
            binding.introProfile.setTextColor(chrome.title)
            binding.introProfile.background = archivePill(chrome.panel, context.archiveDp(24))
            binding.introProfile.setOnClickListener {
                username?.let { context.openInstagramArchiveLink("https://www.instagram.com/$it/") }
            }
            return
        }
        holder.binding.introAvatar.text = participant
            .split(' ')
            .mapNotNull { word -> word.firstOrNull { it.isLetterOrDigit() } }
            .take(2)
            .joinToString("") { it.uppercase() }
            .ifEmpty { "?" }
    }

    class Holder(val binding: ItemChatIntroBinding) : RecyclerView.ViewHolder(binding.root)
}
