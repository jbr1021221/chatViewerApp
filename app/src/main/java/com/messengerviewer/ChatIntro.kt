package com.messengerviewer

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.RecyclerView
import com.messengerviewer.databinding.ItemChatIntroBinding

/** A presentation row kept separate from the searchable archive items. */
internal class ChatIntro(private val chrome: ChatChrome) :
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
        holder.binding.introAvatar.text = participant
            .split(' ')
            .mapNotNull { word -> word.firstOrNull { it.isLetterOrDigit() } }
            .take(2)
            .joinToString("") { it.uppercase() }
            .ifEmpty { "?" }
    }

    class Holder(val binding: ItemChatIntroBinding) : RecyclerView.ViewHolder(binding.root)
}
