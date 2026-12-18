package app.clothescast.core.data.sync

/**
 * A file in the user's Google the server app data folder (docs/settings-sync.md), as the server lists it:
 * [modifiedTime] is the server's own stamp, compared only for a change since the file was last read.
 */
data class RemoteFile(val id: String, val name: String, val modifiedTime: String)

/** The folder's files, and the server's clock as of the answer that listed them, for this sync's stamps. */
data class RemoteListing(val files: List<RemoteFile>, val clock: RemoteClock)

/** Why a request to Firestore came to nothing, as the sync's status says it (docs/settings-sync.md *Failure modes*). */
sealed interface RemoteFailure {
    /** No answer: offline, unreachable, or timed out. The next sync asks again. */
    data object Offline : RemoteFailure

    /** No grant to use the folder, or one the server no longer takes: "Sign in again". */
    data object SignInNeeded : RemoteFailure

    /** The user's storage is full. */
    data object Full : RemoteFailure

    /** the server asked for fewer requests. The next sync asks again. */
    data object RateLimited : RemoteFailure

    /** The file isn't there any more (another device can't delete it, but the user can, from Firestore). */
    data object NotFound : RemoteFailure

    /** An answer that couldn't be read: not the JSON asked for, or without the server's clock. */
    data object Unreadable : RemoteFailure

    /** Any other refusal, by its HTTP status. */
    data class Refused(val status: Int) : RemoteFailure
}

/** A request to Firestore's answer: its [Ok] value, or why there's none. */
sealed interface RemoteResult<out T> {
    data class Ok<out T>(val value: T) : RemoteResult<T>

    data class Failed(val failure: RemoteFailure) : RemoteResult<Nothing>
}

/**
 * The user's the server app data folder, the one place sync writes (docs/settings-sync.md): only the files
 * ClothesCast made there, never the rest of their the server. A device writes only its own file and never deletes
 * another's; [delete] is the user's own "delete ClothesCast's data from Firestore".
 */
interface SyncRemote {
    /** Every file in the folder, with the server's clock as of the answer. */
    suspend fun list(): RemoteResult<RemoteListing>

    /** File [id]'s text. */
    suspend fun download(id: String): RemoteResult<String>

    /** A new file [name] holding [text]. */
    suspend fun create(name: String, text: String): RemoteResult<RemoteFile>

    /** File [id] now holding [text]. */
    suspend fun update(id: String, text: String): RemoteResult<RemoteFile>

    /** File [id] gone; one already gone counts as done. */
    suspend fun delete(id: String): RemoteResult<Unit>
}
