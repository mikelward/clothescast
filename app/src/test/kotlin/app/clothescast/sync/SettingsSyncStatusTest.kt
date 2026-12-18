package app.clothescast.sync

import app.clothescast.core.data.sync.RemoteFailure
import app.clothescast.core.data.sync.SyncOutcome
import io.kotest.matchers.shouldBe
import java.time.Instant
import org.junit.jupiter.api.Test

/** What the switch says after each way a sync can end. */
class SettingsSyncStatusTest {
    private val now = Instant.parse("2026-01-01T12:00:00Z")

    @Test
    fun `a sync says when it landed, or that another device needs a newer app`() {
        SettingsSync.statusOf(SyncOutcome.Synced(emptyMap(), newerDevice = false), now) shouldBe SettingsSyncStatus.Synced(now)
        SettingsSync.statusOf(SyncOutcome.Synced(emptyMap(), newerDevice = true), now) shouldBe SettingsSyncStatus.NewerDevice
        SettingsSync.statusOf(SyncOutcome.Overtaken(), now) shouldBe SettingsSyncStatus.Waiting
    }

    @Test
    fun `each outcome says what the user can do about it`() {
        SettingsSync.statusOf(SyncOutcome.Failed(RemoteFailure.Offline), now) shouldBe SettingsSyncStatus.Offline
        SettingsSync.statusOf(SyncOutcome.Failed(RemoteFailure.RateLimited), now) shouldBe SettingsSyncStatus.Offline
        SettingsSync.statusOf(SyncOutcome.Failed(RemoteFailure.SignInNeeded), now) shouldBe SettingsSyncStatus.SignIn
        SettingsSync.statusOf(SyncOutcome.Failed(RemoteFailure.Unreadable), now) shouldBe SettingsSyncStatus.Failed
        SettingsSync.statusOf(SyncOutcome.StoreUnsynced, now) shouldBe SettingsSyncStatus.Failed
    }
}
