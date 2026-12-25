package com.odiousapps.dirtcheck

import android.net.Uri
import android.os.Bundle
import android.view.MenuItem
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.switchmaterial.SwitchMaterial
import java.text.DateFormat
import java.util.Date

/** Choose the backup folder, turn automatic backups on or off, back up now, and restore. */
class BackupActivity : AppCompatActivity() {

    private lateinit var store: Store
    private lateinit var folderText: TextView
    private lateinit var chooseButton: MaterialButton
    private lateinit var autoSwitch: SwitchMaterial
    private lateinit var statusText: TextView
    private lateinit var nowButton: MaterialButton

    private val pickFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@registerForActivityResult
        try {
            Backup.setFolder(this, uri)
        } catch (e: Exception) {
            Toast.makeText(this, "Couldn't use that folder: ${e.message}", Toast.LENGTH_LONG).show()
            return@registerForActivityResult
        }
        if (!store.autoBackup) store.autoBackup = true
        backUpNow()
    }

    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) load(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        title = getString(R.string.backups)

        val form = vertical { setPadding(dp(16), dp(8), dp(16), dp(16)) }
        setContentWithToolbar(ScrollView(this).apply { addView(form) })
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        form.heading("Backup folder")
        folderText = TextView(this).also { form.addView(it) }
        chooseButton = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            setOnClickListener { pickFolder.launch(store.backupFolder?.let(Uri::parse)) }
        }
        form.addView(chooseButton)
        form.note("Android doesn't allow the top of Downloads itself, so make a folder inside it, " +
            "such as Download/DirtCheck. A folder that Syncthing or a similar app syncs keeps copies " +
            "off the phone too.")

        form.heading("Automatic backups")
        autoSwitch = SwitchMaterial(this).apply {
            setText(R.string.backup_auto)
            setOnCheckedChangeListener { _, on ->
                if (on == store.autoBackup) return@setOnCheckedChangeListener
                store.autoBackup = on
                if (on) {
                    store.backupDirty = true
                    AutoBackup.catchUp(this@BackupActivity)
                }
                render()
            }
        }
        form.addView(autoSwitch)
        form.note("Saves a backup a few seconds after you change a profile, probe settings or your own " +
            "plants, as dirtcheck-YYYY-MM-DD-HHMMSS.json. Old backups are never deleted, so clear " +
            "out the folder yourself when you want to.")
        statusText = TextView(this).apply { setPadding(0, dp(8), 0, 0) }
        form.addView(statusText)

        form.heading("Back up and restore")
        val row = horizontal()
        nowButton = MaterialButton(this).apply {
            setText(R.string.backup_now)
            setOnClickListener { backUpNow() }
        }
        row.addView(nowButton, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
        row.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            setText(R.string.restore)
            setOnClickListener { chooseBackup() }
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        form.addView(row)
        form.note("A backup holds your profiles and their targets, probe settings and calibration, " +
            "and your own library plants.")
        render()
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        val name = Backup.folderName(this)
        val usable = Backup.folder(this) != null
        folderText.text = when {
            name == null -> "No folder chosen"
            usable -> name
            else -> "$name (DirtCheck can no longer use this folder: choose it again)"
        }
        chooseButton.text = if (name == null) "Choose folder" else "Change folder"
        autoSwitch.isChecked = store.autoBackup
        autoSwitch.isEnabled = usable || store.autoBackup
        nowButton.isEnabled = usable

        val error = store.lastBackupError
        val last = store.lastBackupTime
        statusText.text = when {
            error != null -> "Last backup failed: $error"
            last > 0 -> "Last backup: " + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(last))
            else -> "No backups yet"
        }
        statusText.setTextColor(
            if (error != null) ContextCompat.getColor(this, R.color.status_high)
            else folderText.currentTextColor
        )
    }

    private fun backUpNow() {
        nowButton.isEnabled = false
        AutoBackup.now(this) { error ->
            if (isDestroyed) return@now
            Toast.makeText(this, error?.let { "Backup failed: $it" } ?: "Backed up", Toast.LENGTH_SHORT).show()
            render()
        }
    }

    private fun chooseBackup() {
        AutoBackup.run({ Backup.list(this) }) { result ->
            if (isDestroyed) return@run
            val files = result.getOrDefault(emptyList())
            val labels = files.map { Backup.describe(it) } + "Choose a file…"
            MaterialAlertDialogBuilder(this)
                .setTitle("Restore which backup?")
                .setItems(labels.toTypedArray()) { _, which ->
                    if (which < files.size) load(files[which].uri)
                    else pickFile.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }

    private fun load(uri: Uri) {
        AutoBackup.run({ Backup.read(this, uri) }) { result ->
            if (isDestroyed) return@run
            result.onSuccess { confirmRestore(it) }.onFailure {
                MaterialAlertDialogBuilder(this)
                    .setTitle("Can't restore this file")
                    .setMessage(it.message)
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
            }
        }
    }

    private fun confirmRestore(c: Backup.Contents) {
        val names = c.profiles.map { it.name }.sortedWith { a, b -> naturalCompare(a, b) }
        val message = buildString {
            if (c.created.isNotEmpty()) append("Made ${c.created.replace('T', ' ').take(16)}.\n\n")
            append("${names.size} profile${if (names.size == 1) "" else "s"}: ${names.joinToString(", ")}\n")
            append("${c.plantCount} of your own plant${if (c.plantCount == 1) "" else "s"}\n")
            append("Probe: ${c.config.baudRate} baud, address ${c.config.slaveAddress}\n\n")
            append("This replaces your current profiles, probe settings and your own plants.")
            if (Backup.folder(this@BackupActivity) != null) append(" A copy of them is saved to the backup folder first.")
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Restore this backup?")
            .setMessage(message)
            .setPositiveButton("Restore") { _, _ -> restore(c) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun restore(c: Backup.Contents) {
        AutoBackup.run({
            Backup.safetyCopy(this)
            Backup.restore(this, c)
        }) { result ->
            if (isDestroyed) return@run
            result.onSuccess {
                Toast.makeText(this, "Restored", Toast.LENGTH_SHORT).show()
                finish()
            }.onFailure {
                Toast.makeText(this, "Restore failed: ${it.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }
}
