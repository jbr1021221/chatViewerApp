package com.messengerviewer

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.messengerviewer.databinding.ActivityFolderPickerBinding
import java.io.File

class InAppFolderPickerActivity : AppCompatActivity() {

    companion object {
        const val RESULT_FOLDER_PATH = "folder_path"
        const val REQUEST_CODE = 9001
        private const val PERM_REQUEST = 1001
    }

    private lateinit var binding: ActivityFolderPickerBinding
    private lateinit var adapter: FolderItemAdapter
    private var currentDir: File = Environment.getExternalStorageDirectory()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityFolderPickerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        adapter = FolderItemAdapter(::onItemClick)
        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter

        binding.btnSelectThisFolder.setOnClickListener {
            val resultIntent = Intent().apply {
                putExtra(RESULT_FOLDER_PATH, currentDir.absolutePath)
            }
            setResult(Activity.RESULT_OK, resultIntent)
            finish()
        }

        if (hasStoragePermission()) {
            navigateTo(currentDir)
        } else {
            requestStoragePermission()
        }
    }

    private fun navigateTo(dir: File) {
        currentDir = dir
        supportActionBar?.title = dir.name
        binding.tvCurrentPath.text = dir.absolutePath
        binding.btnSelectThisFolder.text = "Select '${dir.name}'"

        val items = mutableListOf<FolderItem>()

        if (dir.parentFile != null) {
            items.add(FolderItem(".. (Up)", dir.parentFile!!, isParent = true))
        }

        val fileList = dir.listFiles() ?: emptyArray()

        // Also find .txt files via MediaStore — visible even when File API can't see them
        val txtFilesFromMediaStore = findTxtFilesInDir(dir.absolutePath)

        val allFiles = fileList.toMutableList()
        txtFilesFromMediaStore.forEach { txtFile ->
            if (allFiles.none { it.absolutePath == txtFile.absolutePath }) {
                allFiles.add(txtFile)
            }
        }

        allFiles
            .sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
            .forEach { file ->
                when {
                    file.isDirectory && !file.name.startsWith(".") ->
                        items.add(FolderItem(file.name, file, isDirectory = true))
                    file.name.lowercase().endsWith(".txt") ->
                        items.add(FolderItem(file.name, file, isDirectory = false))
                    file.name.lowercase().endsWith(".opus") ||
                    file.name.lowercase().endsWith(".mp3") ->
                        items.add(FolderItem(file.name, file, isDirectory = false))
                    file.name.lowercase().endsWith(".jpg") ||
                    file.name.lowercase().endsWith(".png") ->
                        items.add(FolderItem(file.name, file, isDirectory = false))
                }
            }

        adapter.submitList(items)

        val txtCount = allFiles.count { it.name.lowercase().endsWith(".txt") }
        val opusCount = allFiles.count { it.name.lowercase().endsWith(".opus") }
        binding.tvHint.text = when {
            txtCount > 0 && opusCount > 0 ->
                "✓ Found $txtCount chat file(s) and $opusCount voice message(s)\n" +
                "Tap 'Select' to use this folder"
            txtCount > 0 ->
                "✓ Found $txtCount chat file(s) — tap Select"
            opusCount > 0 ->
                "Found $opusCount voice files but no .txt chat file here.\n" +
                "The .txt and .opus must be in the SAME folder."
            else ->
                "No chat files here — browse into a subfolder"
        }
        binding.tvHint.setTextColor(
            if (txtCount > 0) 0xFF25D366.toInt() else 0xFFCC4444.toInt()
        )
    }

    private fun findTxtFilesInDir(dirPath: String): List<File> {
        val results = mutableListOf<File>()
        try {
            val uri = android.provider.MediaStore.Files.getContentUri("external")
            val projection = arrayOf(android.provider.MediaStore.Files.FileColumns.DATA)
            val selection = "${android.provider.MediaStore.Files.FileColumns.DATA} LIKE ? " +
                            "AND ${android.provider.MediaStore.Files.FileColumns.DATA} NOT LIKE ?"
            val selArgs = arrayOf("$dirPath/%.txt", "$dirPath/%/%.txt")
            contentResolver.query(uri, projection, selection, selArgs, null)?.use { cursor ->
                val dataCol = cursor.getColumnIndexOrThrow(
                    android.provider.MediaStore.Files.FileColumns.DATA)
                while (cursor.moveToNext()) {
                    val path = cursor.getString(dataCol) ?: continue
                    val file = File(path)
                    if (file.exists()) results.add(file)
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("FolderPicker", "MediaStore txt search failed: ${e.message}")
        }
        return results
    }

    private fun onItemClick(item: FolderItem) {
        if (item.isDirectory || item.isParent) {
            navigateTo(item.file)
        }
    }

    private fun hasStoragePermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(this,
                Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun requestStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Storage Access Required")
                .setMessage(
                    "To read WhatsApp export files (.txt), this app needs " +
                    "full storage access.\n\n" +
                    "On the next screen:\n" +
                    "1. Find 'MessengerViewer' in the list\n" +
                    "2. Enable 'Allow access to manage all files'\n" +
                    "3. Come back to the app"
                )
                .setPositiveButton("Open Settings") { _, _ ->
                    try {
                        val intent = Intent(
                            android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:${packageName}")
                        )
                        @Suppress("DEPRECATION")
                        startActivityForResult(intent, PERM_REQUEST)
                    } catch (e: Exception) {
                        val intent = Intent(
                            android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION
                        )
                        @Suppress("DEPRECATION")
                        startActivityForResult(intent, PERM_REQUEST)
                    }
                }
                .setNegativeButton("Cancel") { _, _ -> finish() }
                .show()
        } else {
            ActivityCompat.requestPermissions(this, arrayOf(
                Manifest.permission.READ_EXTERNAL_STORAGE
            ), PERM_REQUEST)
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == PERM_REQUEST) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                Environment.isExternalStorageManager()) {
                navigateTo(currentDir)
            } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                navigateTo(currentDir)
            } else {
                Toast.makeText(this,
                    "Permission not granted. Cannot read .txt files.",
                    Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == PERM_REQUEST) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                navigateTo(currentDir)
            } else {
                Toast.makeText(this,
                    "Storage permission required to browse files",
                    Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        if (currentDir != Environment.getExternalStorageDirectory() &&
            currentDir.parentFile != null) {
            navigateTo(currentDir.parentFile!!)
            return true
        }
        finish()
        return true
    }
}

data class FolderItem(
    val name: String,
    val file: File,
    val isDirectory: Boolean = false,
    val isParent: Boolean = false
)

class FolderItemAdapter(
    private val onClick: (FolderItem) -> Unit
) : androidx.recyclerview.widget.ListAdapter<FolderItem,
    FolderItemAdapter.VH>(FolderDiffCB()) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_folder_entry, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.bind(getItem(position), onClick)
    }

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        private val tvName: TextView = view.findViewById(R.id.tvFileName)
        private val imgIcon: android.widget.ImageView = view.findViewById(R.id.imgFileIcon)

        fun bind(item: FolderItem, onClick: (FolderItem) -> Unit) {
            tvName.text = item.name
            imgIcon.setImageResource(when {
                item.isParent -> R.drawable.ic_folder_up
                item.isDirectory -> R.drawable.ic_folder
                item.name.lowercase().endsWith(".txt") -> R.drawable.ic_whatsapp
                item.name.lowercase().endsWith(".opus") ||
                item.name.lowercase().endsWith(".mp3") -> R.drawable.ic_voice_message
                item.name.lowercase().endsWith(".jpg") ||
                item.name.lowercase().endsWith(".png") -> R.drawable.ic_photo
                item.name.lowercase().endsWith(".mp4") ||
                item.name.lowercase().endsWith(".mov") -> R.drawable.ic_video
                else -> R.drawable.ic_document
            })
            itemView.setOnClickListener { if (item.isDirectory || item.isParent) onClick(item) }
            itemView.alpha = if (item.isDirectory || item.isParent) 1.0f else 0.55f
        }
    }

    class FolderDiffCB : androidx.recyclerview.widget.DiffUtil.ItemCallback<FolderItem>() {
        override fun areItemsTheSame(a: FolderItem, b: FolderItem) =
            a.file.absolutePath == b.file.absolutePath
        override fun areContentsTheSame(a: FolderItem, b: FolderItem) = a == b
    }
}
