package app.clothescast.core.data.sync

import java.util.UUID
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

/**
 * The names of sync's files in the user's sync collection in Firestore (docs/settings-sync.md *One file per
 * device*): one per device, by its install id, and debug builds' apart from release builds' so a test build
 * never touches the user's real setup.
 */
object SyncFiles {
    fun nameOf(device: String, debug: Boolean): String = "${prefix(debug)}$device.json"

    /** Whether [name] is a device's file of this kind of build. */
    fun isPhoneFile(name: String, debug: Boolean): Boolean = name.startsWith(prefix(debug)) && name.endsWith(".json")

    private fun prefix(debug: Boolean) = if (debug) "debug-device-" else "device-"
}

/**
 * One store sync keeps in step with the other devices (docs/settings-sync.md): its entries by kind, read
 * and applied as the store does, and how it reads a value ([understood], [same], as [Sync.record] takes
 * them). Favorite settings are the first.
 */
interface SyncedStore {
    val kinds: List<String>

    /** The store's entries by kind; null when it can't be synced now (a newer build's file). */
    suspend fun entries(): Map<String, Map<String, String>>?

    /**
     * [merged] written only while the store still holds [expected], and [mark] with it in the same write;
     * false, with nothing written, if not.
     */
    suspend fun apply(expected: Map<String, Map<String, String>>, merged: Map<String, Map<String, String>>, mark: String): Boolean

    /** The [mark] of the last sync written to the store ([apply]); null before any. */
    suspend fun mark(): String?

    fun understood(kind: String, value: String): Boolean

    fun same(kind: String, a: String, b: String): Boolean
}

/**
 * What a device keeps between syncs, on the device only and never in its backups (docs/settings-sync.md
 * *Android backup*): its [ledger]; what it last read of each other device's file, by id ([read]), so a
 * file unchanged since isn't downloaded again; its own file's text as last uploaded ([uploaded]); and a
 * sync's merge kept before it wrote the store ([pending]), until that sync keeps its result.
 */
data class SyncState(
    val ledger: SyncLedger = SyncLedger.EMPTY,
    val read: Map<String, ReadFile> = emptyMap(),
    val uploaded: String? = null,
    val pending: Pending? = null,
    val joined: Boolean = false,
) {
    /** Another device's file as last read: the server's stamp on it then, and its text. */
    data class ReadFile(val modifiedTime: String, val text: String)

    /**
     * A sync's merged [ledger], kept before the store was written ([SyncRun]'s `keep`) with the [mark] the
     * store is written with. A sync stopped before keeping its result (the process gone, the state
     * unwritable) leaves it, and the next sync settles it by the store's own mark ([SyncedStore.mark]):
     * written, the merged ledger is what the store was last synced to; not, the ledger as it was. So a change
     * taken in from another device is never taken for one here, nor an edit here, a removal included, for one
     * taken in (Codex on #1151).
     */
    data class Pending(val mark: String, val ledger: SyncLedger)

    companion object {
        val EMPTY = SyncState()
    }
}

/** How a sync ended, as the sync's status says it (docs/settings-sync.md *What the user sees*). */
sealed interface SyncOutcome {
    /**
     * In step with every file read. [removed]: the ids each kind lost here to another device's removal.
     * [newerDevice]: a device on a newer ClothesCast wrote a file this build can't read ("Update ClothesCast to sync
     * with your other device"). [changed]: the kinds the store took changes in (the widget's pins follow
     * the settings).
     */
    data class Synced(
        val removed: Map<String, Set<String>>,
        val newerDevice: Boolean,
        val changed: Set<String> = emptySet(),
    ) : SyncOutcome

    /**
     * the server came to nothing. Where only the upload failed, the store is in step with every file read and
     * [removed] and [changed] say what it took in, as [Synced]'s do (Codex on #1151); the next sync sends
     * this device's file. Otherwise nothing here changed.
     */
    data class Failed(
        val failure: RemoteFailure,
        val removed: Map<String, Set<String>> = emptyMap(),
        val changed: Set<String> = emptySet(),
    ) : SyncOutcome

    /** This device's own store couldn't be synced (a newer build's file); nothing changed. */
    data object StoreUnsynced : SyncOutcome

    /**
     * A store changed while this sync worked: nothing written to that store or later ones, and the next
     * sync takes the change in. Where an earlier store already wrote in a multi-store sync, [removed] and
     * [changed] report what it took in, as [Synced]'s do.
     */
    data class Overtaken(
        val removed: Map<String, Set<String>> = emptyMap(),
        val changed: Set<String> = emptySet(),
    ) : SyncOutcome
}

/**
 * One sync (docs/settings-sync.md): list the folder, read the other devices' files that changed since last
 * read, stamp what changed in [stores] since the last sync by the server's clock, after everything those files
 * hold, merge, write the result to [stores], and upload this device's file if it changed. [device] is this
 * install's id, [debug] whether this is a debug build ([SyncFiles]), [elapsed] the device's monotonic clock
 * for the server's ([RemoteClock]). [warn] hears of a file that couldn't be read, by its kind of trouble alone.
 * [keep] writes the state before any store is ([SyncState.Pending]); where it throws, no store is written
 * and the throw is the caller's.
 */
class SyncRun(
    private val drive: SyncRemote,
    private val stores: List<SyncedStore>,
    private val device: String,
    private val debug: Boolean,
    private val elapsed: () -> Long,
    private val warn: (String) -> Unit,
    private val keep: suspend (SyncState) -> Unit,
) {
    constructor(
        drive: SyncRemote,
        store: SyncedStore,
        device: String,
        debug: Boolean,
        elapsed: () -> Long,
        warn: (String) -> Unit,
        keep: suspend (SyncState) -> Unit,
    ) : this(drive, listOf(store), device, debug, elapsed, warn, keep)

    init {
        require(stores.isNotEmpty()) { "at least one store is required" }
        val seen = HashSet<String>()
        for (store in stores) {
            for (kind in store.kinds) {
                require(seen.add(kind)) { "duplicate sync kind: $kind" }
            }
        }
    }

    /** One sync from [state]: how it ended, and the state to keep for the next ([state] itself unless it changed). */
    suspend fun run(state: SyncState): Pair<SyncOutcome, SyncState> {
        val listing = when (val listed = drive.list()) {
            is RemoteResult.Failed -> return SyncOutcome.Failed(listed.failure) to state
            is RemoteResult.Ok -> listed.value
        }
        val ownName = SyncFiles.nameOf(device, debug)
        val own = listing.files.firstOrNull { it.name == ownName }
        val others = listing.files.filter { it.name != ownName && SyncFiles.isPhoneFile(it.name, debug) }

        // The other devices' files: those unchanged since last read from what was kept, the rest downloaded.
        val read = HashMap<String, SyncState.ReadFile>()
        for (file in others) {
            val kept = state.read[file.id]
            if (kept != null && kept.modifiedTime == file.modifiedTime) {
                read[file.id] = kept
                continue
            }
            when (val text = drive.download(file.id)) {
                is RemoteResult.Failed -> {
                    // Gone since it was listed (its device's user deleted it): nothing to read.
                    if (text.failure == RemoteFailure.NotFound) continue
                    return SyncOutcome.Failed(text.failure) to state
                }
                is RemoteResult.Ok -> read[file.id] = SyncState.ReadFile(file.modifiedTime, text.value)
            }
        }
        var newerDevice = false
        val ledgers = read.values.mapNotNull { file ->
            when (val decoded = SyncFile.decode(file.text, warn)) {
                is SyncFileRead.Read -> decoded.ledger
                is SyncFileRead.Newer -> {
                    newerDevice = true
                    null
                }
                SyncFileRead.Unreadable -> null
            }
        }

        val locals = stores.map { store -> store.entries() ?: return SyncOutcome.StoreUnsynced to state }
        val now = listing.clock.now(elapsed())
        val seen = Sync.latestOf(ledgers)
        // A stopped sync's merge settled first: what follows builds on it, a new kept merge included, so an
        // overtaken sync never loses it (Codex on #1151).
        val base = settled(state)
        val firstJoinWithRemote = !base.joined && ledgers.isNotEmpty()
        val merged = if (firstJoinWithRemote) {
            // First sync on this device while another device has already synced: the first device to
            // sync wins. Adopt the remote view as-is rather than stamping this device's pre-sync
            // catalog over it; subsequent edits made here will be stamped and synced normally.
            Sync.merge(SyncLedger.EMPTY, ledgers)
        } else {
            var recorded = base.ledger
            for (i in stores.indices) {
                val store = stores[i]
                val local = locals[i]
                for (kind in store.kinds) {
                    recorded = Sync.record(
                        recorded, kind, local[kind].orEmpty(), now, device, seen,
                        understood = { store.understood(kind, it) },
                        same = { a, b -> store.same(kind, a, b) },
                    )
                }
            }
            // Strip unchanged pre-sync baseline entries left over from an overtaken/interrupted
            // first join so only genuine edits made since then enter the merge.
            Sync.merge(withoutPreSyncBaseline(recorded), ledgers)
        }
        // What each store can hold: an entry in a shape this build can't read stays in the ledger, for the
        // build that wrote it, and never reaches the store, which keeps the readable copy it has, if any
        // (Codex on #1151): a setting a newer build changed is still this device's setting, not a removed one.
        val valuesPerStore = stores.indices.map { i ->
            val store = stores[i]
            val local = locals[i]
            store.kinds.associateWith { kind ->
                val mine = local[kind].orEmpty()
                val held = LinkedHashMap<String, String>()
                for ((id, value) in Sync.valuesOf(merged, kind)) {
                    val readable = if (store.understood(kind, value)) value else mine[id]
                    if (readable != null) held[id] = readable
                }
                held
            }
        }
        val changedPerStore = stores.indices.map { i ->
            val store = stores[i]
            val local = locals[i]
            val values = valuesPerStore[i]
            store.kinds.filterTo(LinkedHashSet()) { kind ->
                !Sync.changes(local[kind].orEmpty(), values.getValue(kind)) { a, b -> store.same(kind, a, b) }.none
            }
        }
        val changed = changedPerStore.flatten().toCollection(LinkedHashSet())
        if (changed.isNotEmpty()) {
            // Kept before any store is written, so a sync stopped between them is settled per store by the next.
            // On a first join, seed the pending base with this device's pre-sync snapshot (stamped at
            // PRE_SYNC_STAMP) and joined = true: if a user edit overtakes apply(), the retry diffs
            // against that snapshot so the user's new edit survives while stale pre-sync entries are dropped.
            val mark = UUID.randomUUID().toString()
            val pendingBase = if (firstJoinWithRemote) {
                base.copy(ledger = preSyncBaseline(locals), joined = true)
            } else {
                base
            }
            val pendingState = pendingBase.copy(pending = SyncState.Pending(mark, merged))
            keep(pendingState)
            val appliedChanged = LinkedHashSet<String>()
            val appliedRemoved = LinkedHashMap<String, Set<String>>()
            for (i in stores.indices) {
                if (changedPerStore[i].isEmpty()) continue
                // Not written: any earlier store that did write is settled into the returned state's ledger,
                // while this store and later ones stay at base.ledger for the next sync.
                if (!stores[i].apply(locals[i], valuesPerStore[i], mark)) {
                    return SyncOutcome.Overtaken(appliedRemoved, appliedChanged) to settled(pendingState)
                }
                appliedChanged += changedPerStore[i]
                for (kind in stores[i].kinds) {
                    val gone = locals[i][kind].orEmpty().keys.filterTo(LinkedHashSet()) { it !in valuesPerStore[i].getValue(kind) }
                    if (gone.isNotEmpty()) appliedRemoved[kind] = gone
                }
            }
        }
        val removed = LinkedHashMap<String, Set<String>>()
        for (i in stores.indices) {
            val store = stores[i]
            val local = locals[i]
            val values = valuesPerStore[i]
            for (kind in store.kinds) {
                val gone = local[kind].orEmpty().keys.filterTo(LinkedHashSet()) { it !in values.getValue(kind) }
                if (gone.isNotEmpty()) removed[kind] = gone
            }
        }

        // This device's file, written only when it says something new, or isn't there (the user deleted it).
        val text = SyncFile.encode(merged)
        val uploaded = when {
            own == null -> drive.create(ownName, text)
            text != state.uploaded -> drive.update(own.id, text)
            else -> null
        }
        val joined = base.joined || ledgers.isNotEmpty() || uploaded !is RemoteResult.Failed
        val next = SyncState(merged, read, if (uploaded == null) state.uploaded else text, joined = joined)
        if (uploaded is RemoteResult.Failed) {
            // If this was a first sync with no remote files and the upload failed, nothing synced
            // either way yet — keep base so another device syncing first still wins.
            if (!joined) return SyncOutcome.Failed(uploaded.failure, removed, changed) to base
            // The stores are in step; only the upload waits for the next sync, which compares against what
            // was last uploaded and so sends it then.
            return SyncOutcome.Failed(uploaded.failure, removed, changed) to next.copy(uploaded = state.uploaded)
        }
        return SyncOutcome.Synced(removed, newerDevice, changed) to next
    }

    // [state] with a stopped sync's merge settled per store by its mark ([SyncState.Pending]): the merged
    // ledger's kinds for each store written with the pending mark, else the ledger's kinds as they were.
    private suspend fun settled(state: SyncState): SyncState {
        val pending = state.pending ?: return state
        val matched = stores.filter { it.mark() == pending.mark }
        val ledger = when {
            matched.isEmpty() -> state.ledger
            matched.size == stores.size -> pending.ledger
            else -> {
                val kinds = state.ledger.kinds.toMutableMap()
                var latest = state.ledger.latest
                for (store in matched) {
                    for (kind in store.kinds) {
                        val adopted = pending.ledger.kinds[kind]
                        if (adopted != null) {
                            kinds[kind] = adopted
                            for (entry in adopted.values) {
                                if (latest == null || entry.stamp > latest) latest = entry.stamp
                            }
                        } else {
                            kinds.remove(kind)
                        }
                    }
                }
                SyncLedger(kinds, latest)
            }
        }
        val joined = state.joined || matched.size == stores.size
        return SyncState(ledger, state.read, state.uploaded, joined = joined)
    }

    private fun preSyncBaseline(locals: List<Map<String, Map<String, String>>>): SyncLedger {
        val kinds = LinkedHashMap<String, Map<String, SyncEntry>>()
        for (local in locals) {
            for ((kind, entries) in local) {
                if (entries.isNotEmpty()) {
                    kinds[kind] = entries.mapValues { (_, value) -> SyncEntry(PRE_SYNC_STAMP, value) }
                }
            }
        }
        return SyncLedger(kinds, latest = null)
    }

    private fun withoutPreSyncBaseline(ledger: SyncLedger): SyncLedger {
        val kinds = LinkedHashMap<String, Map<String, SyncEntry>>()
        for ((kind, entries) in ledger.kinds) {
            val real = entries.filterValues { it.stamp != PRE_SYNC_STAMP }
            if (real.isNotEmpty()) kinds[kind] = real
        }
        return SyncLedger(kinds, ledger.latest)
    }

    private companion object {
        // Sentinel stamp for a joining device's pre-sync snapshot kept across an overtaken join;
        // never produced by the server clock and always stripped before merging or uploading.
        val PRE_SYNC_STAMP = SyncStamp(0L, 0, "")
    }
}

/**
 * The [SyncState] file's format, kept on the device only: the ledger as [SyncFile] writes it, the other
 * devices' files as last read, and this device's file as last uploaded. A newer format reads as nothing
 * kept, never misread: the next sync reads every file afresh, and only stamps changes it finds.
 */
object SyncStateFile {
    private const val CURRENT_VERSION = 1

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(state: SyncState): String = json.encodeToString(
        StateDto.serializer(),
        StateDto(
            CURRENT_VERSION,
            SyncFile.encode(state.ledger),
            state.read.toSortedMap().mapValues { (_, file) -> ReadDto(file.modifiedTime, file.text) },
            state.uploaded,
            state.pending?.let { PendingDto(it.mark, SyncFile.encode(it.ledger)) },
            state.joined,
        ),
    )

    /** [text] as a state, or null where it can't be one ([warn] told by the exception's type and first frames). */
    fun decode(text: String, warn: (String) -> Unit): SyncState? {
        val dto = try {
            val element = json.parseToJsonElement(text)
            val version = (element.jsonObject["version"] as? JsonPrimitive)?.intOrNull ?: 0
            if (version > CURRENT_VERSION) return null
            json.decodeFromJsonElement(StateDto.serializer(), element)
        } catch (e: SerializationException) {
            return unreadable(e, warn)
        } catch (e: IllegalArgumentException) {
            return unreadable(e, warn)
        }
        val ledger = when (val read = SyncFile.decode(dto.ledger, warn)) {
            is SyncFileRead.Read -> read.ledger
            else -> return null
        }
        val pending = dto.pending?.let { kept ->
            when (val read = SyncFile.decode(kept.ledger, warn)) {
                is SyncFileRead.Read -> SyncState.Pending(kept.mark, read.ledger)
                else -> return null
            }
        }
        // State files written before `joined` existed omit the field; infer from prior sync evidence.
        val joined = dto.joined ?: (ledger != SyncLedger.EMPTY || dto.uploaded != null || dto.read.isNotEmpty())
        return SyncState(
            ledger,
            dto.read.mapValues { (_, file) -> SyncState.ReadFile(file.modifiedTime, file.text) },
            dto.uploaded,
            pending,
            joined,
        )
    }

    private fun unreadable(e: Exception, warn: (String) -> Unit): SyncState? {
        val at = e.stackTrace.take(STACK_FRAMES).joinToString("") { " at $it" }
        warn("sync state unreadable (${e.javaClass.simpleName}$at)")
        return null
    }

    private const val STACK_FRAMES = 3

    @Serializable
    private data class StateDto(
        val version: Int = 0,
        val ledger: String,
        val read: Map<String, ReadDto> = emptyMap(),
        val uploaded: String? = null,
        val pending: PendingDto? = null,
        val joined: Boolean? = null,
    )

    @Serializable
    private data class ReadDto(val modifiedTime: String, val text: String)

    @Serializable
    private data class PendingDto(val mark: String, val ledger: String)
}
