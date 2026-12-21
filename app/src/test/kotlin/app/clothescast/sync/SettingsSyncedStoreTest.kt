package app.clothescast.sync

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import app.clothescast.data.SettingsRepository
import io.kotest.matchers.shouldBe
import java.io.File
import java.nio.file.Path
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/** What settings sync reads from and writes to the settings: synthetic values only. */
class SettingsSyncedStoreTest {
    @TempDir lateinit var tempDir: Path

    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var store: SettingsSyncedStore

    @BeforeEach
    fun setUp() {
        dataStore = PreferenceDataStoreFactory.create(produceFile = { File(tempDir.toFile(), "settings.preferences_pb") })
        store = SettingsSyncedStore(dataStore)
    }

    @Test
    fun `units, formats and rules sync, while the schedule, places and keys stay on this device`() = runTest {
        dataStore.edit {
            it[stringPreferencesKey("temperature_unit")] = "CELSIUS"
            it[stringPreferencesKey("clothes_rules_json")] = "[]"
            it[booleanPreferencesKey("omit_temperature_range")] = true
            it[stringSetPreferencesKey("forecast_models")] = setOf("b", "a")
            it[stringPreferencesKey("schedule_time_hhmm")] = "07:00"
            it[stringPreferencesKey("location_display_name")] = "Example"
            it[stringPreferencesKey("delivery_mode")] = "TTS"
        }
        store.entries() shouldBe mapOf(
            "settings" to mapOf(
                "clothes_rules_json" to "s:[]",
                "forecast_models" to "ss:[\"a\",\"b\"]",
                "omit_temperature_range" to "b:true",
                "temperature_unit" to "s:CELSIUS",
            ),
        )
    }

    @Test
    fun `each type round-trips, and a value this build can't read isn't understood`() {
        for (value in listOf("x:y", "plain", "true", 1, 2L, 1.5f, 2.5, setOf("a", "b"))) {
            val encoded = SettingsSyncedStore.encode(value) ?: continue
            store.understood("settings", encoded) shouldBe true
        }
        store.understood("settings", "q:1") shouldBe false
        store.understood("settings", "b:maybe") shouldBe false
        store.understood("settings", "ss:{") shouldBe false
        store.understood("settings", "no type") shouldBe false
    }

    @Test
    fun `a merge lands as typed settings, removes what the merge removed, and marks the write`() = runTest {
        dataStore.edit {
            it[stringPreferencesKey("temperature_unit")] = "CELSIUS"
            it[stringPreferencesKey("wind_speed_unit")] = "MPH"
            it[stringPreferencesKey("schedule_time_hhmm")] = "07:00"
        }
        val expected = store.entries()
        val merged = mapOf(
            "settings" to mapOf(
                "temperature_unit" to "s:FAHRENHEIT",
                "insight_delta_threshold_c" to "d:3.5",
                "forecast_models" to "ss:[\"a\"]",
                // Never ours to write, even if another device sent it.
                "schedule_time_hhmm" to "s:09:00",
            ),
        )
        store.apply(expected, merged, mark = "m1") shouldBe true
        val prefs = dataStore.data.first()
        prefs[stringPreferencesKey("temperature_unit")] shouldBe "FAHRENHEIT"
        prefs[doublePreferencesKey("insight_delta_threshold_c")] shouldBe 3.5
        prefs[stringSetPreferencesKey("forecast_models")] shouldBe setOf("a")
        prefs[stringPreferencesKey("wind_speed_unit")] shouldBe null
        prefs[stringPreferencesKey("schedule_time_hhmm")] shouldBe "07:00"
        store.mark() shouldBe "m1"
    }

    @Test
    fun `a change made since the sync read the settings is kept, not undone`() = runTest {
        dataStore.edit { it[stringPreferencesKey("temperature_unit")] = "CELSIUS" }
        val expected = store.entries()
        dataStore.edit { it[stringPreferencesKey("temperature_unit")] = "KELVIN" }
        val merged = mapOf("settings" to mapOf("temperature_unit" to "s:FAHRENHEIT"))
        store.apply(expected, merged, mark = "m1") shouldBe false
        dataStore.data.first()[stringPreferencesKey("temperature_unit")] shouldBe "KELVIN"
        store.mark() shouldBe null
    }

    @Test
    fun `a sync's write is told from the user's own by its mark`() = runTest {
        dataStore.edit { it[stringPreferencesKey("time_format")] = "H24" }
        val before = SettingsSyncedStore.observe(dataStore).first()
        store.apply(store.entries(), mapOf("settings" to mapOf("time_format" to "s:H12")), mark = "m1")
        val afterSync = SettingsSyncedStore.observe(dataStore).first()
        (afterSync.second != before.second) shouldBe true
        dataStore.edit { it[stringPreferencesKey("time_format")] = "H24" }
        val afterUser = SettingsSyncedStore.observe(dataStore).first()
        afterUser.second shouldBe afterSync.second
        (afterUser.first != afterSync.first) shouldBe true
    }

    @Test
    fun `a newer build's setting is kept and synced on, never applied here, and goes when it's removed`() = runTest {
        dataStore.edit { it[stringPreferencesKey("temperature_unit")] = "CELSIUS" }
        val newer = mapOf("settings" to mapOf("temperature_unit" to "s:CELSIUS", "future_setting" to "s:x"))
        store.apply(store.entries(), newer, mark = "m1") shouldBe true
        // Still there for the next sync, so it isn't taken for removed here.
        store.entries() shouldBe newer
        dataStore.data.first()[stringPreferencesKey("future_setting")] shouldBe null

        val removed = mapOf("settings" to mapOf("temperature_unit" to "s:CELSIUS"))
        store.apply(store.entries(), removed, mark = "m2") shouldBe true
        store.entries() shouldBe removed
    }

    @Test
    fun `after an update, a setting synced by the newer build is taken in as a setting`() = runTest {
        // As an older build kept it: a setting this build knows, held for a newer one.
        dataStore.edit { it[stringPreferencesKey("settings_sync_foreign_json")] = """{"time_format":"s:H12"}""" }
        val before = store.entries()
        store.adoptForeign()
        dataStore.data.first()[stringPreferencesKey("time_format")] shouldBe "H12"
        dataStore.data.first()[stringPreferencesKey("settings_sync_foreign_json")] shouldBe null
        store.entries() shouldBe before
    }

    @Test
    fun `a peer's setting of another type is kept for it, never written, and the settings still read`() = runTest {
        dataStore.edit { it[stringPreferencesKey("temperature_unit")] = "CELSIUS" }
        // As a build where every synced setting had changed type would send them.
        val wrong = SettingsSyncedStore.SYNCED_KEYS.associateWith { id ->
            if (id == "temperature_unit") "b:true" else if (id == "omit_temperature_range") "s:yes" else "i:7"
        }
        store.apply(store.entries(), mapOf("settings" to wrong), mark = "m1") shouldBe true

        SettingsRepository(dataStore).preferences.first()
        val prefs = dataStore.data.first()
        prefs[stringPreferencesKey("temperature_unit")] shouldBe "CELSIUS"
        prefs.asMap().keys.map { it.name }.filter { it in SettingsSyncedStore.SYNCED_KEYS } shouldBe listOf("temperature_unit")
        // Synced on as the merge has them, so the next sync neither removes them nor sends the
        // readable local value over the peer's.
        store.entries().getValue("settings") shouldBe wrong
        store.adoptForeign()
        SettingsRepository(dataStore).preferences.first()
    }

    @Test
    fun `every synced setting arriving as the type it's stored as is written and reads back`() = runTest {
        val samples = mapOf(
            SettingsSyncedStore.Typed.Str::class to "s:x",
            SettingsSyncedStore.Typed.Bool::class to "b:true",
            SettingsSyncedStore.Typed.Float64::class to "d:2.5",
            SettingsSyncedStore.Typed.StrSet::class to "ss:[\"x\"]",
        )
        val merged = SettingsSyncedStore.SYNCED_TYPES.mapValues { (_, type) -> samples.getValue(type) }
        store.apply(store.entries(), mapOf("settings" to merged), mark = "m1") shouldBe true

        SettingsRepository(dataStore).preferences.first()
        store.entries() shouldBe mapOf("settings" to merged)
        dataStore.data.first()[stringPreferencesKey("settings_sync_foreign_json")] shouldBe null
    }

    @Test
    fun `a peer's mistyped setting isn't re-sent over at the next sync, and a later change here is`() = runTest {
        dataStore.edit { it[stringPreferencesKey("temperature_unit")] = "CELSIUS" }
        val peer = mapOf("settings" to mapOf("temperature_unit" to "b:true"))
        store.apply(store.entries(), peer, mark = "m1") shouldBe true

        // Second sync, nothing changed anywhere: this device has nothing new to record.
        store.entries() shouldBe peer
        store.apply(store.entries(), peer, mark = "m2") shouldBe true
        store.entries() shouldBe peer
        dataStore.data.first()[stringPreferencesKey("temperature_unit")] shouldBe "CELSIUS"

        // The user changes the setting here: that is a change for sync to send.
        dataStore.edit { it[stringPreferencesKey("temperature_unit")] = "FAHRENHEIT" }
        val edited = mapOf("settings" to mapOf("temperature_unit" to "s:FAHRENHEIT"))
        store.entries() shouldBe edited
        store.apply(store.entries(), edited, mark = "m3") shouldBe true
        store.entries() shouldBe edited
        val prefs = dataStore.data.first()
        prefs[stringPreferencesKey("settings_sync_foreign_json")] shouldBe null
        prefs[stringPreferencesKey("settings_sync_shadowed_json")] shouldBe null
        SettingsRepository(dataStore).preferences.first()
    }

    @Test
    fun `a peer's mistyped setting with nothing stored here is kept, not removed`() = runTest {
        val peer = mapOf("settings" to mapOf("time_format" to "i:24"))
        store.apply(store.entries(), peer, mark = "m1") shouldBe true
        store.entries() shouldBe peer
        store.apply(store.entries(), peer, mark = "m2") shouldBe true
        store.entries() shouldBe peer
        dataStore.data.first()[stringPreferencesKey("time_format")] shouldBe null
    }

    @Test
    fun `removing a setting here that a peer's mistyped value stands over is a change for sync`() = runTest {
        dataStore.edit { it[stringPreferencesKey("temperature_unit")] = "CELSIUS" }
        val peer = mapOf("settings" to mapOf("temperature_unit" to "b:true"))
        store.apply(store.entries(), peer, mark = "m1") shouldBe true
        store.apply(store.entries(), peer, mark = "m2") shouldBe true
        store.entries() shouldBe peer

        // Back to Auto: the key goes, and sync sees the removal.
        dataStore.edit { it.remove(stringPreferencesKey("temperature_unit")) }
        val removed = mapOf("settings" to emptyMap<String, String>())
        store.entries() shouldBe removed
        store.apply(store.entries(), removed, mark = "m3") shouldBe true
        store.entries() shouldBe removed
        store.apply(store.entries(), removed, mark = "m4") shouldBe true
        store.entries() shouldBe removed
        val prefs = dataStore.data.first()
        prefs[stringPreferencesKey("settings_sync_foreign_json")] shouldBe null
        prefs[stringPreferencesKey("settings_sync_shadowed_json")] shouldBe null
    }
}
