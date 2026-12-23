package com.messengerviewer

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.PopupMenu
import com.messengerviewer.instagram.InstagramArchiveHeader
import androidx.core.content.ContextCompat
import com.messengerviewer.unified.ChatPlatform
import com.messengerviewer.instagram.INSTAGRAM_CHAT_OWNERS
import com.messengerviewer.instagram.instagramDisplayTitle
import com.messengerviewer.instagram.instagramThreadKey
import com.messengerviewer.instagram.instagramLatestByParticipant
import com.messengerviewer.instagram.resolveInstagramChatOwner
import com.messengerviewer.instagram.openInstagramArchiveLink
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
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

internal inline fun Menu.updateItemIfPresent(itemId: Int, update: MenuItem.() -> Unit) {
    findItem(itemId)?.update()
}

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var displayedChatStyle: ChatStylePreference
    private val viewModel: ConversationViewModel by viewModels()
    private var archiveFile: String? = null
    private var instagramHeader: InstagramArchiveHeader? = null
    internal val instagramUsername by lazy { intent.getStringExtra(EXTRA_INSTAGRAM_USERNAME) }
    private var instagramOwnerDialog: AlertDialog? = null
    internal val isInstagramArchive by lazy { intent.getBooleanExtra(EXTRA_INSTAGRAM_ARCHIVE, false) }
    internal val timelinePlatform get() = if (isInstagramArchive) ChatPlatform.INSTAGRAM
        else displayedChatStyle.forSource(ChatPlatform.MESSENGER)
    private val chrome by lazy { ChatChrome(this, timelinePlatform) }
    private val owners by lazy {
        getSharedPreferences(if (isInstagramArchive) INSTAGRAM_CHAT_OWNERS else "messenger_chat_owners", MODE_PRIVATE)
    }
    private val folders by lazy { ArchiveFolders(this) }
    private val instagramMediaPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { media ->
        val thread = intent.getStringExtra("folder_uri")?.let(Uri::parse)
        if (media != null && thread != null) {
            com.messengerviewer.imports.ImportChoice.ask(this, media, getString(R.string.import_source_media)) { folder ->
                folders.linkInstagramMedia(thread, folder)
                loadInstagramChat(thread)
                recreate()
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

        if (!isInstagramArchive) setupViewPager()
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
        binding.viewPager.adapter = ConversationPagerAdapter(this, includeReels = isInstagramArchive)
        binding.viewPager.isUserInputEnabled = false
        val labels = listOf(R.string.shared_voice, R.string.shared_videos, R.string.shared_images,
            R.string.shared_links, R.string.shared_starred)
        val sharedLabels = if (isInstagramArchive) labels + R.string.instagram_reels else labels
        sharedLabels.forEach { binding.tabLayout.addTab(binding.tabLayout.newTab().setText(it)) }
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
                LoadingState.SUCCESS -> {
                    if (isInstagramArchive) showInstagramConversation() else showLoadedConversation()
                }
                LoadingState.ERROR -> showLayout(error = true)
                null -> {}
            }
        }
        viewModel.errorMessage.observe(this) { binding.tvError.text = it }
    }

    private fun showLoadedConversation() {
        showLayout(content = true)
        updateHeader()
        invalidateOptionsMenu()
    }

    private fun showInstagramConversation() {
        val participants = participantNames()
        val owner = resolveInstagramChatOwner(
            participants,
            archiveFile?.let { owners.getString(it, null) },
            intent.getStringExtra(EXTRA_INSTAGRAM_INFERRED_OWNER)
        )
        if (owner == null && participants.isNotEmpty()) {
            showLayout(loading = true)
            chooseInstagramOwner(participants, required = true)
            return
        }
        viewModel.setArchiveOwner(owner.orEmpty())
        if (binding.viewPager.adapter == null) setupViewPager()
        showLoadedConversation()
    }

    override fun onDestroy() {
        instagramOwnerDialog?.dismiss()
        super.onDestroy()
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
            instagramHeader?.visibility = View.GONE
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
            if (isInstagramArchive) {
                instagramDisplayTitle(archivedTitle, participantNames(), viewModel.archiveOwner.value, archivedTitle)
            } else archivedTitle.replace(Regex("_\\d+$"), "").replace("_", " ")
        }
        if (isInstagramArchive) {
            val header = instagramHeader ?: InstagramArchiveHeader(this, false, chrome.title, chrome.subtitle)
                .also { instagramHeader = it }
            val subtitle = instagramUsername.takeUnless { hideParticipant }
                ?: resources.getQuantityString(R.plurals.archived_message_count, count, count)
            binding.toolbar.setOnClickListener(null)
            header.show(binding.toolbar, title, subtitle, ::showInstagramDetails)
            return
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

    private fun participantNames(): List<String> =
        viewModel.conversation.value?.participants.orEmpty().map { it.name }.filter { it.isNotBlank() }

    private fun chooseInstagramOwner(participants: List<String>, required: Boolean) {
        if (instagramOwnerDialog?.isShowing == true || isFinishing) return
        val latest = instagramLatestByParticipant(participants, viewModel.allMessages.value.orEmpty())
        val labels = participants.map { participant ->
            val latestMessage = latest[participant]
            val preview = latestMessage?.textContent.orEmpty().lineSequence().map(String::trim)
                .firstOrNull(String::isNotEmpty)?.let { line ->
                    val end = line.offsetByCodePoints(0, minOf(80, line.codePointCount(0, line.length)))
                    if (end == line.length) line else line.substring(0, end) + "…"
                } ?: getString(when {
                    latestMessage == null -> R.string.chat_empty_archive
                    latestMessage.hasMedia() -> R.string.instagram_owner_media_preview
                    else -> R.string.instagram_owner_no_text
                })
            val start = participant.length + 1
            SpannableString("$participant\n$preview").apply {
                setSpan(RelativeSizeSpan(.85f), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(ForegroundColorSpan(chrome.subtitle), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }.toTypedArray()
        val selected = participants.indexOf(viewModel.archiveOwner.value.orEmpty())
        instagramOwnerDialog = AlertDialog.Builder(this)
            .setTitle(R.string.instagram_choose_owner)
            .setSingleChoiceItems(labels, selected) { dialog, index ->
                val chosen = participants[index]
                archiveFile?.let { owners.edit().putString(it, chosen).apply() }
                viewModel.setArchiveOwner(chosen)
                dialog.dismiss()
                if (required) showInstagramConversation() else updateHeader()
            }
            .setNegativeButton(android.R.string.cancel) { _, _ -> if (required) finish() }
            .setOnCancelListener { if (required) finish() }
            .show()
    }

    private fun chooseArchiveOwner() {
        val participants = participantNames()
        if (participants.isEmpty()) return
        if (isInstagramArchive) {
            chooseInstagramOwner(participants, required = false)
            return
        }
        val owner = viewModel.archiveOwner.value.orEmpty().ifBlank { participants.first() }
        AlertDialog.Builder(this).setTitle(R.string.whatsapp_owner_title)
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
        if (isInstagramArchive && binding.viewPager.currentItem == 0) return false
        populateConversationMenu(menu)
        return true
    }

    private fun showInstagramDetails(anchor: View) {
        PopupMenu(anchor.context, anchor).apply {
            populateConversationMenu(menu)
            prepareConversationMenu(menu)
            setOnMenuItemClickListener(::onOptionsItemSelected)
        }.show()
    }

    private fun populateConversationMenu(menu: Menu) {
        menuInflater.inflate(R.menu.main_menu, menu)
        if (isInstagramArchive) {
            for (entry in instagramMediaEntries()) {
                menu.add(Menu.NONE, entry.id, Menu.NONE, entry.label).apply {
                    setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
                    isVisible = false
                }
            }
        }
        if (!chrome.isMessenger || binding.viewPager.currentItem == 0) chrome.addCallDecorations(menu)
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        prepareConversationMenu(menu)
        return super.onPrepareOptionsMenu(menu)
    }

    private fun prepareConversationMenu(menu: Menu) {
        val timeline = binding.viewPager.currentItem == 0 && viewModel.loadingState.value == LoadingState.SUCCESS &&
            (!isInstagramArchive || binding.viewPager.adapter != null)
        menu.setGroupVisible(R.id.chatDecorations, timeline)
        menu.updateItemIfPresent(R.id.action_instagram_media) {
            isVisible = isInstagramArchive && timeline
        }
        if (isInstagramArchive) menu.updateItemIfPresent(R.id.action_messenger_owner) {
            setTitle(R.string.instagram_choose_owner)
        }
        for (action in listOf(R.id.action_chat_search, R.id.action_shared_items, R.id.action_jump_date, R.id.action_stats, R.id.action_messenger_owner)) {
            menu.findItem(action)?.let {
                it.isVisible = timeline
                if (timeline && timelinePlatform ==
                    ChatPlatform.MESSENGER) {
                    it.icon?.mutate()?.setTint(ContextCompat.getColor(this, R.color.stitch_msg_blue))
                }
            }
        }
        if (isInstagramArchive) {
            for (entry in instagramMediaEntries()) {
                menu.findItem(entry.id)?.apply {
                    isVisible = timeline && entry.count > 0
                    title = getString(R.string.instagram_reel_count, getString(entry.label), entry.count)
                }
            }
        }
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
            R.id.action_instagram_reels -> openInstagramMediaPage(6)
            R.id.action_instagram_images -> openInstagramMediaPage(3)
            R.id.action_instagram_videos -> openInstagramMediaPage(2)
            R.id.action_instagram_audio -> openInstagramMediaPage(1)
            else -> super.onOptionsItemSelected(item)
        }
    }

    private data class InstagramMediaEntry(val id: Int, val label: Int, val count: Int)

    private fun instagramMediaEntries(): List<InstagramMediaEntry> = with(viewModel.instagramSharedMedia) {
        listOf(
            InstagramMediaEntry(R.id.action_instagram_reels, R.string.instagram_reels, reels),
            InstagramMediaEntry(R.id.action_instagram_images, R.string.instagram_reel_images, images),
            InstagramMediaEntry(R.id.action_instagram_videos, R.string.instagram_reel_videos, videos),
            InstagramMediaEntry(R.id.action_instagram_audio, R.string.instagram_reel_audio, audio)
        )
    }

    private fun openInstagramMediaPage(position: Int): Boolean {
        binding.viewPager.setCurrentItem(position, false)
        return true
    }

    internal fun showInstagramMessage(message: Message) {
        binding.viewPager.setCurrentItem(0, false)
        viewModel.jumpToInstagramMessage(message)
    }

    internal fun showInstagramReel(message: Message) {
        val link = message.shareLink
        if (com.messengerviewer.instagram.ReelPlayerActivity.canPlay(link)) {
            com.messengerviewer.instagram.ReelPlayerActivity.open(this, message,
                viewModel.instagramSharedMedia.pages(null, newestFirst = true))
        } else if ((binding.viewPager.adapter?.itemCount ?: 0) > 6) {
            viewModel.requestInstagramReel(message)
            binding.viewPager.setCurrentItem(6, false)
        } else {
            message.shareLink?.let { openInstagramArchiveLink(it) }
        }
    }

    internal fun showDatePicker() {
        val timestamps = viewModel.allMessages.value.orEmpty().map(Message::effectiveTimestamp)
        showArchiveDatePicker(this, timestamps, viewModel::performJump)
    }
}
