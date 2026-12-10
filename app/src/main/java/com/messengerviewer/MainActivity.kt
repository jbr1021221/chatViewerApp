package com.messengerviewer

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.tabs.TabLayoutMediator
import com.messengerviewer.databinding.ActivityMainBinding
import java.util.Calendar

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var displayedChatStyle: ChatStylePreference
    private val viewModel: ConversationViewModel by viewModels()

    private val folderPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        uri?.let {
            contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            viewModel.loadFromFolder(this, it)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        displayedChatStyle = ChatStylePreference.read(this)

        setupViewPager()
        observeViewModel()
        applyTheme()

        binding.btnSelectFolder.setOnClickListener { folderPickerLauncher.launch(null) }
        binding.btnTryAgain.setOnClickListener { folderPickerLauncher.launch(null) }

        // Launched from ConversationListActivity — load specific file directly
        val fileUriStr = intent.getStringExtra("file_uri")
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
            viewModel.loadConversation(this, Uri.parse(fileUriStr), Uri.parse(folderUriStr))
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
    }

    private fun setupViewPager() {
        val adapter = ConversationPagerAdapter(this)
        binding.viewPager.adapter = adapter
        val tabLabels = listOf("All", "Voice", "Video", "Images", "Links", "Starred")

        TabLayoutMediator(binding.tabLayout, binding.viewPager) { tab, position ->
            tab.text = tabLabels[position]
        }.attach()
    }

    private fun observeViewModel() {
        viewModel.loadingState.observe(this) { state ->
            when (state) {
                LoadingState.IDLE -> showLayout(welcome = true)
                LoadingState.LOADING -> showLayout(loading = true)
                LoadingState.SUCCESS -> { showLayout(content = true); updateHeader() }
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
        binding.tabLayout.visibility = if (content) View.VISIBLE else View.GONE
        binding.viewPager.visibility = if (content) View.VISIBLE else View.GONE
        binding.layoutError.visibility = if (error) View.VISIBLE else View.GONE
    }

    private fun updateHeader() {
        val conversation = viewModel.conversation.value ?: return
        val count = viewModel.allMessages.value?.size ?: 0

        val prefs = getSharedPreferences("settings", 0)
        val hideParticipant = prefs.getBoolean("hide_participant_name", false)

        val title = if (hideParticipant) "Conversation" else {
            conversation.title.ifEmpty { conversation.threadName.ifEmpty { "Conversation" } }
                .replace(Regex("_\\d+$"), "").replace("_", " ")
        }
        supportActionBar?.title = title
        supportActionBar?.subtitle = "$count messages • ${conversation.participants.size} participants"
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
            Color.parseColor("#B3FFFFFF"), // Unselected: 70% white
            Color.WHITE                      // Selected: pure white
        )
        binding.tabLayout.setSelectedTabIndicatorColor(ThemeHelper.tabIndicator(theme))
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main_menu, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_open_folder -> { folderPickerLauncher.launch(null); true }
            R.id.action_jump_date -> { showDatePicker(); true }
            R.id.action_stats -> { StatsDialogFragment().show(supportFragmentManager, "stats"); true }
            R.id.action_settings -> { startActivity(Intent(this, SettingsActivity::class.java)); true }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun showDatePicker() {
        val allMsg = viewModel.allMessages.value ?: return
        if (allMsg.isEmpty()) return

        val calendar = Calendar.getInstance()
        // Default to the last message date
        calendar.timeInMillis = allMsg.last().effectiveTimestamp

        val minTs = allMsg.first().effectiveTimestamp
        val maxTs = allMsg.last().effectiveTimestamp

        val dialog = android.app.DatePickerDialog(
            this,
            { _, year, month, day ->
                val selected = Calendar.getInstance().apply {
                    set(year, month, day, 0, 0, 0)
                }
                viewModel.performJump(selected.timeInMillis)
            },
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH),
            calendar.get(Calendar.DAY_OF_MONTH)
        )
        
        dialog.datePicker.minDate = minTs
        dialog.datePicker.maxDate = maxTs
        dialog.show()
    }
}