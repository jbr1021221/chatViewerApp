package com.messengerviewer.unified

import android.content.Intent
import android.net.Uri
import com.messengerviewer.imports.ImportChoice
import com.messengerviewer.library.LibraryPickerActivity
import android.os.Bundle
import android.view.ContextThemeWrapper
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.gson.Gson
import com.messengerviewer.R
import com.messengerviewer.databinding.ActivityPersonSourcesBinding
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.text.DateFormat
import java.util.Date
import java.util.UUID

abstract class PersonSourcesActivity : AppCompatActivity() {
    private lateinit var binding: ActivityPersonSourcesBinding
    private lateinit var profile: PersonProfile
    private val sources = mutableListOf<UnifiedSource>()
    private val details = mutableMapOf<String, Pair<String, UnifiedSourceSummary?>>()
    private val inFlight = mutableSetOf<String>()
    private val summaryWorkers = Semaphore(3)
    private var pendingSourceId: String? = null
    private var pendingPlatform: ChatPlatform? = null
    private var extraFolder = false
    private var refreshedSameExport = false
    private val gson = Gson()
    private val date = DateFormat.getDateInstance(DateFormat.MEDIUM)

    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument(), ::offerExport)
    private val pickInstagram = registerForActivityResult(ActivityResultContracts.OpenDocumentTree(), ::offerExport)

    private fun offerExport(picked: Uri?) {
        val id = pendingSourceId
        val platform = pendingPlatform
        pendingSourceId = null
        pendingPlatform = null
        if (picked == null || platform == null) return
        ImportChoice.ask(this, picked, getString(R.string.import_source_unified)) { acceptExport(it, id, platform) }
    }

    private val pickZip = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { zips ->
        val id = pendingSourceId
        val platform = pendingPlatform
        pendingSourceId = null
        pendingPlatform = null
        if (zips.isEmpty() || platform == null) return@registerForActivityResult
        when (platform) {
            ChatPlatform.INSTAGRAM -> ImportChoice.importZipInstagramThread(this, zips) {
                acceptExport(it, id, platform)
            }
            else -> ImportChoice.importZipExport(this, zips,
                if (platform == ChatPlatform.MESSENGER) ".json" else ".txt") { export, folder ->
                acceptExport(export, id, platform, folder)
            }
        }
    }

    /** Chats ticked in the library become sources; the account's own name is used as "you". */
    private val pickFromLibrary = registerForActivityResult(LibraryPickerActivity.Pick()) { picked ->
        val unknownOwner = mutableListOf<UnifiedSource>()
        picked.filter { pick -> sources.none { it.exportUri == pick.chat.exportUri } }.forEach { pick ->
            val source = UnifiedSource(
                id = UUID.randomUUID().toString(),
                platform = pick.chat.platform,
                exportUri = pick.chat.exportUri,
                label = defaultLabel(pick.chat.platform),
                chatFolderUri = pick.chat.chatFolderUri,
                myName = pick.owner?.takeIf { owner -> pick.chat.participants.any { it.equals(owner, ignoreCase = true) } }
            )
            replace(source)
            if (source.myName == null) unknownOwner += source
        }
        // Ask "which participant is you" only where the library could not tell.
        unknownOwner.forEach(::chooseMe)
    }

    private fun launchZip(platform: ChatPlatform, id: String?) {
        pendingSourceId = id
        pendingPlatform = platform
        try {
            pickZip.launch(ImportChoice.ZIP_TYPES)
        } catch (_: android.content.ActivityNotFoundException) {
            pendingSourceId = null
            pendingPlatform = null
            Toast.makeText(this, R.string.folder_picker_unavailable, Toast.LENGTH_LONG).show()
        }
    }

    private fun acceptExport(uri: Uri, id: String?, platform: ChatPlatform, chatFolder: Uri? = null) {
        val old = sources.firstOrNull { it.id == id }
        val picked = old?.copy(exportUri = uri.toString()) ?: UnifiedSource(
            id = UUID.randomUUID().toString(),
            platform = platform,
            exportUri = uri.toString(),
            label = defaultLabel(platform)
        )
        // An export unpacked from a ZIP brings its own folder, so its media is found without asking.
        val source = if (chatFolder != null) picked.copy(chatFolderUri = chatFolder.toString()) else picked
        refreshedSameExport = refreshedSameExport || old?.exportUri == source.exportUri
        details.remove(source.id)
        replace(source)
        if (old == null) chooseMe(source)
    }

    private val pickFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { picked ->
        val sourceId = pendingSourceId
        val media = extraFolder
        pendingSourceId = null
        if (picked == null || sources.none { it.id == sourceId }) return@registerForActivityResult
        ImportChoice.ask(this, picked, getString(R.string.import_source_unified)) { uri ->
            val source = sources.firstOrNull { it.id == sourceId } ?: return@ask
            replace(if (media) source.copy(mediaFolderUri = uri.toString())
                else source.copy(chatFolderUri = uri.toString()))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val profileId = intent.getStringExtra(EditPersonActivity.EXTRA_PROFILE_ID)
        profile = savedInstanceState?.getString("draft")?.let { gson.fromJson(it, PersonProfile::class.java) }
            ?: if (profileId == null) PersonProfile(displayName = "", sources = emptyList())
            else PersonProfileStore.getAll(this).firstOrNull { it.id == profileId } ?: run { finish(); return }
        sources.addAll(profile.sources.orEmpty())
        pendingSourceId = savedInstanceState?.getString("pendingId")
        pendingPlatform = savedInstanceState?.getString("pendingPlatform")?.let(ChatPlatform::valueOf)
        extraFolder = savedInstanceState?.getBoolean("extraFolder") ?: false
        refreshedSameExport = savedInstanceState?.getBoolean("refreshExport") ?: false
        binding = ActivityPersonSourcesBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = if (profileId == null) "New person" else "Edit person"
        binding.personName.setText(profile.displayName)
        binding.removeDuplicates.isChecked = profile.removeDuplicates
        binding.removeDuplicates.setOnCheckedChangeListener { _, _ -> render() }
        binding.useDisplayName.isChecked = profile.useDisplayNameForReceived
        binding.addSource.setOnClickListener {
            pickFromLibrary.launch(LibraryPickerActivity.Pick.Request(
                binding.personName.text.toString().trim(), sources.map { it.exportUri }))
        }
        binding.addFromFile.setOnClickListener {
            val platforms = listOf(ChatPlatform.MESSENGER, ChatPlatform.WHATSAPP, ChatPlatform.INSTAGRAM)
            MaterialAlertDialogBuilder(this).setTitle(R.string.person_add_from_file)
                .setItems(arrayOf("Messenger JSON", "WhatsApp TXT", getString(R.string.instagram_archive_source))) { _, which ->
                    selectExport(platforms[which])
                }.show()
        }
        binding.save.setOnClickListener {
            val next = draft()
            when {
                next.displayName.isBlank() -> binding.personName.error = "Enter a display name"
                sources.isEmpty() -> toast("Add at least one source")
                PersonProfileStore.save(this, next) -> {
                    setResult(RESULT_OK, Intent().putExtra(EditPersonActivity.EXTRA_FORCE_RELOAD, refreshedSameExport))
                    finish()
                }
                else -> toast("Could not save profile")
            }
        }
        binding.deletePerson.isVisible = profileId != null
        binding.deletePerson.setOnClickListener {
            MaterialAlertDialogBuilder(this).setTitle("Delete profile?")
                .setMessage("This removes the saved profile. Your exports stay on the device.")
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton("Delete") { _, _ ->
                    PersonProfileStore.delete(this, profile.id)
                    setResult(RESULT_OK)
                    finish()
                }.show()
        }
        render()
        if (savedInstanceState == null) {
            val relinkId = intent.getStringExtra(EditPersonActivity.EXTRA_RELINK_SOURCE)
            sources.firstOrNull { it.id == relinkId }?.let { selectExport(it.platform, it.id) }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (::binding.isInitialized) outState.putString("draft", gson.toJson(draft()))
        outState.putString("pendingId", pendingSourceId)
        outState.putString("pendingPlatform", pendingPlatform?.name)
        outState.putBoolean("extraFolder", extraFolder)
        outState.putBoolean("refreshExport", refreshedSameExport)
        super.onSaveInstanceState(outState)
    }

    override fun onSupportNavigateUp(): Boolean { finish(); return true }

    private fun draft() = profile.copy(displayName = binding.personName.text.toString().trim(),
        sources = sources.toList(), removeDuplicates = binding.removeDuplicates.isChecked,
        useDisplayNameForReceived = binding.useDisplayName.isChecked)

    private fun selectExport(platform: ChatPlatform, id: String? = null) {
        if (platform == ChatPlatform.INSTAGRAM) {
            MaterialAlertDialogBuilder(this).setTitle(R.string.instagram_select_conversation)
                .setMessage(R.string.instagram_select_conversation_detail)
                .setNegativeButton(android.R.string.cancel, null)
                .setNeutralButton(R.string.import_source_zip) { _, _ -> launchZip(platform, id) }
                .setPositiveButton(R.string.choose_archive_folder) { _, _ ->
                    pendingSourceId = id
                    pendingPlatform = platform
                    val previous = sources.firstOrNull { it.id == id }?.exportUri?.let(Uri::parse)
                    try {
                        pickInstagram.launch(previous)
                    } catch (_: android.content.ActivityNotFoundException) {
                        pendingSourceId = null
                        pendingPlatform = null
                        Toast.makeText(this, R.string.folder_picker_unavailable, Toast.LENGTH_LONG).show()
                    }
                }.show()
        } else {
            ImportChoice.chooseSource(this, R.string.import_source_file, {
                pendingSourceId = id
                pendingPlatform = platform
                val type = if (platform == ChatPlatform.MESSENGER) "application/json" else "text/plain"
                pickFile.launch(arrayOf(type, "application/octet-stream"))
            }) { launchZip(platform, id) }
        }
    }

    private fun selectFolder(source: UnifiedSource, extra: Boolean) {
        pendingSourceId = source.id
        extraFolder = extra
        pickFolder.launch(null)
    }

    private fun defaultLabel(platform: ChatPlatform): String {
        val used = sources.mapTo(mutableSetOf()) { it.label }
        val platformCount = sources.count { it.platform == platform }
        val number = generateSequence(platformCount + 1) { it + 1 }
            .first { "${platform.sourceName} $it" !in used }
        return "${platform.sourceName} $number"
    }

    private fun replace(source: UnifiedSource) {
        val index = sources.indexOfFirst { it.id == source.id }
        if (index >= 0) sources[index] = source else sources.add(source)
        render()
    }

    private suspend fun readDetails(source: UnifiedSource): Pair<String, UnifiedSourceSummary?> =
        summaryWorkers.withPermit { withContext(Dispatchers.IO) {
            val name = com.messengerviewer.library.LibraryIndex.titleFor(this@PersonSourcesActivity, source.exportUri)
                ?: friendlyName(sourceDisplayName(source))
            val summary = try { inspectSource(source) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { null }
            name to summary
        } }

    /** A file name made readable: no "WhatsApp Chat with", extensions or trailing ids. */
    private fun friendlyName(raw: String): String = raw
        .removePrefix("WhatsApp Chat with ").removeSuffix(".txt").removeSuffix(".json")
        .replace(Regex("_\\d{4,}$"), "").replace('_', ' ').trim().ifEmpty { raw }

    private fun render() {
        binding.sourceRows.removeAllViews()
        binding.noChats.isVisible = sources.isEmpty()
        val count = java.text.NumberFormat.getIntegerInstance()
        for (source in sources) {
            val description = details[source.id]
            val info = description?.second
            val status = when {
                description == null -> getString(R.string.person_reading)
                info == null -> getString(R.string.person_unavailable)
                info.first != null && info.last != null -> getString(R.string.person_messages_dates,
                    count.format(info.count), displayDate(info.first), displayDate(info.last))
                else -> getString(R.string.person_messages, count.format(info.count))
            }
            val row = MaterialButton(ContextThemeWrapper(this, R.style.ArchiveSecondary)).apply {
                val unreadable = info?.unreadableParts?.takeIf { it > 0 }?.let { count ->
                    resources.getQuantityString(R.plurals.instagram_unreadable_parts, count, count)
                }
                val who = listOfNotNull(source.label, source.myName?.let { getString(R.string.person_row_you, it) })
                    .joinToString(" · ")
                text = listOfNotNull(description?.first ?: source.label, who, status, unreadable).joinToString("\n")
                isAllCaps = false
                gravity = android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL
                setIconResource(source.platform.sourceIcon)
                setOnClickListener { sourceActions(source) }
            }
            binding.sourceRows.addView(row, LinearLayout.LayoutParams(-1, -2))
            val request = "${source.id}:${source.exportUri}"
            if (description == null && inFlight.add(request)) lifecycleScope.launch {
                val result = readDetails(source)
                inFlight.remove(request)
                if (sources.any { it.id == source.id && it.exportUri == source.exportUri }) {
                    details[source.id] = result
                    render()
                }
            }
        }
        val overlaps = buildList {
            for (i in sources.indices) for (j in 0 until i) {
                val first = details[sources[j].id]?.second ?: continue
                val second = details[sources[i].id]?.second ?: continue
                val start = maxOf(first.first ?: continue, second.first ?: continue)
                val end = minOf(first.last ?: continue, second.last ?: continue)
                if (start <= end) add("${sources[j].label} and ${sources[i].label}\nThese sources overlap from ${displayDate(start)} to ${displayDate(end)}.")
            }
        }
        binding.overlap.isVisible = overlaps.isNotEmpty() && !binding.removeDuplicates.isChecked
        binding.overlap.setText(R.string.person_overlap)
    }

    private fun sourceActions(source: UnifiedSource) {
        val simple = linkedMapOf<String, () -> Unit>(
            getString(R.string.person_action_me) to { chooseMe(source) },
            getString(R.string.person_action_rename) to { editLabel(source) },
            getString(R.string.person_action_remove) to {
                sources.removeAll { it.id == source.id }
                details.remove(source.id)
                render()
            },
            getString(R.string.person_action_more) to { moreActions(source) }
        )
        MaterialAlertDialogBuilder(this).setTitle(details[source.id]?.first ?: source.label)
            .setItems(simple.keys.toTypedArray()) { _, index -> simple.values.elementAt(index).invoke() }.show()
    }

    private fun moreActions(source: UnifiedSource) {
        val actions = linkedMapOf<String, () -> Unit>(
            "Replace or relink export" to { selectExport(source.platform, source.id) },
            "Link media folder" to { selectFolder(source, true) },
            "Link chat folder" to { selectFolder(source, false) }
        )
        if (source.mediaFolderUri != null) actions["Unlink media folder"] = { replace(source.copy(mediaFolderUri = null)) }
        if (source.chatFolderUri != null) actions["Unlink chat folder"] = { replace(source.copy(chatFolderUri = null)) }
        MaterialAlertDialogBuilder(this).setTitle(source.label)
            .setItems(actions.keys.toTypedArray()) { _, index -> actions.values.elementAt(index).invoke() }.show()
    }

    private fun editLabel(source: UnifiedSource) {
        val input = EditText(this).apply { setSingleLine(); setText(source.label); selectAll() }
        val box = LinearLayout(this).apply {
            val padding = resources.getDimensionPixelSize(R.dimen.stitch_space_page_margin)
            setPadding(padding, 0, padding, 0)
            addView(input, LinearLayout.LayoutParams(-1, -2))
        }
        MaterialAlertDialogBuilder(this).setTitle("Source label").setView(box)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton("Save") { _, _ ->
                input.text.toString().trim().takeIf(String::isNotBlank)?.let { label ->
                    sources.firstOrNull { it.id == source.id }?.let { replace(it.copy(label = label)) }
                }
            }.show()
    }

    private fun chooseMe(source: UnifiedSource) = lifecycleScope.launch {
        val info = details[source.id] ?: readDetails(source)
        val current = sources.firstOrNull { it.id == source.id && it.exportUri == source.exportUri } ?: return@launch
        details[source.id] = info
        render()
        val participants = info.second?.participants.orEmpty()
        if (participants.isEmpty()) { toast("No participants could be read from this export"); return@launch }
        val default = if (source.platform == ChatPlatform.INSTAGRAM) getString(R.string.instagram_no_owner)
            else "Keep automatic alignment"
        val names = listOf(default) + participants
        MaterialAlertDialogBuilder(this@PersonSourcesActivity).setTitle("Which participant is you?")
            .setSingleChoiceItems(names.toTypedArray(), (participants.indexOf(current.myName) + 1)) { dialog, index ->
                replace(current.copy(myName = participants.getOrNull(index - 1)))
                dialog.dismiss()
            }.setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun displayDate(time: Long) = date.format(Date(time))
    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
}
