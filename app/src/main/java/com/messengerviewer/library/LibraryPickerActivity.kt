package com.messengerviewer.library

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContract
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.tabs.TabLayout
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.messengerviewer.R
import com.messengerviewer.SearchFieldBack
import com.messengerviewer.imports.ImportedArchives
import com.messengerviewer.unified.ChatPlatform
import com.messengerviewer.unified.sourceName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date

/** A chat the user ticked, with the account's own name when the library knows it. */
internal data class PickedChat(val chat: LibraryChat, val owner: String?, val account: String)

/**
 * Lists every chat in the library by platform. Searching shows matching chats on every tab; nothing
 * is ticked automatically. Returns the ticked chats, any number from each platform.
 */
class LibraryPickerActivity : AppCompatActivity() {
    internal class Pick : ActivityResultContract<Pick.Request, List<PickedChat>>() {
        data class Request(val query: String, val existing: List<String>)

        override fun createIntent(context: Context, input: Request) = Intent(context, LibraryPickerActivity::class.java)
            .putExtra(EXTRA_QUERY, input.query)
            .putStringArrayListExtra(EXTRA_EXISTING, ArrayList(input.existing))

        override fun parseResult(resultCode: Int, intent: Intent?): List<PickedChat> =
            intent?.getStringExtra(EXTRA_RESULT)?.takeIf { resultCode == RESULT_OK }
                ?.let { Gson().fromJson<List<PickedChat>>(it, object : TypeToken<List<PickedChat>>() {}.type) }
                .orEmpty()
    }

    private val platforms = listOf(ChatPlatform.MESSENGER, ChatPlatform.INSTAGRAM, ChatPlatform.WHATSAPP)
    private var all = emptyList<PickedChat>()
    /** Rows on the current tab: matching chats, then a heading, then the tab's other chats. */
    private var shown = emptyList<PickedChat?>()
    private val ticked = linkedMapOf<String, PickedChat>()
    private lateinit var existing: Set<String>
    private lateinit var tabs: TabLayout
    private lateinit var search: EditText
    private lateinit var add: MaterialButton
    private lateinit var empty: TextView
    private val adapter = Adapter()
    private val date = DateFormat.getDateInstance(DateFormat.MEDIUM)
    private val number = NumberFormat.getIntegerInstance()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_library_picker)
        setSupportActionBar(findViewById(R.id.toolbar))
        supportActionBar?.setTitle(R.string.library_pick_title)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        existing = intent.getStringArrayListExtra(EXTRA_EXISTING).orEmpty().toSet()
        tabs = findViewById(R.id.pickerTabs)
        search = findViewById(R.id.pickerSearch)
        add = findViewById(R.id.pickerAdd)
        empty = findViewById(R.id.pickerEmpty)
        SearchFieldBack.install(this, search)
        findViewById<RecyclerView>(R.id.pickerList).apply {
            layoutManager = LinearLayoutManager(this@LibraryPickerActivity)
            adapter = this@LibraryPickerActivity.adapter
        }
        platforms.forEach { tabs.addTab(tabs.newTab().setText(it.sourceName)) }
        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) = filter()
            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })
        if (savedInstanceState == null) search.setText(intent.getStringExtra(EXTRA_QUERY).orEmpty())
        search.doAfterTextChanged { filter() }
        add.setOnClickListener {
            setResult(RESULT_OK, Intent().putExtra(EXTRA_RESULT, Gson().toJson(ticked.values.toList())))
            finish()
        }
        savedInstanceState?.getStringArrayList("ticked")?.let { restoring = it.toSet() }
        lifecycleScope.launch {
            empty.isVisible = true
            empty.setText(R.string.library_reading)
            all = withContext(Dispatchers.IO) {
                // Oldest import first, so a chat found again in a later duplicate import keeps its first copy.
                ImportedArchives.list(this@LibraryPickerActivity).sortedBy { it.created }.flatMap { info ->
                    val entry = LibraryIndex.load(this@LibraryPickerActivity, info)
                    entry.chats.map { PickedChat(it, entry.owner, info.name) }
                }.let(LibraryRules::forPicker)
            }
            restoring?.let { keys -> all.filter { it.chat.exportUri in keys }.forEach { ticked[it.chat.exportUri] = it } }
            // Open on the first platform that has a match.
            val query = search.text.toString()
            platforms.indexOfFirst { p -> all.any { it.chat.platform == p && LibraryRules.matches(it.chat, query) } }
                .takeIf { it > 0 }?.let { tabs.getTabAt(it)?.select() }
            filter()
        }
    }

    private var restoring: Set<String>? = null

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList("ticked", ArrayList(ticked.keys))
    }

    override fun onSupportNavigateUp(): Boolean { finish(); return true }

    private fun filter() {
        val query = search.text.toString()
        val searching = query.isNotBlank()
        val matching = all.filter { LibraryRules.matches(it.chat, query) }
        platforms.forEachIndexed { index, platform ->
            val total = all.count { it.chat.platform == platform }
            val found = matching.count { it.chat.platform == platform }
            tabs.getTabAt(index)?.text = if (searching && found < total)
                getString(R.string.library_tab_found, platform.sourceName, found, total)
                else getString(R.string.library_tab, platform.sourceName, total)
        }
        val platform = platforms[tabs.selectedTabPosition.coerceAtLeast(0)]
        val hits = matching.filter { it.chat.platform == platform }
        // Chats titled with a phone number or nickname do not match a name, so keep them reachable.
        val others = if (searching) all.filter { it.chat.platform == platform && it !in hits } else emptyList()
        shown = hits + (if (others.isEmpty()) emptyList() else listOf<PickedChat?>(null) + others)
        adapter.notifyDataSetChanged()
        empty.isVisible = shown.isEmpty()
        empty.setText(R.string.library_no_chats)
        updateButton()
    }

    private fun updateButton() {
        add.isEnabled = ticked.isNotEmpty()
        add.text = if (ticked.isEmpty()) getString(R.string.library_add_none)
            else resources.getQuantityString(R.plurals.library_add, ticked.size, ticked.size)
    }

    private fun detail(item: PickedChat): String {
        val chat = item.chat
        val account = item.owner ?: item.account
        val count = if (chat.messageCount >= 0)
            resources.getQuantityString(R.plurals.library_messages, chat.messageCount, number.format(chat.messageCount)) else ""
        val dates = if (chat.lastTimestamp > 0) getString(R.string.library_detail_dates,
            date.format(Date(chat.firstTimestamp.takeIf { it > 0 } ?: chat.lastTimestamp)), date.format(Date(chat.lastTimestamp))) else ""
        val section = when (chat.section) {
            "", "inbox" -> null
            "message_requests" -> getString(R.string.library_section_requests)
            "archived_threads" -> getString(R.string.library_section_archived)
            else -> chat.section.replace('_', ' ')
        }
        val line = listOf(account, count, dates).filter { it.isNotBlank() }.joinToString(" · ")
        val tail = listOfNotNull(section, getString(R.string.library_already_added).takeIf { chat.exportUri in existing })
        return if (tail.isEmpty()) line else "$line\n${tail.joinToString(" · ")}"
    }

    private inner class Adapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        inner class Row(view: View) : RecyclerView.ViewHolder(view) {
            val check: CheckBox = view.findViewById(R.id.chatCheck)
            val title: TextView = view.findViewById(R.id.chatTitle)
            val detail: TextView = view.findViewById(R.id.chatDetail)
        }

        inner class Heading(view: TextView) : RecyclerView.ViewHolder(view)

        override fun getItemViewType(position: Int) = if (shown[position] == null) 1 else 0

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
            if (viewType == 1) Heading(TextView(parent.context).apply {
                val pad = (16 * resources.displayMetrics.density).toInt()
                setPadding(pad, pad, pad, pad / 2)
                setTextAppearance(R.style.ArchiveNote)
                setText(R.string.library_other_chats)
            }) else Row(LayoutInflater.from(parent.context).inflate(R.layout.item_library_chat, parent, false))

        override fun getItemCount() = shown.size

        override fun onBindViewHolder(viewHolder: RecyclerView.ViewHolder, position: Int) {
            val holder = viewHolder as? Row ?: return
            val item = shown[position] ?: return
            val key = item.chat.exportUri
            val added = key in existing
            holder.title.text = item.chat.title
            holder.detail.text = detail(item)
            holder.check.isChecked = added || key in ticked
            holder.check.isEnabled = !added
            holder.itemView.isEnabled = !added
            holder.itemView.alpha = if (added) 0.6f else 1f
            holder.itemView.setOnClickListener {
                if (ticked.remove(key) == null) ticked[key] = item
                holder.check.isChecked = key in ticked
                updateButton()
            }
        }
    }

    companion object {
        private const val EXTRA_QUERY = "query"
        private const val EXTRA_EXISTING = "existing"
        private const val EXTRA_RESULT = "result"
    }
}
