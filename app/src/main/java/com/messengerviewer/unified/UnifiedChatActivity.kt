package com.messengerviewer.unified

import com.messengerviewer.measureFirstLoad
import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.messengerviewer.ChatChrome
import com.messengerviewer.ChatStylePreference
import com.messengerviewer.R
import com.messengerviewer.databinding.ActivityUnifiedChatBinding

class UnifiedChatActivity : AppCompatActivity() {

    private val displayedSkin = MutableLiveData<ChatPlatform>()
    internal val chatSkin: LiveData<ChatPlatform> get() = displayedSkin
    private var viewportPlatform: ChatPlatform? = null
    private var lastPreference: ChatStylePreference? = null
    private var chrome: ChatChrome? = null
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

        currentProfileId = intent.getStringExtra(EXTRA_PROFILE_ID) ?: run { finish(); return }
        if (savedInstanceState?.getString("chromeProfile") == currentProfileId) {
            viewportPlatform = ChatPlatform.entries.firstOrNull { it.name == savedInstanceState.getString("viewportPlatform") }
            lastPreference = ChatStylePreference.entries.firstOrNull { it.name == savedInstanceState.getString("chromePreference") }
        }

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
        viewModel.allMessages.observe(this) { updateAppearance() }
        viewModel.loadingState.observe(this) { updateAppearance() }
    }

    override fun onResume() {
        super.onResume()
        if (currentProfileId.isNotEmpty()) loadCurrentProfile()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("chromeProfile", currentProfileId)
        outState.putString("viewportPlatform", viewportPlatform?.name)
        outState.putString("chromePreference", lastPreference?.name)
        super.onSaveInstanceState(outState)
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        chrome?.addCallDecorations(menu)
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
        if (force || profile != lastLoadedProfile) {
            val previous = lastLoadedProfile
            val changedPerson = previous != null && previous.id != profile.id
            val viewportSourceRemoved = viewportPlatform != null &&
                profile.sources.orEmpty().none { it.platform == viewportPlatform }
            if (changedPerson || viewportSourceRemoved) {
                viewportPlatform = null
            }
            lastLoadedProfile = profile
            if (force || viewModel.currentProfile.value != profile) viewModel.loadProfile(this, profile)
        }
        updateAppearance()
    }

    internal fun updateViewportPlatform(platform: ChatPlatform? = null) {
        updateAppearance(platform)
    }

    private fun updateAppearance(visiblePlatform: ChatPlatform? = null) {
        val profile = lastLoadedProfile ?: return
        val sources = profile.sources.orEmpty()
        val messages = viewModel.allMessages.value.orEmpty()
        val preference = ChatStylePreference.read(this)
        if (lastPreference != null && lastPreference != preference) viewportPlatform = null
        lastPreference = preference
        val lock = when (val filter = viewModel.filter) {
            UnifiedFilter.All -> null
            is UnifiedFilter.Platform -> filter.platform
            is UnifiedFilter.Source -> sources.firstOrNull { it.id == filter.id }?.platform
        }
        // One look per chat: Auto no longer follows the platform scrolled into view.
        val skin = when {
            preference != ChatStylePreference.AUTO -> preference.forSource(ChatPlatform.MESSENGER)
            else -> lock ?: viewportPlatform ?: preference.unifiedPlatform(sources, messages)
        }
        // Auto with every platform shown: Unified's own plain header and search bar.
        val neutral = preference == ChatStylePreference.AUTO && lock == null
        val appearance = if (chrome?.skin != skin || chrome?.neutral != neutral) {
            ChatChrome(this, skin, neutral).also {
                it.toolbar(this, binding.toolbar)
                chrome = it
                displayedSkin.value = skin
                invalidateOptionsMenu()
            }
        } else checkNotNull(chrome)
        // A one-letter name is already its own initial: showing both would read "M M".
        val oneLetter = profile.displayName.count { it.isLetterOrDigit() } <= 1
        binding.toolbar.logo = if (oneLetter) null else appearance.avatar(profile.displayName)
        supportActionBar?.title = profile.displayName
        supportActionBar?.subtitle = when {
            appearance.isWhatsApp -> getString(R.string.unified_wa_subtitle,
                resources.getQuantityString(R.plurals.archived_message_count, messages.size, messages.size),
                resources.getQuantityString(R.plurals.unified_linked_source_count, sources.size, sources.size))
            appearance.showsSubtitle -> getString(R.string.person_unified_timeline)
            else -> null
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
