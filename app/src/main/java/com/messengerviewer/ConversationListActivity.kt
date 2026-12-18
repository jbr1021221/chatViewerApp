package com.messengerviewer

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
import com.messengerviewer.databinding.ActivityConversationListBinding
import java.text.SimpleDateFormat
import java.util.*

// Defined here to avoid cross-file resolution issues
data class ConversationSummary(
    val name: String,
    val fileName: String,
    val fileUri: Uri,
    val folderUri: Uri,
    val messageCount: Int,
    val lastMessage: String,
    val lastTimestamp: Long,
    val participantInitial: String
)

class ConversationListActivity : AppCompatActivity() {

    private lateinit var binding: ActivityConversationListBinding
    private val viewModel: ConversationListViewModel by viewModels()
    private lateinit var adapter: ConversationListAdapter
    private var isShowingArchived = false

    private val folderPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        uri?.let {
            contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            getSharedPreferences("app", 0).edit().putString("last_folder", it.toString()).apply()
            viewModel.loadFolder(this, it)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityConversationListBinding.inflate(layoutInflater)
        setContentView(binding.root)
        measureFirstLoad(viewModel.state, ListLoadingState.SUCCESS)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.setTitle(R.string.chat_style_messenger)
        applyTheme()

        adapter = ConversationListAdapter(::onConversationClick, ::onConversationLongClick)
        binding.recyclerView.adapter = adapter
        binding.recyclerView.layoutManager = LinearLayoutManager(this)

        // Add swipe-to-archive functionality
        val swipeHandler = object : androidx.recyclerview.widget.ItemTouchHelper.SimpleCallback(0, 
            androidx.recyclerview.widget.ItemTouchHelper.LEFT or androidx.recyclerview.widget.ItemTouchHelper.RIGHT) {
            override fun onMove(r: RecyclerView, v: RecyclerView.ViewHolder, t: RecyclerView.ViewHolder) = false
            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
                val position = viewHolder.adapterPosition
                val summary = adapter.currentList[position]
                viewModel.toggleArchive(this@ConversationListActivity, summary.fileName)
            }
        }
        androidx.recyclerview.widget.ItemTouchHelper(swipeHandler).attachToRecyclerView(binding.recyclerView)

        binding.btnChangeFolder.setOnClickListener { binding.btnSelectFolder.performClick() }
        binding.btnSelectFolder.setOnClickListener {
            try {
                folderPickerLauncher.launch(null)
            } catch (e: android.content.ActivityNotFoundException) {
                androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle("Folder Picker Not Available")
                    .setMessage(
                        "Your device does not support folder picking.\n\n" +
                        "Please copy your Messenger JSON export folder to " +
                        "Downloads and try again."
                    )
                    .setPositiveButton("Try Again") { _, _ ->
                        try { folderPickerLauncher.launch(null) } catch (e: Exception) { }
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        }

        binding.searchInput.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                val q = s.toString().trim().lowercase()
                refreshList(q)
            }
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })

        viewModel.state.observe(this) { state ->
            when (state) {
                ListLoadingState.IDLE -> showState(welcome = true)
                ListLoadingState.LOADING -> showState(loading = true)
                ListLoadingState.SUCCESS -> showState(content = true)
                ListLoadingState.ERROR -> showState(error = true)
                null -> {}
            }
        }

        viewModel.conversations.observe(this) {
            refreshList(binding.searchInput.text.toString().lowercase())
        }

        viewModel.errorMessage.observe(this) { binding.tvError.text = it }

        val lastFolder = getSharedPreferences("app", 0).getString("last_folder", null)
        if (lastFolder != null) viewModel.loadFolder(this, Uri.parse(lastFolder))
    }

    private fun onConversationClick(summary: ConversationSummary) {
        val intent = Intent(this, MainActivity::class.java)
        intent.putExtra("file_uri", summary.fileUri.toString())
        intent.putExtra("folder_uri", summary.folderUri.toString())
        intent.putExtra("display_name", summary.name)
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

    private fun applyTheme() {
        val theme = ThemeHelper.getTheme(this)
        ThemeHelper.applyStatusBar(window, theme)

        // Toolbar
        binding.toolbar.setBackgroundColor(ThemeHelper.toolbarBg(theme))

        // Root / containers
        binding.root.setBackgroundColor(ThemeHelper.bg(theme))
        binding.layoutWelcome.setBackgroundColor(ThemeHelper.bg(theme))
        binding.layoutLoading.setBackgroundColor(ThemeHelper.bg(theme))
        binding.layoutContent.setBackgroundColor(ThemeHelper.bg(theme))
        binding.recyclerView.setBackgroundColor(ThemeHelper.bg(theme))

        // Stats bar & Search area
        binding.layoutStats.setBackgroundColor(ThemeHelper.surface(theme))
        binding.layoutSearch.setBackgroundColor(ThemeHelper.surface(theme))

        // Search bar background
        ThemeHelper.applySearchField(binding.searchInput, theme)

        // Conversation count label
        binding.tvConversationCount.setTextColor(ThemeHelper.textSecondary(theme))
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.list_menu, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem) = when (item.itemId) {
        android.R.id.home -> { onBackPressedDispatcher.onBackPressed(); true }
        R.id.action_open_folder -> { binding.btnSelectFolder.performClick(); true }
        R.id.action_archived -> {
            isShowingArchived = true
            supportActionBar?.title = "Archived Chats"
            refreshList()
            true
        }
        R.id.action_settings -> { startActivity(Intent(this, SettingsActivity::class.java)); true }
        else -> super.onOptionsItemSelected(item)
    }

    private fun refreshList(query: String = "") {
        val all = viewModel.conversations.value ?: return
        val archivedSet = getSharedPreferences("archived_chats", 0)
            .getStringSet("archived_files", emptySet()) ?: emptySet()

        val filtered = all.filter {
            val isArchived = archivedSet.contains(it.fileName)
            val matchesSearch = it.name.lowercase().contains(query)
            (isArchived == isShowingArchived) && matchesSearch
        }

        adapter.submitList(filtered)
        binding.tvConversationCount.text = if (isShowingArchived) "${filtered.size} archived" else "${filtered.size} conversations"
        binding.tvEmpty.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun onConversationLongClick(summary: ConversationSummary) {
        val title = if (isShowingArchived) "Unarchive chat?" else "Archive chat?"
        val message = if (isShowingArchived) "Move this chat back to the main list." else "Hide this chat from the main list."
        val btn = if (isShowingArchived) "Unarchive" else "Archive"

        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(btn) { _, _ ->
                viewModel.toggleArchive(this, summary.fileName)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    override fun onBackPressed() {
        if (isShowingArchived) {
            isShowingArchived = false
            supportActionBar?.setTitle(R.string.chat_style_messenger)
            refreshList()
        } else {
            super.onBackPressed()
        }
    }
}

class ConversationListAdapter(
    private val onClick: (ConversationSummary) -> Unit,
    private val onLongClick: (ConversationSummary) -> Unit
) : ListAdapter<ConversationSummary, ConversationListAdapter.VH>(DiffCB()) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_conversation, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(getItem(position), onClick, onLongClick)

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        private val tvAvatar: TextView = view.findViewById(R.id.tvAvatar)
        private val tvName: TextView = view.findViewById(R.id.tvName)
        private val tvPreview: TextView = view.findViewById(R.id.tvPreview)
        private val tvTime: TextView = view.findViewById(R.id.tvTime)
        private val tvCount: TextView = view.findViewById(R.id.tvCount)

        fun bind(s: ConversationSummary, onClick: (ConversationSummary) -> Unit, onLongClick: (ConversationSummary) -> Unit) {
            tvAvatar.text = s.participantInitial.uppercase()
            tvName.text = s.name
            tvPreview.text = s.lastMessage
            tvCount.text = "${s.messageCount} msgs"
            tvTime.text = if (s.lastTimestamp > 0)
                SimpleDateFormat("dd/MM/yy", Locale.getDefault()).format(Date(s.lastTimestamp))
            else ""
            itemView.setOnClickListener { onClick(s) }
            itemView.setOnLongClickListener { onLongClick(s); true }

            // Apply active theme to list item
            val theme = ThemeHelper.getTheme(itemView.context)
            itemView.setBackgroundColor(ThemeHelper.surface(theme))
            tvName.setTextColor(ThemeHelper.textPrimary(theme))
            tvPreview.setTextColor(ThemeHelper.textSecondary(theme))
            tvTime.setTextColor(ThemeHelper.textHint(theme))
            tvCount.setTextColor(ThemeHelper.textHint(theme))
            ThemeHelper.applyAvatar(tvAvatar, theme)
        }
    }

    class DiffCB : DiffUtil.ItemCallback<ConversationSummary>() {
        override fun areItemsTheSame(a: ConversationSummary, b: ConversationSummary) = a.fileUri == b.fileUri
        override fun areContentsTheSame(a: ConversationSummary, b: ConversationSummary) = a == b
    }
}