package app.clothescast.sync

import app.clothescast.core.data.sync.SyncEntry
import app.clothescast.core.data.sync.SyncLedger
import app.clothescast.core.data.sync.SyncStamp
import app.clothescast.core.data.sync.SyncState
import io.kotest.matchers.shouldBe
import java.io.File
import java.nio.file.Path
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/** What settings sync keeps on this device: synthetic ids and values only. */
class SettingsSyncLocalTest {
    @TempDir lateinit var tempDir: Path

    private val warnings = mutableListOf<String>()
    private val dir get() = File(tempDir.toFile(), "settings-sync")

    private fun local() = SettingsSyncLocal(dir, warn = { warnings += it })

    private val state = SyncState(
        SyncLedger(mapOf("settings" to mapOf("time_format" to SyncEntry(SyncStamp(1_000, 0, "a"), "s:H24"))), SyncStamp(1_000, 0, "a")),
        mapOf("f1" to SyncState.ReadFile("1", "{}")),
        uploaded = "{}",
    )

    @Test
    fun `on by default, and turning it off keeps what was synced`() = runTest {
        local().isOn() shouldBe true
        local().saveState("uid-1", state)
        local().setOn(false)
        local().isOn() shouldBe false
        local().stateFor("uid-1") shouldBe state
        local().setOn(true)
        local().isOn() shouldBe true
    }

    @Test
    fun `another account's ledger is never used, and deleting the account clears it`() = runTest {
        local().saveState("uid-1", state)
        local().stateFor("uid-2") shouldBe SyncState.EMPTY
        local().clearState()
        local().stateFor("uid-1") shouldBe SyncState.EMPTY
    }

    @Test
    fun `this install's id is made once and kept`() = runTest {
        val id = local().device()
        local().device() shouldBe id
        id.isNotBlank() shouldBe true
    }

    @Test
    fun `a broken file starts afresh, said without its text`() = runTest {
        dir.mkdirs()
        File(dir, "state.json").writeText("uid-1\nnot json")
        local().stateFor("uid-1") shouldBe SyncState.EMPTY
        warnings.single().contains("not json") shouldBe false
    }

    @Test
    fun `a write lands whole, leaving nothing half-written beside it`() = runTest {
        local().saveState("uid-1", state)
        dir.list()!!.toSet() shouldBe setOf("state.json")
    }
}
