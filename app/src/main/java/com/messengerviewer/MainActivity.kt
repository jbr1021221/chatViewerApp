package com.messengerviewer

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import kotlin.math.roundToInt
import android.net.Uri
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.messengerviewer.unified.ChatPlatform
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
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
    private var avatarInitial = ""
    private var avatarDrawable: BitmapDrawable? = null
    private val owners by lazy { getSharedPreferences("messenger_chat_owners", MODE_PRIVATE) }

    private val folderPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        uri?.let {
            contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            archiveFile = null
            viewModel.setArchiveOwner("")
            viewModel.loadFromFolder(this, it)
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

        binding.btnSelectFolder.setOnClickListener { folderPickerLauncher.launch(null) }
        binding.btnTryAgain.setOnClickListener { folderPickerLauncher.launch(null) }

        // Launched from ConversationListActivity — load specific file directly
        val fileUriStr = intent.getStringExtra("file_uri")
        archiveFile = fileUriStr
        val folderUriStr = intent.getStringExtra("folder_uri")
        val displayName = intent.getStringExtra("display_name")

        if (fileUriStr != null && folderUriStr != null) {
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
        if (ChatStylePreference.read(this) != displayedChatStyle) recreate()
        else updateHeader()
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
            conversation.title.ifEmpty { conversation.threadName.ifEmpty { "Conversation" } }
                .replace(Regex("_\\d+$"), "").replace("_", " ")
        }
        val messenger = displayedChatStyle.forSource(ChatPlatform.MESSENGER) == ChatPlatform.MESSENGER
        binding.toolbar.logo = if (messenger && !hideParticipant) archiveAvatar(title) else null
        supportActionBar?.title = title
        supportActionBar?.subtitle = if (messenger) null
            else resources.getQuantityString(R.plurals.archived_message_count, count, count)
    }

    private fun archiveAvatar(title: String): BitmapDrawable {
        val initial = title.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?"
        avatarDrawable?.takeIf { avatarInitial == initial }?.let { return it }
        val size = (32 * resources.displayMetrics.density).roundToInt()
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val center = size / 2f
        paint.color = ContextCompat.getColor(this, R.color.stitch_msg_blue)
        canvas.drawCircle(center, center, center, paint)
        paint.color = Color.WHITE
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.DEFAULT_BOLD
        paint.textSize = size * 0.43f
        canvas.drawText(initial, center, center - (paint.ascent() + paint.descent()) / 2f, paint)
        return BitmapDrawable(resources, bitmap).also {
            avatarInitial = initial
            avatarDrawable = it
        }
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

        // Tab layout
        binding.tabLayout.setBackgroundColor(ThemeHelper.toolbarBg(theme))
        binding.tabLayout.setTabTextColors(
            ThemeHelper.textSecondary(theme),
            ThemeHelper.primary(theme)
        )
        binding.tabLayout.setSelectedTabIndicatorColor(ThemeHelper.tabIndicator(theme))
    }

    private fun applyTimelineToolbar() {
        val messenger = binding.viewPager.currentItem == 0 &&
            displayedChatStyle.forSource(ChatPlatform.MESSENGER) ==
            ChatPlatform.MESSENGER
        val fill = ContextCompat.getColor(this, if (messenger) R.color.stitch_msg_background else R.color.stitch_surface)
        val foreground = ContextCompat.getColor(this, if (messenger) R.color.stitch_msg_text else R.color.stitch_on_surface)
        val accent = ContextCompat.getColor(this, if (messenger) R.color.stitch_msg_blue else R.color.stitch_on_surface)
        binding.toolbar.setBackgroundColor(fill)
        binding.appBarLayout.setBackgroundColor(fill)
        binding.appBarLayout.elevation = 0f
        binding.toolbar.setTitleTextColor(foreground)
        binding.toolbar.navigationIcon?.mutate()?.setTint(accent)
        window.statusBarColor = fill
    }

    private fun chooseArchiveOwner() {
        val participants = viewModel.conversation.value?.participants.orEmpty().map { it.name }.filter { it.isNotBlank() }
        if (participants.isEmpty()) return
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
        menuInflater.inflate(R.menu.main_menu, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        val timeline = binding.viewPager.currentItem == 0 && viewModel.loadingState.value == LoadingState.SUCCESS
        for (action in listOf(R.id.action_chat_search, R.id.action_shared_items, R.id.action_jump_date, R.id.action_stats, R.id.action_messenger_owner)) {
            menu.findItem(action)?.let {
                it.isVisible = timeline
                if (timeline && displayedChatStyle.forSource(ChatPlatform.MESSENGER) ==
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
            R.id.action_open_folder -> { folderPickerLauncher.launch(null); true }
            R.id.action_jump_date -> { showDatePicker(); true }
            R.id.action_stats -> { StatsDialogFragment().show(supportFragmentManager, "stats"); true }
            R.id.action_messenger_owner -> { chooseArchiveOwner(); true }
            R.id.action_settings -> { startActivity(Intent(this, SettingsActivity::class.java)); true }
            else -> super.onOptionsItemSelected(item)
        }
    }

    internal fun showDatePicker() {
        val timestamps = viewModel.allMessages.value.orEmpty().map(Message::effectiveTimestamp)
        showArchiveDatePicker(this, timestamps, viewModel::performJump)
    }
}
