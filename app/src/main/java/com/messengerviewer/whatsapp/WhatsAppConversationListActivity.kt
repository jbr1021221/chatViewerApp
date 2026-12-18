package com.messengerviewer.whatsapp

import com.messengerviewer.measureFirstLoad
import android.app.Activity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.messengerviewer.InAppFolderPickerActivity
import com.messengerviewer.ListLoadingState
import com.messengerviewer.R
import com.messengerviewer.InboxStyle
import com.messengerviewer.ChatStylePreference
import com.messengerviewer.databinding.ActivityWhatsappListBinding
import java.text.SimpleDateFormat
import java.util.*

class WhatsAppConversationListActivity : AppCompatActivity() {

    companion object {
        private const val PREFS_WA = "wa_folders"
        private const val KEY_FOLDERS = "folder_entries"
        // Entry format: "tree|content://..." or "path|/storage/..."
    }

    private lateinit var inbox: InboxStyle
    private lateinit var binding: ActivityWhatsappListBinding
    private val viewModel: WhatsAppConversationListViewModel by viewModels()
    private lateinit var adapter: WhatsAppConversationListAdapter

    private val systemFolderPicker = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        uri?.let {
            contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            saveAndLoadFolder(it.toString(), useTreeUri = true)
        }
    }

    private val inAppFolderPicker = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val path = result.data?.getStringExtra(
                InAppFolderPickerActivity.RESULT_FOLDER_PATH) ?: return@registerForActivityResult
            saveAndLoadFolder(path, useTreeUri = false)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityWhatsappListBinding.inflate(layoutInflater)
        setContentView(binding.root)
        measureFirstLoad(viewModel.state, ListLoadingState.SUCCESS)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        applyTheme()

        binding.layoutSearch.visibility = if (inbox.instagram) View.VISIBLE else View.GONE
        adapter = WhatsAppConversationListAdapter(::onItemClick) { inbox }
        binding.recyclerView.adapter = adapter
        binding.recyclerView.layoutManager = LinearLayoutManager(this)

        binding.btnChangeFolder.setOnClickListener { launchFolderPicker() }
        binding.btnSelectFolder.setOnClickListener { launchFolderPicker() }

        binding.searchInput.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) { refreshList(s.toString().trim().lowercase()) }
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })

        viewModel.state.observe(this) { state ->
            when (state) {
                ListLoadingState.IDLE    -> showState(welcome = true)
                ListLoadingState.LOADING -> showState(loading = true)
                ListLoadingState.SUCCESS -> showState(content = true)
                ListLoadingState.ERROR   -> showState(error = true)
                null -> {}
            }
        }

        viewModel.conversations.observe(this) { refreshList(binding.searchInput.text.toString().lowercase()) }

        viewModel.errorMessage.observe(this) { msg ->
            if (!msg.isNullOrEmpty()) {
                androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle("Folder Scan Result")
                    .setMessage(msg)
                    .setPositiveButton("Pick Different Folder") { _, _ -> launchFolderPicker() }
                    .setNegativeButton("OK", null)
                    .show()
            }
        }

        val hasSaved = getSharedPreferences(PREFS_WA, 0)
            .getStringSet(KEY_FOLDERS, emptySet())?.isNotEmpty() == true
        if (hasSaved) {
            reloadAllSavedFolders()
        } else {
            showState(welcome = true)
        }
    }

    private fun launchFolderPicker() {
        val canUseSystem = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
            .resolveActivity(packageManager) != null
        if (canUseSystem) {
            try {
                systemFolderPicker.launch(null)
            } catch (e: Exception) {
                launchInAppPicker()
            }
        } else {
            launchInAppPicker()
        }
    }

    private fun launchInAppPicker() {
        inAppFolderPicker.launch(Intent(this, InAppFolderPickerActivity::class.java))
    }

    private fun saveFolder(pathOrUri: String, isTree: Boolean) {
        val prefs = getSharedPreferences(PREFS_WA, 0)
        val existing = prefs.getStringSet(KEY_FOLDERS, emptySet())?.toMutableSet()
            ?: mutableSetOf()
        existing.add("${if (isTree) "tree" else "path"}|$pathOrUri")
        prefs.edit().putStringSet(KEY_FOLDERS, existing).apply()
    }

    private fun saveAndLoadFolder(pathOrUri: String, useTreeUri: Boolean) {
        saveFolder(pathOrUri, useTreeUri)
        if (useTreeUri) {
            viewModel.loadFolder(this, Uri.parse(pathOrUri))
        } else {
            viewModel.loadFolderFromPath(this, pathOrUri)
        }
    }

    private fun reloadAllSavedFolders() {
        val entries = getSharedPreferences(PREFS_WA, 0)
            .getStringSet(KEY_FOLDERS, emptySet()) ?: return
        entries.forEach { entry ->
            val isTree = entry.startsWith("tree|")
            val value = entry.substringAfter("|")
            if (isTree) viewModel.loadFolder(this, Uri.parse(value))
            else viewModel.loadFolderFromPath(this, value)
        }
    }

    private fun clearAllFolders() {
        getSharedPreferences(PREFS_WA, 0).edit().clear().apply()
        viewModel.clearConversations()
    }

    private fun onItemClick(summary: WhatsAppConversationSummary) {
        val folderStr = summary.folderUri.toString()
        val folderUriStr = when {
            folderStr.contains("/tree/") -> folderStr       // SAF tree URI — safe for DocumentFile
            folderStr.startsWith("file://") -> folderStr    // in-app picker file:// URI
            summary.folderPath.isNotEmpty() -> "file://${summary.folderPath}"
            else -> ""
        }
        val intent = Intent(this, WhatsAppChatActivity::class.java)
        intent.putExtra("file_uri", summary.fileUri.toString())
        intent.putExtra("folder_uri", folderUriStr)
        intent.putExtra("contact_name", summary.contactName)
        intent.putExtra("owner_name", summary.ownerName)
        startActivity(intent)
    }

    private fun showState(
        welcome: Boolean = false, loading: Boolean = false,
        content: Boolean = false, error: Boolean = false
    ) {
        binding.layoutWelcome.visibility = if (welcome) View.VISIBLE else View.GONE
        binding.layoutLoading.visibility = if (loading) View.VISIBLE else View.GONE
        binding.layoutContent.visibility = if (content) View.VISIBLE else View.GONE
        binding.tvError.visibility = if (error) View.VISIBLE else View.GONE
    }

    private fun refreshList(query: String = "") {
        val all = viewModel.conversations.value ?: return
        val filtered = if (query.isEmpty()) all
        else all.filter { s ->
            s.contactName.lowercase().contains(query) ||
            s.participantNames.any { it.lowercase().contains(query) }
        }
        adapter.submitList(filtered)
        binding.tvCount.text = when (filtered.size) {
            0 -> "No chats loaded"
            1 -> "1 chat"
            else -> "${filtered.size} chats"
        }
        binding.tvEmpty.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun applyTheme() {
        inbox = InboxStyle(this, whatsapp = true)
        supportActionBar?.setTitle(inbox.title(false))
        with(binding) {
            inbox.apply(this@WhatsAppConversationListActivity, toolbar, searchInput, btnChangeFolder)
            root.setBackgroundColor(inbox.surface)
            layoutContent.setBackgroundColor(inbox.surface)
            recyclerView.setBackgroundColor(inbox.surface)
            tvCount.setTextColor(inbox.muted)
            tvEmpty.setTextColor(inbox.muted)
        }
    }

    override fun onResume() {
        super.onResume()
        val instagram = ChatStylePreference.read(this) == ChatStylePreference.INSTAGRAM
        if (instagram != inbox.instagram) {
            applyTheme()
            if (inbox.instagram) binding.layoutSearch.visibility = View.VISIBLE
            adapter.notifyDataSetChanged()
            invalidateOptionsMenu()
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_wa_list, menu)
        menu.findItem(R.id.action_search_toggle).icon?.mutate()?.setTint(inbox.headerText)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            android.R.id.home -> { onBackPressed(); true }
            R.id.action_search_toggle -> {
                val search = binding.layoutSearch
                if (search.visibility == View.VISIBLE) {
                    search.visibility = View.GONE
                    binding.searchInput.setText("")
                    refreshList("")
                } else {
                    search.visibility = View.VISIBLE
                    binding.searchInput.requestFocus()
                    androidx.core.view.WindowCompat.getInsetsController(window, binding.searchInput)
                        .show(androidx.core.view.WindowInsetsCompat.Type.ime())
                }
                true
            }
            R.id.action_add_folder -> { launchFolderPicker(); true }
            R.id.action_clear_wa_chats -> {
                MaterialAlertDialogBuilder(this, R.style.InboxDialog)
                    .setTitle(R.string.inbox_clear_title)
                    .setMessage(R.string.inbox_clear_detail)
                    .setPositiveButton(R.string.inbox_clear) { _, _ -> clearAllFolders() }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show().apply {
                        getButton(android.content.DialogInterface.BUTTON_POSITIVE).setTextColor(
                            context.getColor(R.color.stitch_error))
                    }
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }
}

internal class WhatsAppConversationListAdapter(
    private val onClick: (WhatsAppConversationSummary) -> Unit,
    private val style: () -> InboxStyle
) : ListAdapter<WhatsAppConversationSummary, WhatsAppConversationListAdapter.VH>(DiffCB()) {

    override fun getItemViewType(position: Int) =
        if (style().instagram) R.layout.item_conversation else R.layout.item_whatsapp_conversation

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(viewType, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(getItem(position), onClick)

    inner class VH(view: View) : RecyclerView.ViewHolder(view) {
        private val tvAvatar: TextView = view.findViewById(R.id.tvAvatar)
        private val tvName: TextView = view.findViewById(R.id.tvName)
        private val tvPreview: TextView = view.findViewById(R.id.tvPreview)
        private val tvTime: TextView = view.findViewById(R.id.tvTime)

        fun bind(s: WhatsAppConversationSummary, onClick: (WhatsAppConversationSummary) -> Unit) {
            tvAvatar.text = s.contactInitial
            tvName.text = s.contactName
            tvPreview.text = s.lastMessage.ifEmpty { "No messages" }
            val timeStr = if (s.lastTimestamp > 0L) formatWhatsAppTime(s.lastTimestamp) else ""
            tvTime.text = timeStr

            style().row(itemView, tvAvatar, tvName, tvPreview, tvTime, s.messageCount)
            itemView.setOnClickListener { onClick(s) }
        }

        private fun formatWhatsAppTime(ts: Long): String {
            val diff = System.currentTimeMillis() - ts
            return when {
                diff < 24 * 60 * 60 * 1000L ->
                    SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(ts))
                diff < 7 * 24 * 60 * 60 * 1000L ->
                    SimpleDateFormat("EEE", Locale.getDefault()).format(Date(ts))
                else ->
                    SimpleDateFormat("dd/MM/yy", Locale.getDefault()).format(Date(ts))
            }
        }
    }

    class DiffCB : DiffUtil.ItemCallback<WhatsAppConversationSummary>() {
        override fun areItemsTheSame(a: WhatsAppConversationSummary, b: WhatsAppConversationSummary) =
            a.fileUri == b.fileUri
        override fun areContentsTheSame(a: WhatsAppConversationSummary, b: WhatsAppConversationSummary) =
            a == b
    }
}
