package app.clothescast.sync

import android.content.Context
import app.clothescast.diag.DiagLog
import app.clothescast.core.data.sync.SyncState
import app.clothescast.core.data.sync.SyncStateFile
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * What settings sync keeps on this device (docs/settings-sync.md *Android backup*): whether it's on, this
 * install's id, and its [SyncState], in [dir] under the app's no-backup folder, which neither Auto Backup
 * nor device-to-device transfer carries to another device (a device restored from this one would otherwise
 * write as it). Turning sync off keeps the state, so turning it back on resumes rather than joins again.
 *
 * Read and written on [io]. A write lands whole or not at all (a temporary file moved into place); a disk
 * failure throws its IOException to the caller, which says sync couldn't run.
 */
internal class SettingsSyncLocal(
    private val dir: File,
    private val warn: (String) -> Unit,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    /** Whether off-device sync is enabled on this device (on by default once signed in). */
    suspend fun isOn(): Boolean = withContext(io) { !File(dir, OFF).exists() }

    /** Keeps the switch; an IOException where it couldn't be. */
    suspend fun setOn(on: Boolean): Unit = withContext(io) {
        if (on) {
            if (!dir.isDirectory && !dir.mkdirs()) throw IOException("sync dir not created")
            val file = File(dir, OFF)
            if (!file.delete() && file.exists()) throw IOException("sync off marker not cleared")
        } else {
            write(OFF, "off")
        }
    }

    /** This install's id, made once and kept: its document in Firestore is named for it. */
    suspend fun device(): String = withContext(io) {
        read(DEVICE)?.trim()?.takeIf { it.isNotEmpty() } ?: UUID.randomUUID().toString().also { write(DEVICE, it) }
    }

    /**
     * What was kept from the last sync for [uid], persisted atomically with [uid] in one file so
     * a crash or storage failure can never pair a new account's UID with another account's ledger.
     * Nothing kept, a different UID, or a broken file starts afresh ([SyncState.EMPTY]).
     */
    suspend fun stateFor(uid: String): SyncState = withContext(io) {
        val raw = read(STATE) ?: return@withContext SyncState.EMPTY
        val nl = raw.indexOf('\n')
        if (nl <= 0 || raw.startsWith("{")) return@withContext SyncState.EMPTY
        val storedUid = raw.substring(0, nl).trim()
        if (storedUid != uid) return@withContext SyncState.EMPTY
        SyncStateFile.decode(raw.substring(nl + 1), warn) ?: SyncState.EMPTY
    }

    /** Atomically persists [uid] and [state] together in one file. */
    suspend fun saveState(uid: String, state: SyncState): Unit = withContext(io) {
        write(STATE, "$uid\n${SyncStateFile.encode(state)}")
    }

    /** Clears the sync ledger (on account deletion). */
    suspend fun clearState(): Unit = withContext(io) {
        File(dir, STATE).delete()
    }

    private fun read(name: String): String? = try {
        File(dir, name).readText()
    } catch (e: FileNotFoundException) {
        // Not made yet: the first sync. Expected, so noted in passing, by which file alone.
        DiagLog.d(TAG, "Nothing kept yet (%s)", name)
        null
    }

    private fun write(name: String, text: String) {
        dir.mkdirs()
        val tmp = File(dir, "$name.tmp")
        tmp.writeText(text)
        Files.move(tmp.toPath(), File(dir, name).toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    companion object {
        private const val OFF = "off"
        private const val DEVICE = "device"
        private const val STATE = "state.json"
        private const val TAG = "SettingsSync"

        fun of(context: Context): SettingsSyncLocal =
            SettingsSyncLocal(File(context.applicationContext.noBackupFilesDir, "settings-sync"), warn = { DiagLog.w(TAG, "%s", it) })
    }
}
