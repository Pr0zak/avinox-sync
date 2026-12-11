package io.github.pr0zak.avinoxsync.store

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import io.github.pr0zak.avinoxsync.AppLog
import io.github.pr0zak.avinoxsync.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Daily backup to a folder the user picked once (any folder Android's
 * picker offers: phone storage, SD card, a synced cloud folder). Each
 * backup is the Export zip ([Archive]) named zevosync-backup-<date>-<time>.zip;
 * the newest 10 are kept, older ones deleted. Skipped when nothing changed
 * since the last backup.
 */
object Backup {
    const val KEEP = 10
    private const val PREFIX = "zevosync-backup-"
    /** Only files with exactly these names are backups (listed, restored, pruned): never a user's own export. */
    private val NAME = Regex("""^(?:zevosync|avinox)-backup-\d{4}-\d{2}-\d{2}-\d{6}\.zip$""") // avinox-: before the rename
    private val OLD_NAME = Regex("""^avinox-rides-\d{4}-\d{2}-\d{2}-\d{4}\.zip$""") // app 0.12.x test builds
    private const val DAY_MS = 20 * 3_600_000L // "daily", with slack for the worker's timing
    private val lock = Mutex()

    data class Item(val name: String, val uri: Uri, val size: Long, val modified: Long)
    data class Result(val ok: Boolean, val message: String)

    /** Keeps read/write access to the picked folder across restarts. */
    fun setFolder(context: Context, tree: Uri?) {
        val prefs = Prefs(context)
        val old = prefs.backupFolder.takeIf { it.isNotEmpty() }
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        // Take the new folder first: if that fails, the old one keeps working.
        if (tree != null) context.contentResolver.takePersistableUriPermission(tree, flags)
        if (old != null && old != tree?.toString()) runCatching { context.contentResolver.releasePersistableUriPermission(Uri.parse(old), flags) }
        prefs.backupFolder = tree?.toString().orEmpty()
        prefs.backupFingerprint = "" // a new folder gets a backup on the next run
        prefs.lastBackupResult = ""
    }

    /** The folder's name as the picker shows it, or null when none is set or access was lost. */
    fun folderName(context: Context): String? {
        val tree = Prefs(context).backupFolder.takeIf { it.isNotEmpty() }?.let(Uri::parse) ?: return null
        return runCatching {
            val doc = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            context.contentResolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull()
    }

    /** From the sync worker: a backup when the last one is a day old (and something changed). */
    suspend fun daily(context: Context) {
        val prefs = Prefs(context)
        if (prefs.backupFolder.isEmpty()) return
        val age = System.currentTimeMillis() - prefs.lastBackupAt
        if (age in 0 until DAY_MS) return
        run(context, force = false)
    }

    /** Writes a backup now (unless nothing changed and not [force]), then deletes all but the newest [KEEP]. */
    suspend fun run(context: Context, force: Boolean): Result = withContext(Dispatchers.IO) {
        lock.withLock {
            val prefs = Prefs(context)
            val tree = prefs.backupFolder.takeIf { it.isNotEmpty() }?.let(Uri::parse)
                ?: return@withLock Result(false, "No backup folder chosen.")
            val store = LocalStore(context)
            val print = fingerprint(store, prefs)
            val haveOne = runCatching { children(context, tree).any { NAME.matches(it.name) || OLD_NAME.matches(it.name) } }.getOrDefault(false)
            if (!force && haveOne && print == prefs.backupFingerprint) {
                prefs.lastBackupAt = System.currentTimeMillis()
                return@withLock Result(true, "Nothing new since the last backup.").also { prefs.lastBackupResult = it.message }
            }
            val r = try {
                val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
                val name = PREFIX + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss")) + ".zip"
                // Built on the phone first, so the folder only ever gets a complete file to copy.
                val tmp = java.io.File(context.cacheDir, "backup.zip.tmp")
                val ex = try {
                    tmp.outputStream().use { Archive.export(context, it, gpx = true, store = store) }
                } catch (e: Throwable) {
                    tmp.delete(); throw e
                }
                val doc = DocumentsContract.createDocument(context.contentResolver, parent, "application/zip", name)
                    ?: run { tmp.delete(); throw IllegalStateException("the folder refused a new file") }
                try {
                    (context.contentResolver.openOutputStream(doc, "w") ?: throw IllegalStateException("the new file could not be opened"))
                        .use { out -> tmp.inputStream().use { it.copyTo(out) } }
                } catch (e: Throwable) {
                    runCatching { DocumentsContract.deleteDocument(context.contentResolver, doc) } // no half-written backup
                    throw e
                } finally {
                    tmp.delete()
                }
                val removed = prune(context, tree)
                prefs.backupFingerprint = print
                prefs.lastBackupAt = System.currentTimeMillis()
                Result(true, "Backed up ${ex.rides} rides" + if (removed > 0) "; $removed older backups removed." else ".")
            } catch (e: SecurityException) {
                Result(false, "Access to the backup folder was lost; choose it again.")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Result(false, "Backup failed (${e.javaClass.simpleName}).")
            }
            prefs.lastBackupResult = r.message
            AppLog.i("ZevoSync", "backup: ${r.message}")
            r
        }
    }

    /** Backups in the folder, newest first; null when the folder cannot be read. */
    suspend fun list(context: Context): List<Item>? = withContext(Dispatchers.IO) {
        val tree = Prefs(context).backupFolder.takeIf { it.isNotEmpty() }?.let(Uri::parse) ?: return@withContext emptyList()
        runCatching { backups(context, tree) }.getOrNull()
    }

    /** Adds the rides from one backup (nothing on the phone is deleted). */
    suspend fun restore(context: Context, item: Item): Archive.ImportResult = withContext(Dispatchers.IO) {
        lock.withLock {
            try {
                context.contentResolver.openInputStream(item.uri)?.use { Archive.import(context, it) }
                    ?: Archive.ImportResult(0, 0, 0, 0, null, "Could not read the backup.")
            } catch (e: SecurityException) {
                Archive.ImportResult(0, 0, 0, 0, null, "Access to the backup folder was lost.")
            } catch (e: java.io.IOException) {
                Archive.ImportResult(0, 0, 0, 0, null, "Could not read the backup.")
            }
        }
    }

    /** This app's backups in [tree], newest first (by the time in the name). */
    private fun backups(context: Context, tree: Uri): List<Item> =
        children(context, tree).filter { NAME.matches(it.name) || OLD_NAME.matches(it.name) }
            .sortedByDescending { it.name.removePrefix(PREFIX).removePrefix("avinox-backup-").removePrefix("avinox-rides-").removeSuffix(".zip").padEnd(17, '0') }

    private fun prune(context: Context, tree: Uri): Int {
        val old = backups(context, tree).drop(KEEP)
        return old.count { runCatching { DocumentsContract.deleteDocument(context.contentResolver, it.uri) }.getOrDefault(false) }
    }

    private fun children(context: Context, tree: Uri): List<Item> {
        val kids = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        val out = mutableListOf<Item>()
        context.contentResolver.query(kids, cols, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                if (c.getString(4) == DocumentsContract.Document.MIME_TYPE_DIR) continue
                out += Item(
                    c.getString(1) ?: continue,
                    DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)),
                    if (c.isNull(2)) -1 else c.getLong(2),
                    if (c.isNull(3)) 0 else c.getLong(3),
                )
            }
        }
        return out
    }

    /** Changes when a ride's file or the backed-up settings change. */
    private suspend fun fingerprint(store: LocalStore, prefs: Prefs): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update("v${Archive.VERSION};".toByteArray())
        for (r in store.db.rides().rides().sortedBy { it.id }) {
            md.update("${r.serial}:${r.rideId}:${r.rawSha256}:${store.rawFile(r.rawSha256).exists()};".toByteArray())
        }
        md.update(prefs.suspensionJson.toByteArray())
        md.update(prefs.hrMax.toString().toByteArray())
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
