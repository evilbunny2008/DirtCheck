package com.odiousapps.dirtcheck

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.documentfile.provider.DocumentFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Backups of everything you've set up: profiles and their targets, probe settings and your
 * own library plants (only those not already in the built-in library/plants.json). A backup is one JSON file. Automatic backups go to a folder you choose
 * (through Android's folder picker, so no storage permission is needed), one file per day,
 * keeping the newest [KEEP].
 */
object Backup {

    const val FORMAT = 1
    const val KEEP = 30
    private const val PREFIX = "dirtcheck-"
    private const val MIME = "application/json"

    class InvalidBackup(message: String) : Exception(message)

    class Contents(
        val created: String,
        val config: ProbeConfig,
        val profiles: MutableList<Profile>,
        val activeProfile: Int,
        val autoRefreshSeconds: Int,
        val plants: JSONArray,
    ) {
        val plantCount get() = plants.length()
    }

    // ---- The file format ----

    fun toJson(c: Contents): JSONObject = JSONObject()
        .put("app", "DirtCheck")
        .put("format", FORMAT)
        .put("created", c.created)
        .put("config", c.config.toJson())
        .put("profiles", JSONArray().apply { c.profiles.forEach { put(it.toJson()) } })
        .put("activeProfile", c.activeProfile)
        .put("autoRefresh", c.autoRefreshSeconds)
        .put("plants", c.plants)

    /** Reads and checks a whole backup, so a restore never stops half way. */
    fun parse(text: String): Contents {
        val o = try {
            JSONObject(text)
        } catch (e: Exception) {
            throw InvalidBackup("This isn't a DirtCheck backup (not JSON)")
        }
        if (o.optString("app") != "DirtCheck") throw InvalidBackup("This isn't a DirtCheck backup")
        val format = o.optInt("format", 0)
        if (format > FORMAT) throw InvalidBackup("This backup is from a newer version of DirtCheck. Update the app first.")
        try {
            val config = ProbeConfig.fromJson(o.getJSONObject("config"))
            val a = o.getJSONArray("profiles")
            val profiles = MutableList(a.length()) { Profile.fromJson(a.getJSONObject(it)) }
            if (profiles.isEmpty()) throw InvalidBackup("The backup has no profiles")
            val plants = o.optJSONArray("plants") ?: JSONArray()
            CustomPlants.parseAll(plants.toString())   // throws with the plant's name if one is bad
            return Contents(
                created = o.optString("created"),
                config = config,
                profiles = profiles,
                activeProfile = o.optInt("activeProfile", 0).coerceIn(0, profiles.size - 1),
                autoRefreshSeconds = o.optInt("autoRefresh", 0),
                plants = plants,
            )
        } catch (e: InvalidBackup) {
            throw e
        } catch (e: CustomPlants.InvalidPlant) {
            throw InvalidBackup("A plant in the backup is invalid: ${e.message}")
        } catch (e: Exception) {
            throw InvalidBackup("The backup is damaged: ${e.message}")
        }
    }

    // ---- Reading and applying this app's settings ----

    fun current(context: Context): Contents {
        val store = Store(context)
        return Contents(
            created = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.ROOT).format(Date()),
            config = store.config,
            profiles = store.profiles,
            activeProfile = store.activeProfile,
            autoRefreshSeconds = store.autoRefreshSeconds,
            plants = CustomPlants.forBackup(context),
        )
    }

    fun restore(context: Context, c: Contents) {
        val store = Store(context)
        CustomPlants.replaceAll(context, c.plants)
        store.config = c.config
        store.profiles = c.profiles
        store.activeProfile = c.activeProfile
        store.autoRefreshSeconds = c.autoRefreshSeconds
    }

    // ---- The backup folder ----

    /** The chosen folder, or null if none is chosen or Android no longer lets us use it. */
    fun folder(context: Context): DocumentFile? {
        val uri = Store(context).backupFolder?.let(Uri::parse) ?: return null
        val granted = context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission }
        if (!granted) return null
        return DocumentFile.fromTreeUri(context, uri)?.takeIf { it.isDirectory && it.canWrite() }
    }

    /** Remembers a folder from the picker, letting go of the old one. */
    fun setFolder(context: Context, uri: Uri) {
        val store = Store(context)
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        context.contentResolver.takePersistableUriPermission(uri, flags)
        store.backupFolder?.let(Uri::parse)?.takeIf { it != uri }?.let { old ->
            runCatching { context.contentResolver.releasePersistableUriPermission(old, flags) }
        }
        store.backupFolder = uri.toString()
        store.lastBackupError = null
    }

    fun folderName(context: Context): String? {
        val uri = Store(context).backupFolder?.let(Uri::parse) ?: return null
        if (uri.authority == "com.android.externalstorage.documents") {
            // The tree id reads like "primary:Download/DirtCheck" for the phone's own storage.
            val id = runCatching { android.provider.DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
            if (id != null) return id.substringAfter(':').ifEmpty { "Internal storage" }
        }
        return folder(context)?.name ?: uri.lastPathSegment
    }

    /**
     * Writes a backup into the folder: today's file, or a one-off file when [name] is given.
     * Returns the file name. Throws IOException with a message for the user.
     */
    fun writeToFolder(context: Context, name: String? = null): String {
        val dir = folder(context)
            ?: throw IOException(if (Store(context).backupFolder == null) "No backup folder chosen"
            else "DirtCheck can no longer write to the backup folder. Choose it again.")
        val text = toJson(current(context)).toString(2)
        val fileName = name ?: (PREFIX + SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date()) + ".json")
        val file = dir.findFile(fileName) ?: dir.createFile(MIME, fileName)
            ?: throw IOException("Couldn't create $fileName in the backup folder")
        val out = runCatching { context.contentResolver.openOutputStream(file.uri, "wt") }.getOrNull()
            ?: context.contentResolver.openOutputStream(file.uri, "w")
            ?: throw IOException("Couldn't write $fileName")
        out.use { it.write(text.toByteArray()) }
        prune(dir)
        return file.name ?: fileName
    }

    /** Backups in the folder, newest first. */
    fun list(context: Context): List<DocumentFile> =
        folder(context)?.listFiles().orEmpty()
            .filter { it.isFile && it.name.orEmpty().let { n -> n.startsWith(PREFIX) && n.endsWith(".json") } }
            .sortedByDescending { it.lastModified() }

    fun read(context: Context, uri: Uri): Contents {
        val text = context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }
            ?: throw IOException("Couldn't open the file")
        return parse(text)
    }

    /** A copy of the current settings, made before a restore replaces them. */
    fun safetyCopy(context: Context): String? = runCatching {
        writeToFolder(context, PREFIX + "before-restore-" +
            SimpleDateFormat("yyyy-MM-dd-HHmmss", Locale.ROOT).format(Date()) + ".json")
    }.getOrNull()

    private fun prune(dir: DocumentFile) {
        dir.listFiles()
            .filter { it.isFile && it.name.orEmpty().let { n -> n.startsWith(PREFIX) && n.endsWith(".json") } }
            .sortedByDescending { it.lastModified() }
            .drop(KEEP)
            .forEach { runCatching { it.delete() } }
    }

    fun describe(context: Context, file: DocumentFile): String {
        val when_ = SimpleDateFormat("d MMM yyyy, h:mm a", Locale.getDefault()).format(Date(file.lastModified()))
        return if (file.name.orEmpty().contains("before-restore")) "$when_ (before a restore)" else when_
    }
}

/**
 * Runs a backup a few seconds after a change, so a burst of edits makes one write. The
 * pending change is remembered on disk ([Store.backupDirty]) and picked up the next time the
 * app starts if the app was closed first.
 */
object AutoBackup {

    private const val DELAY_SECONDS = 5L
    private val executor = Executors.newSingleThreadScheduledExecutor()
    private var pending: ScheduledFuture<*>? = null

    fun changed(context: Context) {
        val app = context.applicationContext
        val store = Store(app)
        store.backupDirty = true
        if (store.autoBackup) schedule(app, DELAY_SECONDS)
    }

    /** Called when the app starts, for changes made while it wasn't running (e.g. over adb). */
    fun catchUp(context: Context) {
        val store = Store(context)
        if (store.autoBackup && store.backupDirty) schedule(context.applicationContext, 1)
    }

    @Synchronized
    private fun schedule(app: Context, delay: Long) {
        pending?.cancel(false)
        pending = executor.schedule({ runAuto(app) }, delay, TimeUnit.SECONDS)
    }

    private fun runAuto(app: Context) {
        val store = Store(app)
        if (!store.autoBackup || !store.backupDirty) return
        val hadError = store.lastBackupError != null
        try {
            store.backupDirty = false
            Backup.writeToFolder(app)
            store.lastBackupTime = System.currentTimeMillis()
            store.lastBackupError = null
        } catch (e: Exception) {
            store.backupDirty = true
            val msg = e.message ?: e.javaClass.simpleName
            store.lastBackupError = msg
            // Say so once, not after every change; the Backups screen keeps showing it.
            if (!hadError) Handler(Looper.getMainLooper()).post {
                Toast.makeText(app, "Automatic backup failed: $msg", Toast.LENGTH_LONG).show()
            }
        }
    }

    /** A backup now, on the background thread. [done] runs on the main thread with an
     *  error message, or null on success. */
    fun now(context: Context, done: (String?) -> Unit) {
        val app = context.applicationContext
        executor.execute {
            val store = Store(app)
            val error = try {
                Backup.writeToFolder(app)
                store.backupDirty = false
                store.lastBackupTime = System.currentTimeMillis()
                store.lastBackupError = null
                null
            } catch (e: Exception) {
                (e.message ?: e.javaClass.simpleName).also { store.lastBackupError = it }
            }
            Handler(Looper.getMainLooper()).post { done(error) }
        }
    }

    /** Runs [work] on the backup thread, so it never overlaps a backup, then [done] on the
     *  main thread. */
    fun <T> run(work: () -> T, done: (Result<T>) -> Unit) {
        executor.execute {
            val r = runCatching(work)
            Handler(Looper.getMainLooper()).post { done(r) }
        }
    }
}
