package com.messengerviewer.unified

import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.messengerviewer.R
import com.messengerviewer.databinding.ActivityUnifiedPersonListBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class UnifiedPersonListActivity : AppCompatActivity() {

    private lateinit var binding: ActivityUnifiedPersonListBinding
    private lateinit var adapter: PersonAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityUnifiedPersonListBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.title = "Unified Chat"

        adapter = PersonAdapter { profile ->
            startActivity(Intent(this, UnifiedChatActivity::class.java).apply {
                putExtra(UnifiedChatActivity.EXTRA_PROFILE_ID, profile.id)
            })
        }
        binding.recyclerView.adapter = adapter
        binding.recyclerView.layoutManager = LinearLayoutManager(this)

        binding.fab.setOnClickListener {
            startActivity(Intent(this, CreatePersonActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        val profiles = PersonProfileStore.getAll(this)
        adapter.submitList(profiles)
        binding.tvEmpty.visibility = if (profiles.isEmpty()) View.VISIBLE else View.GONE
    }

    companion object {
        private val AVATAR_COLORS = intArrayOf(
            0xFFE57373.toInt(), 0xFFBA68C8.toInt(), 0xFF64B5F6.toInt(),
            0xFF4DB6AC.toInt(), 0xFF81C784.toInt(), 0xFFFFB74D.toInt(),
            0xFFFF8A65.toInt(), 0xFF90A4AE.toInt(), 0xFFF06292.toInt()
        )
        fun avatarColorFor(name: String) =
            AVATAR_COLORS[Math.abs(name.hashCode()) % AVATAR_COLORS.size]
    }
}

private class PersonAdapter(
    private val onClick: (PersonProfile) -> Unit
) : ListAdapter<PersonProfile, PersonAdapter.VH>(Diff()) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_unified_person, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(getItem(position))

    inner class VH(view: View) : RecyclerView.ViewHolder(view) {
        private val tvAvatar: TextView = view.findViewById(R.id.tvAvatar)
        private val tvName: TextView = view.findViewById(R.id.tvName)
        private val tvPreview: TextView = view.findViewById(R.id.tvPreview)
        private val tvTime: TextView = view.findViewById(R.id.tvTime)
        private val dotWA: View = view.findViewById(R.id.dotWA)
        private val dotMSG: View = view.findViewById(R.id.dotMessenger)

        fun bind(p: PersonProfile) {
            val initial = p.displayName.firstOrNull { it.isLetterOrDigit() }
                ?.uppercaseChar()?.toString() ?: "?"
            tvAvatar.text = initial
            (tvAvatar.background.mutate() as? GradientDrawable)
                ?.setColor(UnifiedPersonListActivity.avatarColorFor(p.displayName))

            tvName.text = p.displayName

            val parts = listOfNotNull(
                if (p.whatsappFileUri != null) "WhatsApp" else null,
                if (p.messengerFileUri != null) "Messenger" else null
            )
            tvPreview.text = if (parts.isEmpty()) "No platforms linked"
            else parts.joinToString(" · ")

            val fmt = SimpleDateFormat("MMM d", Locale.getDefault())
            tvTime.text = fmt.format(Date(p.createdAt))

            dotWA.visibility = if (p.whatsappFileUri != null) View.VISIBLE else View.GONE
            dotMSG.visibility = if (p.messengerFileUri != null) View.VISIBLE else View.GONE

            itemView.setOnClickListener { onClick(p) }
            itemView.setOnLongClickListener {
                val intent = Intent(itemView.context, EditPersonActivity::class.java)
                intent.putExtra(EditPersonActivity.EXTRA_PROFILE_ID, p.id)
                itemView.context.startActivity(intent)
                true
            }
        }
    }

    private class Diff : DiffUtil.ItemCallback<PersonProfile>() {
        override fun areItemsTheSame(a: PersonProfile, b: PersonProfile) = a.id == b.id
        override fun areContentsTheSame(a: PersonProfile, b: PersonProfile) = a == b
    }
}
