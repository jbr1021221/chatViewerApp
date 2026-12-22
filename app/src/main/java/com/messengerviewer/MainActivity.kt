package com.messengerviewer

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.messengerviewer.unified.ChatPlatform
import com.messengerviewer.instagram.instagramThreadKey
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.addCallback
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.tabs.TabLayout
import com.messengerviewer.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var displayedChatStyle: ChatStylePreference
    private val viewModel: ConversationViewModel by viewModels()
    private var archiveFile: String? = null
    internal val isInstagramArchive by lazy { intent.getBooleanExtra(EXTRA_INSTAGRAM_ARCHIVE, false) }
    internal val timelinePlatform get() = if (isInstagramArchive) ChatPlatform.INSTAGRAM
        else displayedChatStyle.forSource(ChatPlatform.MESSENGER)
    private val chrome by lazy { ChatChrome(this, timelinePlatform) }
    private val owners by lazy {
        getSharedPreferences(if (isInstagramArchive) "instagram_chat_owners" else "messenger_chat_owners", MODE_PRIVATE)
    }
    private val folders by lazy { ArchiveFolders(this) }
    private val instagramMediaPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { media ->
        val thread = intent.getStringExtra("folder_uri")?.let(Uri::parse)
        if (media != null && thread != null) {
            try {
                contentResolver.takePersistableUriPermission(media, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                folders.linkInstagramMedia(thread, media)
                loadInstagramChat(thread)
                recreate()
            } catch (_: SecurityException) {
                Toast.makeText(this, R.string.person_keep_access_error, Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        measureFirstLoad(viewModel.loadingState, LoadingState.SUCCESS)
        setSupportActionBar(binding.toolbar)
        displayedChatStyle = ChatStylePreference.read(this)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        setupViewPager()
        observeViewModel()
        applyTheme()

        binding.btnSelectFolder.setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java)) }
        binding.btnTryAgain.setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java)) }

        // Launched from ConversationListActivity — load specific file directly
        val fileUriStr = intent.getStringExtra("file_uri")
        val folderUriStr = intent.getStringExtra("folder_uri")
        archiveFile = if (isInstagramArchive) folderUriStr?.let { instagramThreadKey(Uri.parse(it)) } else fileUriStr
        val displayName = intent.getStringExtra("display_name")

        if (isInstagramArchive) {
            if (viewModel.loadingState.value == LoadingState.IDLE) {
                viewModel.setArchiveOwner(archiveFile?.let { owners.getString(it, "") }.orEmpty())
                loadInstagramChat(folderUriStr?.let(Uri::parse))
            }
            viewModel.instagramUnreadableParts.observe(this) { count ->
                binding.tvInstagramWarning.text = resources.getQuantityString(R.plurals.instagram_unreadable_parts, count, count)
                binding.tvInstagramWarning.visibility = if (count > 0) View.VISIBLE else View.GONE
            }
        } else if (fileUriStr != null && folderUriStr != null) {
            // Grant permission on folder URI if needed
            try {
                contentResolver.takePersistableUriPermission(
                    Uri.parse(folderUriStr), Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (e: Exception) { /* already granted */ }

            if (displayName != null) supportActionBar?.title = displayName
            if (viewModel.loadingState.value == LoadingState.IDLE) {
                viewModel.setArchiveOwner(owners.getString(fileUriStr, "").orEmpty())
                viewModel.loadConversation(this, Uri.parse(fileUriStr), Uri.parse(folderUriStr))
            }
        }

        onBackPressedDispatcher.addCallback(this, enabled = false) {
            binding.viewPager.setCurrentItem(0, false)
        }.also { callback ->
            binding.viewPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                override fun onPageSelected(position: Int) {
                    callback.isEnabled = position > 0
                }
            })
        }

        viewModel.isJumping.observe(this) { jumping ->
            if (jumping) {
                binding.jumpOverlay.visibility = View.VISIBLE
                binding.viewPager.setCurrentItem(0, false) // instantly switch to the All tab
            } else {
                binding.jumpOverlay.visibility = View.GONE
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!isInstagramArchive && ChatStylePreference.read(this) != displayedChatStyle) recreate()
        else updateHeader()
    }

    private fun loadInstagramChat(folder: Uri?) {
        val title = intent.getStringExtra("display_name") ?: getString(R.string.chat_style_instagram)
        viewModel.loadInstagramConversation(this, folder, title, folder?.let(folders::instagramMediaTree))
    }

    private fun chooseInstagramMediaFolder() {
        val thread = intent.getStringExtra("folder_uri")?.let(Uri::parse) ?: return
        try {
            instagramMediaPicker.launch(folders.instagramMediaTree(thread) ?: thread)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.folder_picker_unavailable, Toast.LENGTH_LONG).show()
        }
    }

    private fun setupViewPager() {
        binding.viewPager.adapter = ConversationPagerAdapter(this)
        binding.viewPager.isUserInputEnabled = false
        val labels = listOf(R.string.shared_voice, R.string.shared_videos, R.string.shared_images,
            R.string.shared_links, R.string.shared_starred)
        labels.forEach { binding.tabLayout.addTab(binding.tabLayout.newTab().setText(it)) }
        binding.tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                if (binding.viewPager.currentItem > 0) binding.viewPager.setCurrentItem(tab.position + 1, false)
            }

            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })
        binding.viewPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                binding.tabLayout.visibility = if (position > 0) View.VISIBLE else View.GONE
                if (position > 0) binding.tabLayout.getTabAt(position - 1)?.select()
                updateHeader()
                invalidateOptionsMenu()
            }
        })
    }

    private fun observeViewModel() {
        viewModel.loadingState.observe(this) { state ->
            when (state) {
                LoadingState.IDLE -> showLayout(welcome = true)
                LoadingState.LOADING -> showLayout(loading = true)
                LoadingState.SUCCESS -> { showLayout(content = true); updateHeader(); invalidateOptionsMenu() }
                LoadingState.ERROR -> showLayout(error = true)
                null -> {}
            }
        }
        viewModel.errorMessage.observe(this) { binding.tvError.text = it }
    }

    private fun showLayout(
        welcome: Boolean = false, loading: Boolean = false,
        content: Boolean = false, error: Boolean = false
    ) {
        binding.layoutWelcome.visibility = if (welcome) View.VISIBLE else View.GONE
        binding.layoutLoading.visibility = if (loading) View.VISIBLE else View.GONE
        binding.tabLayout.visibility = if (content && binding.viewPager.currentItem > 0) View.VISIBLE else View.GONE
        binding.viewPager.visibility = if (content) View.VISIBLE else View.GONE
        binding.layoutError.visibility = if (error) View.VISIBLE else View.GONE
    }

    private fun updateHeader() {
        applyTimelineToolbar()
        if (binding.viewPager.currentItem > 0) {
            binding.toolbar.logo = null
            supportActionBar?.setTitle(R.string.shared_items)
            supportActionBar?.subtitle = null
            return
        }
        val conversation = viewModel.conversation.value ?: return
        val count = viewModel.allMessages.value?.size ?: 0

        val prefs = getSharedPreferences("settings", 0)
        val hideParticipant = prefs.getBoolean("hide_participant_name", false)

        val title = if (hideParticipant) "Conversation" else {
            val archivedTitle = conversation.title.ifEmpty { conversation.threadName.ifEmpty { "Conversation" } }
            if (isInstagramArchive) archivedTitle else archivedTitle.replace(Regex("_\\d+$"), "").replace("_", " ")
        }
        binding.toolbar.logo = if (hideParticipant) null else chrome.avatar(title)
        supportActionBar?.title = title
        supportActionBar?.subtitle = if (chrome.showsSubtitle)
            resources.getQuantityString(R.plurals.archived_message_count, count, count) else null
    }

    private fun applyTheme() {
        val theme = ThemeHelper.getTheme(this)
        ThemeHelper.applyStatusBar(window, theme)

        // Toolbar + AppBar
        binding.toolbar.setBackgroundColor(ThemeHelper.toolbarBg(theme))

        // Root background
        binding.root.setBackgroundColor(ThemeHelper.bg(theme))
        binding.layoutLoading.setBackgroundColor(ThemeHelper.bg(theme))
        binding.layoutWelcome.setBackgroundColor(ThemeHelper.bg(theme))

        val sharedChrome = sharedItemsChrome()
        val ink = sharedChrome.title
        binding.tabLayout.setBackgroundColor(sharedChrome.header)
        binding.tabLayout.setTabTextColors(sharedChrome.subtitle, ink)
        if (isInstagramArchive) binding.tvInstagramWarning.setTextColor(chrome.subtitle)
        binding.tabLayout.setSelectedTabIndicatorColor(ink)
    }

    private fun applyTimelineToolbar() {
        if (binding.viewPager.currentItem == 0) {
            chrome.toolbar(this, binding.toolbar)
            binding.appBarLayout.setBackgroundColor(chrome.header)
        } else {
            val shared = sharedItemsChrome()
            shared.toolbar(this, binding.toolbar, timeline = false)
            binding.appBarLayout.setBackgroundColor(shared.header)
        }
        binding.appBarLayout.elevation = 0f
    }

    private fun sharedItemsChrome() = if (isInstagramArchive) chrome else ChatChrome(this, ChatPlatform.MESSENGER)

    private fun chooseArchiveOwner() {
        val participants = viewModel.conversation.value?.participants.orEmpty().map { it.name }.filter { it.isNotBlank() }
        if (participants.isEmpty()) return
        val owner = viewModel.archiveOwner.value.orEmpty().ifBlank { if (isInstagramArchive) "" else participants.first() }
        AlertDialog.Builder(this).setTitle(if (isInstagramArchive) R.string.instagram_choose_owner else R.string.whatsapp_owner_title)
            .setSingleChoiceItems(participants.toTypedArray(), participants.indexOf(owner)) { dialog, index ->
                val chosen = participants[index]
                archiveFile?.let { owners.edit().putString(it, chosen).apply() }
                viewModel.setArchiveOwner(chosen)
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main_menu, menu)
        if (!chrome.isMessenger || binding.viewPager.currentItem == 0) chrome.addCallDecorations(menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        val timeline = binding.viewPager.currentItem == 0 && viewModel.loadingState.value == LoadingState.SUCCESS
        menu.setGroupVisible(R.id.chatDecorations, timeline)
        menu.findItem(R.id.action_instagram_media).isVisible = isInstagramArchive && timeline
        if (isInstagramArchive) menu.findItem(R.id.action_messenger_owner).setTitle(R.string.instagram_choose_owner)
        for (action in listOf(R.id.action_chat_search, R.id.action_shared_items, R.id.action_jump_date, R.id.action_stats, R.id.action_messenger_owner)) {
            menu.findItem(action)?.let {
                it.isVisible = timeline
                if (timeline && timelinePlatform ==
                    ChatPlatform.MESSENGER) {
                    it.icon?.mutate()?.setTint(ContextCompat.getColor(this, R.color.stitch_msg_blue))
                }
            }
        }
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            android.R.id.home -> { onBackPressedDispatcher.onBackPressed(); true }
            R.id.action_chat_search -> {
                (supportFragmentManager.findFragmentByTag("f0") as? AllMessagesFragment)?.focusSearch()
                true
            }
            R.id.action_shared_items -> { binding.viewPager.setCurrentItem(1, false); true }
            R.id.action_jump_date -> { showDatePicker(); true }
            R.id.action_stats -> { StatsDialogFragment().show(supportFragmentManager, "stats"); true }
            R.id.action_messenger_owner -> { chooseArchiveOwner(); true }
            R.id.action_instagram_media -> { chooseInstagramMediaFolder(); true }
            R.id.action_settings -> { startActivity(Intent(this, SettingsActivity::class.java)); true }
            else -> super.onOptionsItemSelected(item)
        }
    }

    internal fun showDatePicker() {
        val timestamps = viewModel.allMessages.value.orEmpty().map(Message::effectiveTimestamp)
        showArchiveDatePicker(this, timestamps, viewModel::performJump)
    }
}
