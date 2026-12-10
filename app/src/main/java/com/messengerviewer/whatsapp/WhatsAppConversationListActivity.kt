package com.messengerviewer.whatsapp

import android.app.Activity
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
import com.messengerviewer.databinding.ActivityWhatsappListBinding
import java.text.SimpleDateFormat
import java.util.*

class WhatsAppConversationListActivity : AppCompatActivity() {

    companion object {
        private const val PREFS_WA = "wa_folders"
        private const val KEY_FOLDERS = "folder_entries"
        // Entry format: "tree|content://..." or "path|/storage/..."
    }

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
        setSupportActionBar(binding.toolbar)
        supportActionBar?.title = "WhatsApp"
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        applyTheme()

        adapter = WhatsAppConversationListAdapter(::onItemClick)
        binding.recyclerView.adapter = adapter
        binding.recyclerView.layoutManager = LinearLayoutManager(this)

        binding.btnSelectFolder.text = "+ Add WhatsApp Export"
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
        // WA screen always uses WA brand colors regardless of app theme
        window.statusBarColor = android.graphics.Color.parseColor("#075E54")
        binding.toolbar.setBackgroundColor(android.graphics.Color.parseColor("#075E54"))
        binding.root.setBackgroundColor(android.graphics.Color.WHITE)
        binding.layoutWelcome.setBackgroundColor(android.graphics.Color.WHITE)
        binding.layoutLoading.setBackgroundColor(android.graphics.Color.WHITE)
        binding.layoutContent.setBackgroundColor(android.graphics.Color.WHITE)
        binding.recyclerView.setBackgroundColor(android.graphics.Color.WHITE)
        binding.layoutStats.setBackgroundColor(android.graphics.Color.WHITE)
        binding.layoutSearch.setBackgroundColor(android.graphics.Color.parseColor("#F0F2F5"))
        binding.tvCount.setTextColor(android.graphics.Color.parseColor("#8696A0"))
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_wa_list, menu)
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
                }
                true
            }
            R.id.action_add_folder -> { launchFolderPicker(); true }
            R.id.action_clear_wa_chats -> {
                androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle("Clear All Chats")
                    .setMessage("Remove all loaded conversations? Your files won't be deleted.")
                    .setPositiveButton("Clear") { _, _ -> clearAllFolders() }
                    .setNegativeButton("Cancel", null)
                    .show()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }
}

class WhatsAppConversationListAdapter(
    private val onClick: (WhatsAppConversationSummary) -> Unit
) : ListAdapter<WhatsAppConversationSummary, WhatsAppConversationListAdapter.VH>(DiffCB()) {

    companion object {
        private val AVATAR_COLORS = intArrayOf(
            0xFFE57373.toInt(), 0xFFBA68C8.toInt(), 0xFF64B5F6.toInt(),
            0xFF4DB6AC.toInt(), 0xFF81C784.toInt(), 0xFFFFB74D.toInt(),
            0xFFFF8A65.toInt(), 0xFF90A4AE.toInt(), 0xFFF06292.toInt(),
            0xFF4FC3F7.toInt(), 0xFFCE93D8.toInt(), 0xFF80CBC4.toInt()
        )
        fun avatarColorFor(name: String) =
            AVATAR_COLORS[Math.abs(name.hashCode()) % AVATAR_COLORS.size]
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_whatsapp_conversation, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(getItem(position), onClick)

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        private val tvAvatar: TextView = view.findViewById(R.id.tvAvatar)
        private val tvName: TextView = view.findViewById(R.id.tvName)
        private val tvPreview: TextView = view.findViewById(R.id.tvPreview)
        private val tvTime: TextView = view.findViewById(R.id.tvTime)
        private val tvCount: TextView = view.findViewById(R.id.tvCount)

        fun bind(s: WhatsAppConversationSummary, onClick: (WhatsAppConversationSummary) -> Unit) {
            tvAvatar.text = s.contactInitial
            // Color avatar based on contact name (consistent hash)
            (tvAvatar.background.mutate() as? android.graphics.drawable.GradientDrawable)
                ?.setColor(avatarColorFor(s.contactName))

            tvName.text = s.contactName
            tvPreview.text = s.lastMessage.ifEmpty { "No messages" }
            tvCount.visibility = View.GONE

            val timeStr = if (s.lastTimestamp > 0L) formatWhatsAppTime(s.lastTimestamp) else ""
            tvTime.text = timeStr

            // Green time for recent (within last 7 days), gray otherwise
            val isRecent = s.lastTimestamp > 0L &&
                (System.currentTimeMillis() - s.lastTimestamp) < 7 * 24 * 60 * 60 * 1000L
            tvTime.setTextColor(if (isRecent) 0xFF25D366.toInt() else 0xFF8696A0.toInt())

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
