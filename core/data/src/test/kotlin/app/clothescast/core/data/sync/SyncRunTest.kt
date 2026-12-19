package app.clothescast.core.data.sync

import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** One sync at a time between phones sharing a fake Drive folder. Synthetic ride ids and values only. */
class SyncRunTest {
    private class FakeDrive : SyncRemote {
        data class File(val name: String, val text: String, val modifiedTime: String)

        val files = LinkedHashMap<String, File>()
        var time = 1_000_000L
        var nextId = 1
        var downloads = 0
        var uploads = 0
        var failing: RemoteFailure? = null
        var failingUploads: RemoteFailure? = null

        private fun stamp() = (time++).toString()

        override suspend fun list(): RemoteResult<RemoteListing> {
            failing?.let { return RemoteResult.Failed(it) }
            return RemoteResult.Ok(RemoteListing(files.map { (id, f) -> RemoteFile(id, f.name, f.modifiedTime) }, RemoteClock(time, 0)))
        }

        override suspend fun download(id: String): RemoteResult<String> {
            downloads++
            return files[id]?.let { RemoteResult.Ok(it.text) } ?: RemoteResult.Failed(RemoteFailure.NotFound)
        }

        override suspend fun create(name: String, text: String): RemoteResult<RemoteFile> {
            failingUploads?.let { return RemoteResult.Failed(it) }
            uploads++
            val id = "f${nextId++}"
            files[id] = File(name, text, stamp())
            return RemoteResult.Ok(RemoteFile(id, name, files.getValue(id).modifiedTime))
        }

        override suspend fun update(id: String, text: String): RemoteResult<RemoteFile> {
            failingUploads?.let { return RemoteResult.Failed(it) }
            uploads++
            val file = files[id] ?: return RemoteResult.Failed(RemoteFailure.NotFound)
            files[id] = file.copy(text = text, modifiedTime = stamp())
            return RemoteResult.Ok(RemoteFile(id, file.name, files.getValue(id).modifiedTime))
        }

        override suspend fun delete(id: String): RemoteResult<Unit> {
            files.remove(id)
            return RemoteResult.Ok(Unit)
        }
    }

    private class FakeStore(var rides: Map<String, String>) : SyncedStore {
        override val kinds = listOf(RIDES)
        var refuse = false
        var written: String? = null

        override suspend fun entries() = mapOf(RIDES to rides)

        override suspend fun apply(expected: Map<String, Map<String, String>>, merged: Map<String, Map<String, String>>, mark: String): Boolean {
            if (refuse || expected != entries()) return false
            rides = merged.getValue(RIDES)
            written = mark
            return true
        }

        override suspend fun mark() = written

        override fun understood(kind: String, value: String) = !value.startsWith("v2:")

        override fun same(kind: String, a: String, b: String) = a == b
    }

    private inner class Phone(val id: String, rides: Map<String, String>, val debug: Boolean = false) {
        val store = FakeStore(rides)

        // The phone's own files, as DriveSync keeps them: the merge kept before the store is written, and the
        // result once the sync ends, unless [sync] is told it was stopped first.
        var state = SyncState.EMPTY
        var keepFails = false

        suspend fun sync(drive: FakeDrive, stoppedBeforeKeeping: Boolean = false): SyncOutcome {
            val before = state
            val run = SyncRun(drive, store, id, debug, elapsed = { 0L }, warn = { warnings += it }, keep = {
                if (keepFails) throw IOException("no space")
                state = it
            })
            val (outcome, next) = run.run(before)
            if (!stoppedBeforeKeeping && next != before) state = next
            return outcome
        }
    }

    private val warnings = mutableListOf<String>()

    @Test
    fun `a first sync uploads this phone's file, named for it`() = runTest {
        val drive = FakeDrive()
        val a = Phone("a", mapOf("x" to "X"))
        assertEquals(SyncOutcome.Synced(emptyMap(), newerDevice = false), a.sync(drive))
        val file = drive.files.values.single()
        assertEquals("device-a.json", file.name)
        val ledger = (SyncFile.decode(file.text) { } as SyncFileRead.Read).ledger
        assertEquals(mapOf("x" to "X"), Sync.valuesOf(ledger, RIDES))
        assertEquals(file.text, a.state.uploaded)
    }

    @Test
    fun `first phone to sync wins when a second joins with its own catalog, and later edits win`() = runTest {
        val drive = FakeDrive()
        // Phone a syncs first with voice=Kore (and default style, absent from its store).
        val a = Phone("a", mapOf("gemini_voice" to "s:Kore"))
        // Phone b has never synced and holds a different voice plus a non-default style.
        val b = Phone("b", mapOf("gemini_voice" to "s:Algenib", "tts_style" to "s:VAMPIRE"))
        a.sync(drive)
        assertEquals(
            SyncOutcome.Synced(mapOf(RIDES to setOf("tts_style")), newerDevice = false, changed = setOf(RIDES)),
            b.sync(drive),
        )
        // Phone b adopted phone a's view; phone a is untouched on its next sync.
        assertEquals(mapOf("gemini_voice" to "s:Kore"), b.store.rides)
        assertEquals(SyncOutcome.Synced(emptyMap(), newerDevice = false), a.sync(drive))
        assertEquals(mapOf("gemini_voice" to "s:Kore"), a.store.rides)
        // A real edit made on phone b AFTER joining does sync and win on phone a.
        b.store.rides = mapOf("gemini_voice" to "s:Kore", "tts_style" to "s:PIRATE")
        b.sync(drive)
        assertEquals(SyncOutcome.Synced(emptyMap(), newerDevice = false, changed = setOf(RIDES)), a.sync(drive))
        assertEquals(mapOf("gemini_voice" to "s:Kore", "tts_style" to "s:PIRATE"), a.store.rides)
    }

    @Test
    fun `first phone to sync with all defaults wins over a late joining catalog, and its later edit is kept`() = runTest {
        val drive = FakeDrive()
        val a = Phone("a", emptyMap())
        val b = Phone("b", mapOf("tts_style" to "s:VAMPIRE"))
        a.sync(drive)
        b.sync(drive)
        assertEquals(emptyMap<String, String>(), b.store.rides)
        // Phone a now makes a real edit; it must not be mistaken for a first-time join.
        a.store.rides = mapOf("tts_style" to "s:PIRATE")
        a.sync(drive)
        b.sync(drive)
        assertEquals(mapOf("tts_style" to "s:PIRATE"), a.store.rides)
        assertEquals(mapOf("tts_style" to "s:PIRATE"), b.store.rides)
    }

    @Test
    fun `edits that overtake a first joining sync survive while stale pre-sync entries yield to remote`() = runTest {
        val drive = FakeDrive()
        val a = Phone("a", mapOf("gemini_voice" to "s:Kore"))
        val b = Phone("b", mapOf("gemini_voice" to "s:Algenib", "tts_style" to "s:VAMPIRE"))
        a.sync(drive)
        // First join on b is overtaken because the user edits temperature_unit while apply() runs.
        b.store.refuse = true
        assertEquals(SyncOutcome.Overtaken(), b.sync(drive))
        b.store.refuse = false
        b.store.rides = mapOf(
            "gemini_voice" to "s:Algenib",
            "tts_style" to "s:VAMPIRE",
            "temperature_unit" to "s:FAHRENHEIT",
        )
        b.sync(drive)
        // Remote won for untouched pre-sync entries (gemini_voice -> Kore, tts_style removed),
        // while the user's concurrent edit (temperature_unit -> FAHRENHEIT) survived and synced to a.
        assertEquals(mapOf("gemini_voice" to "s:Kore", "temperature_unit" to "s:FAHRENHEIT"), b.store.rides)
        a.sync(drive)
        assertEquals(mapOf("gemini_voice" to "s:Kore", "temperature_unit" to "s:FAHRENHEIT"), a.store.rides)
    }

    @Test
    fun `two phones end with one list after joining and editing`() = runTest {
        val drive = FakeDrive()
        val a = Phone("a", mapOf("x" to "X"))
        val b = Phone("b", mapOf("y" to "Y"))
        a.sync(drive)
        b.sync(drive)
        // b joined after a, so a's initial state won; a subsequent edit on b syncs to a.
        assertEquals(mapOf("x" to "X"), b.store.rides)
        b.store.rides = mapOf("x" to "X", "y" to "Y")
        b.sync(drive)
        a.sync(drive)
        assertEquals(mapOf("x" to "X", "y" to "Y"), a.store.rides)
        assertEquals(mapOf("x" to "X", "y" to "Y"), b.store.rides)
    }

    @Test
    fun `a ride removed on one phone goes from the other, which says it went`() = runTest {
        val drive = FakeDrive()
        val a = Phone("a", mapOf("x" to "X", "y" to "Y"))
        val b = Phone("b", emptyMap())
        a.sync(drive)
        b.sync(drive)
        a.store.rides = mapOf("y" to "Y")
        a.sync(drive)
        assertEquals(SyncOutcome.Synced(mapOf(RIDES to setOf("x")), newerDevice = false, changed = setOf(RIDES)), b.sync(drive))
        assertEquals(mapOf("y" to "Y"), b.store.rides)
    }

    @Test
    fun `a ride changed on another phone is said as a change the store took in`() = runTest {
        val drive = FakeDrive()
        val a = Phone("a", mapOf("x" to "X"))
        val b = Phone("b", emptyMap())
        a.sync(drive)
        b.sync(drive)
        a.store.rides = mapOf("x" to "X with a line hidden")
        assertEquals(SyncOutcome.Synced(emptyMap(), newerDevice = false), a.sync(drive))
        assertEquals(SyncOutcome.Synced(emptyMap(), newerDevice = false, changed = setOf(RIDES)), b.sync(drive))
        assertEquals(mapOf("x" to "X with a line hidden"), b.store.rides)
    }

    @Test
    fun `a file unchanged since last read isn't downloaded again, nor one unchanged here uploaded`() = runTest {
        val drive = FakeDrive()
        val a = Phone("a", mapOf("x" to "X"))
        val b = Phone("b", mapOf("y" to "Y"))
        a.sync(drive)
        b.sync(drive)
        val downloads = drive.downloads
        val uploads = drive.uploads
        b.sync(drive)
        assertEquals(downloads, drive.downloads)
        assertEquals(uploads, drive.uploads)
    }

    @Test
    fun `debug builds and release builds never read each other's files`() = runTest {
        val drive = FakeDrive()
        val release = Phone("a", mapOf("x" to "X"))
        val debug = Phone("a", mapOf("y" to "Y"), debug = true)
        release.sync(drive)
        debug.sync(drive)
        assertEquals(setOf("device-a.json", "debug-device-a.json"), drive.files.values.mapTo(HashSet()) { it.name })
        assertEquals(mapOf("y" to "Y"), debug.store.rides)
        release.sync(drive)
        assertEquals(mapOf("x" to "X"), release.store.rides)
    }

    @Test
    fun `a newer phone's file is skipped and said, the rest synced`() = runTest {
        val drive = FakeDrive()
        drive.files["n"] = FakeDrive.File("device-n.json", """{"version":99,"kinds":[]}""", "1")
        val b = Phone("b", mapOf("y" to "Y"))
        val a = Phone("a", mapOf("x" to "X"))
        b.sync(drive)
        assertEquals(SyncOutcome.Synced(mapOf(RIDES to setOf("x")), newerDevice = true, changed = setOf(RIDES)), a.sync(drive))
        assertEquals(mapOf("y" to "Y"), a.store.rides)
    }

    @Test
    fun `a ride in a newer build's shape is kept for it, never removed or written here`() = runTest {
        val drive = FakeDrive()
        val newer = SyncLedger(mapOf(RIDES to mapOf("z" to SyncEntry(SyncStamp(500, 0, "n"), "v2:Z"))), SyncStamp(500, 0, "n"))
        drive.files["n"] = FakeDrive.File("device-n.json", SyncFile.encode(newer), "1")
        val a = Phone("a", emptyMap())
        a.sync(drive)
        a.store.rides = mapOf("x" to "X")
        a.sync(drive)
        assertEquals(mapOf("x" to "X"), a.store.rides)
        assertEquals("v2:Z", a.state.ledger.kinds.getValue(RIDES).getValue("z").value)
    }

    @Test
    fun `a ride a newer build changed keeps this phone's copy, and that build's change isn't undone`() = runTest {
        val drive = FakeDrive()
        val a = Phone("a", mapOf("x" to "X"))
        a.sync(drive)
        // A newer build's phone changes the ride into a shape this build can't read.
        val reshaped = SyncLedger(mapOf(RIDES to mapOf("x" to SyncEntry(SyncStamp(5_000_000, 0, "n"), "v2:X"))), SyncStamp(5_000_000, 0, "n"))
        drive.files["n"] = FakeDrive.File("device-n.json", SyncFile.encode(reshaped), "1")
        assertEquals(SyncOutcome.Synced(emptyMap(), newerDevice = false), a.sync(drive))
        a.sync(drive)
        assertEquals(mapOf("x" to "X"), a.store.rides)
        assertEquals("v2:X", a.state.ledger.kinds.getValue(RIDES).getValue("x").value)
        val own = drive.files.values.single { it.name == "device-a.json" }
        assertEquals("v2:X", Sync.valuesOf((SyncFile.decode(own.text) { } as SyncFileRead.Read).ledger, RIDES).getValue("x"))
    }

    @Test
    fun `Drive coming to nothing changes nothing here`() = runTest {
        val drive = FakeDrive()
        val a = Phone("a", mapOf("x" to "X"))
        a.sync(drive)
        val before = a.state
        drive.failing = RemoteFailure.Offline
        assertEquals(SyncOutcome.Failed(RemoteFailure.Offline), a.sync(drive))
        assertSame(before, a.state)
    }

    @Test
    fun `a removal taken in before the upload failed is still said, and the next sync sends the file`() = runTest {
        val drive = FakeDrive()
        val a = Phone("a", mapOf("x" to "X", "y" to "Y"))
        val b = Phone("b", emptyMap())
        a.sync(drive)
        b.sync(drive)
        a.store.rides = mapOf("y" to "Y")
        a.sync(drive)
        drive.failingUploads = RemoteFailure.Offline
        assertEquals(SyncOutcome.Failed(RemoteFailure.Offline, mapOf(RIDES to setOf("x")), setOf(RIDES)), b.sync(drive))
        assertEquals(mapOf("y" to "Y"), b.store.rides)
        drive.failingUploads = null
        val uploads = drive.uploads
        assertEquals(SyncOutcome.Synced(emptyMap(), newerDevice = false), b.sync(drive))
        assertEquals(uploads + 1, drive.uploads)
    }

    @Test
    fun `a change landing while a sync works is taken in by the next, not undone`() = runTest {
        val drive = FakeDrive()
        val a = Phone("a", mapOf("x" to "X"))
        val b = Phone("b", emptyMap())
        a.sync(drive)
        b.sync(drive)
        a.store.rides = mapOf("x" to "X2")
        a.sync(drive)
        b.store.rides = mapOf("x" to "X", "y" to "Y")
        b.store.refuse = true
        val before = b.state
        assertEquals(SyncOutcome.Overtaken(), b.sync(drive))
        // Only the merge kept before writing the store, which the next sync settles.
        assertEquals(before, b.state.copy(pending = null))
        assertEquals(mapOf("x" to "X", "y" to "Y"), b.store.rides)
        b.store.refuse = false
        b.sync(drive)
        assertEquals(mapOf("x" to "X2", "y" to "Y"), b.store.rides)
    }

    @Test
    fun `a sync stopped after writing the store is settled by the next, never taken for changes here`() = runTest {
        val drive = FakeDrive()
        val a = Phone("a", mapOf("x" to "X"))
        val b = Phone("b", emptyMap())
        a.sync(drive)
        b.sync(drive)
        a.store.rides = mapOf("x" to "X2")
        a.sync(drive)
        // b takes in X2, and its process goes before it keeps the result.
        b.sync(drive, stoppedBeforeKeeping = true)
        assertEquals(mapOf("x" to "X2"), b.store.rides)
        // Meanwhile a changes it again.
        a.store.rides = mapOf("x" to "X3")
        a.sync(drive)
        b.sync(drive)
        assertEquals(mapOf("x" to "X3"), b.store.rides)
        a.sync(drive)
        assertEquals(mapOf("x" to "X3"), a.store.rides)
        assertEquals("a", b.state.ledger.kinds.getValue(RIDES).getValue("x").stamp.device)
    }

    @Test
    fun `an edit here after a stopped sync is still this phone's change`() = runTest {
        val drive = FakeDrive()
        val a = Phone("a", mapOf("x" to "X"))
        val b = Phone("b", emptyMap())
        a.sync(drive)
        b.sync(drive)
        a.store.rides = mapOf("x" to "X2")
        a.sync(drive)
        b.sync(drive, stoppedBeforeKeeping = true)
        b.store.rides = mapOf("x" to "B")
        b.sync(drive)
        a.sync(drive)
        assertEquals(mapOf("x" to "B"), a.store.rides)
        assertEquals(mapOf("x" to "B"), b.store.rides)
    }

    @Test
    fun `a ride taken in by a stopped sync and removed here stays removed`() = runTest {
        val drive = FakeDrive()
        val a = Phone("a", mapOf("x" to "X"))
        val b = Phone("b", emptyMap())
        a.sync(drive)
        a.store.rides = mapOf("x" to "X", "y" to "Y")
        a.sync(drive)
        // b takes in x and y, and its process goes before it keeps the result; then the rider removes y.
        b.sync(drive, stoppedBeforeKeeping = true)
        b.store.rides = mapOf("x" to "X")
        b.sync(drive)
        a.sync(drive)
        assertEquals(mapOf("x" to "X"), b.store.rides)
        assertEquals(mapOf("x" to "X"), a.store.rides)
    }

    @Test
    fun `a stopped sync settled by a sync a change here overtakes stays settled`() = runTest {
        val drive = FakeDrive()
        val a = Phone("a", mapOf("x" to "X"))
        val b = Phone("b", emptyMap())
        a.sync(drive)
        b.sync(drive)
        a.store.rides = mapOf("x" to "X", "y" to "Y")
        a.sync(drive)
        b.sync(drive, stoppedBeforeKeeping = true)
        a.store.rides = mapOf("x" to "X", "y" to "Y2")
        a.sync(drive)
        // b's next sync settles the stopped one, then a change here overtakes it.
        b.store.refuse = true
        assertEquals(SyncOutcome.Overtaken(), b.sync(drive))
        b.store.refuse = false
        b.sync(drive)
        a.sync(drive)
        assertEquals(mapOf("x" to "X", "y" to "Y2"), b.store.rides)
        assertEquals(mapOf("x" to "X", "y" to "Y2"), a.store.rides)
    }

    @Test
    fun `a stopped sync whose store was never written is settled as unwritten`() = runTest {
        val drive = FakeDrive()
        val a = Phone("a", mapOf("x" to "X"))
        val b = Phone("b", mapOf("y" to "Y"))
        a.sync(drive)
        b.store.refuse = true
        assertEquals(SyncOutcome.Overtaken(), b.sync(drive))
        b.store.refuse = false
        b.store.rides = emptyMap()
        b.sync(drive)
        a.sync(drive)
        // y was removed here, and x never reached this store, so b takes it in now.
        assertEquals(mapOf("x" to "X"), b.store.rides)
        assertEquals(mapOf("x" to "X"), a.store.rides)
    }

    @Test
    fun `a merge that can't be kept leaves the store as it was`() = runTest {
        val drive = FakeDrive()
        val a = Phone("a", mapOf("x" to "X"))
        val b = Phone("b", mapOf("y" to "Y"))
        a.sync(drive)
        b.keepFails = true
        assertTrue(runCatching { b.sync(drive) }.exceptionOrNull() is IOException)
        assertEquals(mapOf("y" to "Y"), b.store.rides)
        b.keepFails = false
        b.sync(drive)
        assertEquals(mapOf("x" to "X"), b.store.rides)
    }

    @Test
    fun `a first sync whose upload fails leaves the device unjoined so another device syncing first still wins`() = runTest {
        val drive = FakeDrive()
        val a = Phone("a", mapOf("gemini_voice" to "s:Algenib"))
        val b = Phone("b", mapOf("gemini_voice" to "s:Kore"))
        drive.failingUploads = RemoteFailure.Offline
        assertEquals(SyncOutcome.Failed(RemoteFailure.Offline), a.sync(drive))
        assertFalse(a.state.joined)
        drive.failingUploads = null
        // b syncs first online; when a retries, b wins.
        b.sync(drive)
        a.sync(drive)
        assertEquals(mapOf("gemini_voice" to "s:Kore"), a.store.rides)
        assertTrue(a.state.joined)
    }

    @Test
    fun `a legacy state file without joined still decodes as joined when prior sync evidence exists`() {
        val legacy = """{"version":1,"ledger":"{\"version\":1,\"latest\":null,\"kinds\":{}}","uploaded":"{\"version\":1,\"latest\":null,\"kinds\":{}}"}"""
        val decoded = SyncStateFile.decode(legacy) { warnings += it }
        assertTrue(decoded!!.joined)
        assertTrue(warnings.isEmpty())
    }

    @Test
    fun `this phone's file is made again when the rider deleted it from Drive`() = runTest {
        val drive = FakeDrive()
        val a = Phone("a", mapOf("x" to "X"))
        a.sync(drive)
        drive.files.clear()
        a.sync(drive)
        assertEquals("device-a.json", drive.files.values.single().name)
    }

    @Test
    fun `changes are stamped by Drive's clock`() = runTest {
        val drive = FakeDrive()
        drive.time = 42_000
        val a = Phone("a", mapOf("x" to "X"))
        a.sync(drive)
        assertEquals(42_000L, a.state.ledger.kinds.getValue(RIDES).getValue("x").stamp.wall)
    }

    @Test
    fun `the kept state reads back as written, and a newer or broken one as nothing kept`() = runTest {
        val drive = FakeDrive()
        val a = Phone("a", mapOf("x" to "X"))
        val b = Phone("b", mapOf("y" to "Y"))
        a.sync(drive)
        b.sync(drive)
        assertEquals(b.state, SyncStateFile.decode(SyncStateFile.encode(b.state)) { warnings += it })
        val kept = b.state.copy(pending = SyncState.Pending("m1", a.state.ledger))
        assertEquals(kept, SyncStateFile.decode(SyncStateFile.encode(kept)) { warnings += it })
        assertNull(SyncStateFile.decode("""{"version":99,"ledger":""}""") { warnings += it })
        assertTrue(warnings.isEmpty())
        assertNull(SyncStateFile.decode("not json") { warnings += it })
        assertTrue(warnings.single().startsWith("sync state unreadable ("))
        assertFalse("not json" in warnings.single())
    }

    private class FakeKindStore(
        private val kind: String,
        var items: Map<String, String>,
    ) : SyncedStore {
        override val kinds = listOf(kind)
        var refuse = false
        var unsynced = false
        var written: String? = null
        var onApply: (() -> Unit)? = null

        override suspend fun entries() = if (unsynced) null else mapOf(kind to items)

        override suspend fun apply(expected: Map<String, Map<String, String>>, merged: Map<String, Map<String, String>>, mark: String): Boolean {
            onApply?.invoke()
            if (refuse || expected != entries()) return false
            items = merged.getValue(kind)
            written = mark
            return true
        }

        override suspend fun mark() = written

        override fun understood(kind: String, value: String) = !value.startsWith("v2:")

        override fun same(kind: String, a: String, b: String) = a == b
    }

    private inner class MultiStorePhone(
        val id: String,
        rides: Map<String, String>,
        places: Map<String, String>,
    ) {
        val ridesStore = FakeKindStore(RIDES, rides)
        val placesStore = FakeKindStore(PLACES, places)
        var state = SyncState.EMPTY

        suspend fun sync(drive: FakeDrive, stoppedBeforeKeeping: Boolean = false): SyncOutcome {
            val before = state
            val run = SyncRun(drive, listOf(ridesStore, placesStore), id, debug = false, elapsed = { 0L }, warn = { warnings += it }, keep = {
                state = it
            })
            val (outcome, next) = run.run(before)
            if (!stoppedBeforeKeeping && next != before) state = next
            return outcome
        }
    }

    @Test
    fun `two stores sync together in one Drive file and one upload`() = runTest {
        val drive = FakeDrive()
        val a = MultiStorePhone("a", mapOf("r1" to "R1"), mapOf("p1" to "P1"))
        val b = MultiStorePhone("b", mapOf("r2" to "R2"), mapOf("p2" to "P2"))
        assertEquals(SyncOutcome.Synced(emptyMap(), newerDevice = false), a.sync(drive))
        assertEquals(1, drive.files.size)
        assertEquals(1, drive.uploads)
        assertEquals(
            SyncOutcome.Synced(mapOf(RIDES to setOf("r2"), PLACES to setOf("p2")), newerDevice = false, changed = setOf(RIDES, PLACES)),
            b.sync(drive),
        )
        assertEquals(2, drive.files.size)
        assertEquals(2, drive.uploads)
        assertEquals(mapOf("r1" to "R1"), b.ridesStore.items)
        assertEquals(mapOf("p1" to "P1"), b.placesStore.items)
        // Edits made on b after joining sync back to a in one upload.
        b.ridesStore.items = mapOf("r1" to "R1", "r2" to "R2")
        b.placesStore.items = mapOf("p1" to "P1", "p2" to "P2")
        assertEquals(SyncOutcome.Synced(emptyMap(), newerDevice = false), b.sync(drive))
        assertEquals(3, drive.uploads)
        assertEquals(SyncOutcome.Synced(emptyMap(), newerDevice = false, changed = setOf(RIDES, PLACES)), a.sync(drive))
        assertEquals(mapOf("r1" to "R1", "r2" to "R2"), a.ridesStore.items)
        assertEquals(mapOf("p1" to "P1", "p2" to "P2"), a.placesStore.items)
        assertEquals(mapOf("r1" to "R1", "r2" to "R2"), b.ridesStore.items)
        assertEquals(mapOf("p1" to "P1", "p2" to "P2"), b.placesStore.items)
    }

    @Test
    fun `a crash between two stores settles the written store and retries the unwritten one`() = runTest {
        val drive = FakeDrive()
        val a = MultiStorePhone("a", mapOf("r1" to "R1"), mapOf("p1" to "P1"))
        val b = MultiStorePhone("b", emptyMap(), emptyMap())
        a.sync(drive)
        b.sync(drive)
        a.ridesStore.items = mapOf("r1" to "R2")
        a.placesStore.items = mapOf("p1" to "P2")
        a.sync(drive)
        // Crash during placesStore.apply after ridesStore.apply already wrote mark.
        b.placesStore.onApply = { throw IOException("simulated crash") }
        assertTrue(runCatching { b.sync(drive) }.exceptionOrNull() is IOException)
        assertEquals(mapOf("r1" to "R2"), b.ridesStore.items)
        assertEquals(mapOf("p1" to "P1"), b.placesStore.items)
        b.placesStore.onApply = null
        // Meanwhile a updates r1 again to R3; b must not mistake R2 for its own local edit.
        a.ridesStore.items = mapOf("r1" to "R3")
        a.sync(drive)
        assertEquals(SyncOutcome.Synced(emptyMap(), newerDevice = false, changed = setOf(RIDES, PLACES)), b.sync(drive))
        assertEquals(mapOf("r1" to "R3"), b.ridesStore.items)
        assertEquals(mapOf("p1" to "P2"), b.placesStore.items)
        assertEquals("a", b.state.ledger.kinds.getValue(RIDES).getValue("r1").stamp.device)
        assertEquals("a", b.state.ledger.kinds.getValue(PLACES).getValue("p1").stamp.device)
    }

    @Test
    fun `overtaking on a second store settles the first store and retries the second cleanly`() = runTest {
        val drive = FakeDrive()
        val a = MultiStorePhone("a", mapOf("r1" to "R1"), mapOf("p1" to "P1"))
        val b = MultiStorePhone("b", emptyMap(), emptyMap())
        a.sync(drive)
        b.sync(drive)
        a.ridesStore.items = mapOf("r1" to "R2")
        a.placesStore.items = mapOf("p1" to "P2")
        a.sync(drive)
        // Store 2 is overtaken by a local edit while Store 1 already wrote.
        b.placesStore.refuse = true
        assertEquals(SyncOutcome.Overtaken(changed = setOf(RIDES)), b.sync(drive))
        assertEquals(mapOf("r1" to "R2"), b.ridesStore.items)
        assertEquals(mapOf("p1" to "P1"), b.placesStore.items)
        assertNull(b.state.pending)
        assertEquals("R2", b.state.ledger.kinds.getValue(RIDES).getValue("r1").value)
        assertEquals("P1", b.state.ledger.kinds.getValue(PLACES).getValue("p1").value)
        // Local edit lands on b's places store, then next sync runs.
        b.placesStore.refuse = false
        b.placesStore.items = mapOf("p1" to "P1", "p2" to "P_LOCAL")
        assertEquals(SyncOutcome.Synced(emptyMap(), newerDevice = false, changed = setOf(PLACES)), b.sync(drive))
        assertEquals(mapOf("r1" to "R2"), b.ridesStore.items)
        assertEquals(mapOf("p1" to "P2", "p2" to "P_LOCAL"), b.placesStore.items)
    }

    @Test
    fun `any store reporting unsynced returns StoreUnsynced without writing other stores`() = runTest {
        val drive = FakeDrive()
        val a = MultiStorePhone("a", mapOf("r1" to "R1"), mapOf("p1" to "P1"))
        val b = MultiStorePhone("b", emptyMap(), emptyMap())
        a.sync(drive)
        b.placesStore.unsynced = true
        val before = b.state
        assertEquals(SyncOutcome.StoreUnsynced, b.sync(drive))
        assertSame(before, b.state)
        assertTrue(b.ridesStore.items.isEmpty())
    }

    @Test
    fun `SyncRun rejects empty stores and duplicate kinds`() {
        val drive = FakeDrive()
        assertTrue(runCatching {
            SyncRun(drive, emptyList(), "a", false, { 0L }, {}, {})
        }.exceptionOrNull() is IllegalArgumentException)
        assertTrue(runCatching {
            SyncRun(drive, listOf(FakeKindStore(RIDES, emptyMap()), FakeKindStore(RIDES, emptyMap())), "a", false, { 0L }, {}, {})
        }.exceptionOrNull() is IllegalArgumentException)
    }

    private companion object {
        const val RIDES = "rides"
        const val PLACES = "places"
    }
}
