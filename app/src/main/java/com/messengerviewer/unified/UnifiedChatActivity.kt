package com.messengerviewer.unified

import com.messengerviewer.measureFirstLoad
import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import com.messengerviewer.ChatChrome
import com.messengerviewer.ChatStylePreference
import com.messengerviewer.R
import com.messengerviewer.databinding.ActivityUnifiedChatBinding

class UnifiedChatActivity : AppCompatActivity() {

    private val chrome by lazy {
        ChatChrome(this, ChatStylePreference.read(this).forSource(ChatPlatform.MESSENGER))
    }
    private lateinit var binding: ActivityUnifiedChatBinding
    private val viewModel: UnifiedChatViewModel by viewModels()
    private var chatFragment: UnifiedChatFragment? = null
    private var currentProfileId: String = ""
    private var lastLoadedProfile: PersonProfile? = null
    private val editProfile = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK && result.data?.getBooleanExtra(EditPersonActivity.EXTRA_FORCE_RELOAD, false) == true) {
            loadCurrentProfile(force = true)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityUnifiedChatBinding.inflate(layoutInflater)
        setContentView(binding.root)
        measureFirstLoad(viewModel.loadingState, UnifiedLoadingState.SUCCESS)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        chrome.toolbar(this, binding.toolbar)
        currentProfileId = intent.getStringExtra(EXTRA_PROFILE_ID) ?: run { finish(); return }

        if (savedInstanceState == null) {
            chatFragment = UnifiedChatFragment()
            supportFragmentManager.beginTransaction()
                .replace(R.id.fragmentContainer, chatFragment!!)
                .commit()
        } else {
            chatFragment = supportFragmentManager
                .findFragmentById(R.id.fragmentContainer) as? UnifiedChatFragment
        }

        loadCurrentProfile()
    }

    override fun onResume() {
        super.onResume()
        if (currentProfileId.isNotEmpty()) loadCurrentProfile()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        chrome.addCallDecorations(menu)
        menu.add(Menu.NONE, MENU_SEARCH, Menu.NONE, "Search")
            .setIcon(R.drawable.ic_archive_search)
            .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        menu.add(Menu.NONE, MENU_EDIT, Menu.NONE, "Edit sources")
            .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        menu.add(Menu.NONE, MENU_DATE, Menu.NONE, "Jump to date").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        menu.add(Menu.NONE, MENU_SHARED, Menu.NONE, "Shared items").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        menu.add(Menu.NONE, MENU_STARRED, Menu.NONE, "Starred").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            android.R.id.home -> { finish(); true }
            MENU_SEARCH -> { chatFragment?.toggleSearch(); true }
            MENU_EDIT -> { editSources(); true }
            MENU_DATE -> { chatFragment?.showDates(); true }
            MENU_SHARED -> { chatFragment?.showShared(); true }
            MENU_STARRED -> { chatFragment?.showStarred(); true }
            else -> super.onOptionsItemSelected(item)
        }
    }

    internal fun editSources(sourceId: String? = null) {
        editProfile.launch(Intent(this, EditPersonActivity::class.java).apply {
            putExtra(EditPersonActivity.EXTRA_PROFILE_ID, currentProfileId)
            if (sourceId != null) putExtra(EditPersonActivity.EXTRA_RELINK_SOURCE, sourceId)
        })
    }

    private fun loadCurrentProfile(force: Boolean = false) {
        val profile = PersonProfileStore.getAll(this).find { it.id == currentProfileId }
            ?: run { finish(); return }
        binding.toolbar.logo = chrome.avatar(profile.displayName)
        supportActionBar?.title = profile.displayName
        supportActionBar?.subtitle = if (chrome.showsSubtitle) getString(R.string.person_unified_timeline) else null

        if (force || profile != lastLoadedProfile) {
            lastLoadedProfile = profile
            if (force || viewModel.currentProfile.value != profile) viewModel.loadProfile(this, profile)
        }
    }

    companion object {
        const val EXTRA_PROFILE_ID = "extra_profile_id"
        private const val MENU_SEARCH = 1
        private const val MENU_EDIT = 2
        private const val MENU_DATE = 3
        private const val MENU_SHARED = 4
        private const val MENU_STARRED = 5
    }
}
