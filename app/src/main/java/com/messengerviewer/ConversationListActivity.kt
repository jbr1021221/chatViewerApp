package com.messengerviewer

import com.google.android.material.dialog.MaterialAlertDialogBuilder
import android.content.ActivityNotFoundException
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
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.messengerviewer.databinding.ActivityConversationListBinding
import com.messengerviewer.instagram.InstagramSection
import java.text.SimpleDateFormat
import java.util.*

internal const val EXTRA_INSTAGRAM_ARCHIVE = "instagram_archive"
internal const val EXTRA_INSTAGRAM_INFERRED_OWNER = "instagram_inferred_owner"
data class ConversationSummary(
    val name: String,
    val fileName: String,
    val fileUri: Uri,
    val folderUri: Uri,
    val messageCount: Int,
    val lastMessage: String,
    val lastTimestamp: Long,
    val participantInitial: String,
    val instagramInferredOwner: String? = null,
    internal val isInstagramRequest: Boolean = false
)

class ConversationListActivity : AppCompatActivity() {

    private lateinit var inbox: InboxStyle
    private lateinit var binding: ActivityConversationListBinding
    private val viewModel: ConversationListViewModel by viewModels()
    private lateinit var adapter: ConversationListAdapter
    private var isShowingArchived = false
    private var instagramSection = InstagramSection.INBOX

    private val folders by lazy { ArchiveFolders(this) }
    private val instagram by lazy { intent.getBooleanExtra(EXTRA_INSTAGRAM_ARCHIVE, false) }
    private val instagramFolderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) {
            try {
                contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                folders.instagramTree = tree
                viewModel.loadInstagramFolder(this, tree)
            } catch (_: SecurityException) {
                Toast.makeText(this, R.string.person_keep_access_error, Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityConversationListBinding.inflate(layoutInflater)
        setContentView(binding.root)
        measureFirstLoad(viewModel.state, ListLoadingState.SUCCESS)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        isShowingArchived = savedInstanceState?.getBoolean("show_archived") ?: false
        if (savedInstanceState?.getBoolean("show_instagram_requests") == true) {
            instagramSection = InstagramSection.REQUESTS
        }
        applyTheme()

        adapter = ConversationListAdapter(::onConversationClick, ::onConversationLongClick) { inbox }
        binding.recyclerView.adapter = adapter
        binding.recyclerView.layoutManager = LinearLayoutManager(this)

        // Add swipe-to-archive functionality
        val swipeHandler = object : androidx.recyclerview.widget.ItemTouchHelper.SimpleCallback(0, 
            androidx.recyclerview.widget.ItemTouchHelper.LEFT or androidx.recyclerview.widget.ItemTouchHelper.RIGHT) {
            override fun onMove(r: RecyclerView, v: RecyclerView.ViewHolder, t: RecyclerView.ViewHolder) = false
            override fun onChildDraw(
                c: android.graphics.Canvas, recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder,
                dX: Float, dY: Float, actionState: Int, isCurrentlyActive: Boolean
            ) {
                inbox.drawSwipe(c, viewHolder.itemView, dX, isShowingArchived)
                super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive)
            }

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
                val summary = adapter.currentList.getOrNull(viewHolder.bindingAdapterPosition) ?: return
                toggleArchive(summary)
            }
        }
        androidx.recyclerview.widget.ItemTouchHelper(swipeHandler).attachToRecyclerView(binding.recyclerView)

        if (instagram) {
            binding.tvFolderInstructions.setText(R.string.archive_empty_instagram)
            binding.btnSettings.setText(R.string.instagram_add_folder)
            binding.btnSettings.setIconResource(R.drawable.ic_folder)
            binding.btnSettings.setOnClickListener { chooseInstagramFolder() }
            viewModel.instagramUnreadableParts.observe(this) { updateInstagramWarning() }
        } else {
            binding.btnSettings.setOnClickListener { openSettings() }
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
            if (instagram) invalidateOptionsMenu()
        }

        viewModel.conversations.observe(this) {
            refreshList(binding.searchInput.text.toString().lowercase())
        }

        viewModel.errorMessage.observe(this) { binding.tvError.text = it }
    }

    private fun onConversationClick(summary: ConversationSummary) {
        val intent = Intent(this, MainActivity::class.java)
        intent.putExtra("file_uri", summary.fileUri.toString())
        intent.putExtra("folder_uri", summary.folderUri.toString())
        intent.putExtra("display_name", summary.name)
        if (instagram) {
            intent.putExtra(EXTRA_INSTAGRAM_ARCHIVE, true)
            intent.putExtra(EXTRA_INSTAGRAM_INFERRED_OWNER, summary.instagramInferredOwner)
        }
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
        inbox = InboxStyle(this, whatsapp = false, instagramArchive = instagram)
        updateListTitle()
        with(binding) {
            inbox.apply(this@ConversationListActivity, toolbar, searchInput)
            root.setBackgroundColor(inbox.surface)
            layoutContent.setBackgroundColor(inbox.surface)
            recyclerView.setBackgroundColor(inbox.surface)
            tvConversationCount.setTextColor(inbox.muted)
            tvEmpty.setTextColor(inbox.muted)
            if (instagram) tvInstagramWarning.setTextColor(inbox.muted)
        }
    }

    private fun openSettings() {
        startActivity(Intent(this, SettingsActivity::class.java))
    }

    override fun onResume() {
        super.onResume()
        if (instagram) {
            folders.instagramTree?.let { tree -> viewModel.loadInstagramFolder(this, tree) }
            return
        }
        folders.messengerTree?.let { tree ->
            if (tree != viewModel.folderUri.value) viewModel.loadFolder(this, tree)
        }
        val instagram = ChatStylePreference.read(this) == ChatStylePreference.INSTAGRAM
        if (instagram != inbox.instagram) {
            applyTheme()
            adapter.notifyDataSetChanged()
            invalidateOptionsMenu()
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.list_menu, menu)
        menu.findItem(R.id.action_instagram_folder).isVisible = instagram
        menu.findItem(R.id.action_instagram_requests).apply {
            isVisible = instagram && viewModel.state.value == ListLoadingState.SUCCESS
            setTitle(if (instagramSection == InstagramSection.REQUESTS) R.string.instagram_inbox else R.string.instagram_requests)
        }
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem) = when (item.itemId) {
        android.R.id.home -> { onBackPressed(); true }
        R.id.action_archived -> {
            isShowingArchived = true
            updateListTitle()
            refreshList(binding.searchInput.text.toString().trim().lowercase())
            true
        }
        R.id.action_instagram_folder -> { chooseInstagramFolder(); true }
        R.id.action_instagram_requests -> {
            selectInstagramSection(if (instagramSection == InstagramSection.INBOX) InstagramSection.REQUESTS else InstagramSection.INBOX)
            true
        }
        R.id.action_settings -> { openSettings(); true }
        else -> super.onOptionsItemSelected(item)
    }

    private fun refreshList(query: String = "") {
        val all = viewModel.conversations.value ?: return
        val requests = instagram && instagramSection == InstagramSection.REQUESTS
        val archivedSet = viewModel.archivePrefs(this, instagram)
            .getStringSet(viewModel.archiveKey(requests), emptySet()) ?: emptySet()

        val filtered = all.filter {
            if (instagram && it.isInstagramRequest != requests) return@filter false
            val isArchived = archivedSet.contains(it.fileName)
            val matchesSearch = it.name.lowercase().contains(query)
            (isArchived == isShowingArchived) && matchesSearch
        }

        adapter.submitList(filtered)
        binding.tvConversationCount.text = if (isShowingArchived) "${filtered.size} archived" else
            resources.getQuantityString(R.plurals.inbox_conversations, filtered.size, filtered.size)
        binding.tvEmpty.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun updateListTitle() {
        val title = if (instagram && instagramSection == InstagramSection.REQUESTS) {
            if (isShowingArchived) R.string.instagram_archived_requests else R.string.instagram_requests
        } else inbox.title(isShowingArchived)
        supportActionBar?.setTitle(title)
    }

    private fun updateInstagramWarning() {
        val count = viewModel.instagramUnreadableParts.value.orEmpty()[instagramSection] ?: 0
        binding.tvInstagramWarning.text = resources.getQuantityString(R.plurals.instagram_unreadable_parts, count, count)
        binding.tvInstagramWarning.visibility = if (count > 0) View.VISIBLE else View.GONE
    }

    private fun selectInstagramSection(section: InstagramSection) {
        instagramSection = section
        isShowingArchived = false
        updateListTitle()
        updateInstagramWarning()
        refreshList(binding.searchInput.text.toString().trim().lowercase())
        invalidateOptionsMenu()
    }

    private fun onConversationLongClick(summary: ConversationSummary) {
        val title = if (isShowingArchived) R.string.inbox_unarchive_title else R.string.inbox_archive_title
        val detail = if (isShowingArchived) R.string.inbox_unarchive_detail else R.string.inbox_archive_detail
        val action = if (isShowingArchived) R.string.inbox_unarchive else R.string.inbox_archive

        MaterialAlertDialogBuilder(this, R.style.InboxDialog)
            .setTitle(title)
            .setMessage(getString(detail, summary.name))
            .setPositiveButton(action) { _, _ ->
                toggleArchive(summary)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show().apply {
                getButton(android.content.DialogInterface.BUTTON_POSITIVE).setTextColor(inbox.accent)
            }
    }

    private fun chooseInstagramFolder() {
        try {
            instagramFolderPicker.launch(folders.instagramTree)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.folder_picker_unavailable, Toast.LENGTH_LONG).show()
        }
    }

    private fun toggleArchive(summary: ConversationSummary) {
        viewModel.toggleArchive(this, summary.fileName, instagram, summary.isInstagramRequest)
        if (instagram) refreshList(binding.searchInput.text.toString().trim().lowercase())
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (instagram) {
            outState.putBoolean("show_archived", isShowingArchived)
            outState.putBoolean("show_instagram_requests", instagramSection == InstagramSection.REQUESTS)
        }
    }

    override fun onBackPressed() {
        if (isShowingArchived) {
            isShowingArchived = false
            updateListTitle()
            refreshList(binding.searchInput.text.toString().trim().lowercase())
        } else if (instagram && instagramSection == InstagramSection.REQUESTS) {
            selectInstagramSection(InstagramSection.INBOX)
        } else {
            super.onBackPressed()
        }
    }
}

internal class ConversationListAdapter(
    private val onClick: (ConversationSummary) -> Unit,
    private val onLongClick: (ConversationSummary) -> Unit,
    private val style: () -> InboxStyle
) : ListAdapter<ConversationSummary, ConversationListAdapter.VH>(DiffCB()) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_conversation, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(getItem(position), onClick, onLongClick)

    inner class VH(view: View) : RecyclerView.ViewHolder(view) {
        private val tvAvatar: TextView = view.findViewById(R.id.tvAvatar)
        private val tvName: TextView = view.findViewById(R.id.tvName)
        private val tvPreview: TextView = view.findViewById(R.id.tvPreview)
        private val tvTime: TextView = view.findViewById(R.id.tvTime)

        fun bind(s: ConversationSummary, onClick: (ConversationSummary) -> Unit, onLongClick: (ConversationSummary) -> Unit) {
            tvAvatar.text = s.participantInitial.uppercase()
            tvName.text = s.name
            tvPreview.text = s.lastMessage
            tvTime.text = if (s.lastTimestamp > 0)
                SimpleDateFormat("dd/MM/yy", Locale.getDefault()).format(Date(s.lastTimestamp))
            else ""
            itemView.setOnClickListener { onClick(s) }
            itemView.setOnLongClickListener { onLongClick(s); true }

            style().row(itemView, tvAvatar, tvName, tvPreview, tvTime, s.messageCount)
        }
    }

    class DiffCB : DiffUtil.ItemCallback<ConversationSummary>() {
        override fun areItemsTheSame(a: ConversationSummary, b: ConversationSummary) = a.fileUri == b.fileUri
        override fun areContentsTheSame(a: ConversationSummary, b: ConversationSummary) = a == b
    }
}