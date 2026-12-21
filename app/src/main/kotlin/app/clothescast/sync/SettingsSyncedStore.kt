package app.clothescast.sync

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import app.clothescast.core.data.sync.SyncedStore
import app.clothescast.diag.DiagLog
import com.mikelward.androidlog.safe
import kotlin.reflect.KClass
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * The settings DataStore as sync sees it (docs/settings-sync.md): one entry per synced setting, by its
 * preference key, in kind [KIND]. Only [SYNCED_KEYS] leave the device: never the location, calendar
 * choices, keys, the delivery schedule, or what belongs to one device (text size, the TTS engine and
 * device voice, Cast and MQTT, dismissed cards, consent). A value is its type and text ("b:true"), so
 * a setting comes back as the type it was stored as.
 */
internal class SettingsSyncedStore(private val dataStore: DataStore<Preferences>) : SyncedStore {
    override val kinds: List<String> = listOf(KIND)

    override suspend fun entries(): Map<String, Map<String, String>> = mapOf(KIND to entriesOf(dataStore.data.first()))

    override suspend fun apply(
        expected: Map<String, Map<String, String>>,
        merged: Map<String, Map<String, String>>,
        mark: String,
    ): Boolean {
        var applied = false
        dataStore.edit { prefs ->
            // Only while the settings still hold what the sync compared: a change made meanwhile is
            // taken in by the next sync rather than undone.
            val current = entriesOf(prefs.asMap())
            if (current != expected[KIND].orEmpty()) return@edit
            val target = merged[KIND].orEmpty()
            for (id in current.keys - target.keys) {
                if (id !in SYNCED_KEYS) continue
                prefs.asMap().keys.firstOrNull { it.name == id }?.let { prefs.remove(it) }
            }
            // A setting held only for a newer build until now ([adoptForeign]) is written too.
            val present = prefs.asMap().keys.mapTo(HashSet()) { it.name }
            for ((id, value) in target) {
                if (id in SYNCED_KEYS && (current[id] != value || id !in present)) put(prefs, id, value)
            }
            // A newer build's settings, and a known setting sent as a type this build doesn't store it as:
            // kept as they came, never applied here, so this device neither loses nor removes them
            // (docs/settings-sync.md *Merge*).
            val foreign = target.filter { (id, value) -> id !in SYNCED_KEYS || !fitsType(id, value) }
            setForeign(prefs, foreign)
            // For a mistyped one, the readable local value it stands over, so sync keeps sending the
            // peer's value until the user changes this setting here ([entriesOf]).
            val local = localEntriesOf(prefs.asMap())
            val oldShadowed = shadowedOf(prefs.asMap())
            setShadowed(
                prefs,
                foreign.keys.filter { it in SYNCED_KEYS }.associateWith { id ->
                    oldShadowed[id]?.takeIf { current[id] == foreign[id] } ?: local[id].orEmpty()
                },
            )
            prefs[MARK] = mark
            applied = true
        }
        return applied
    }

    override suspend fun mark(): String? = dataStore.data.first()[MARK]

    /**
     * Moves settings kept for a newer build ([FOREIGN]) that this build now knows into the settings
     * themselves, where the setting isn't already set here: after an update, before the next sync. What
     * sync sees ([entries]) is the same before and after.
     */
    suspend fun adoptForeign() {
        dataStore.edit { prefs ->
            val foreign = foreignOf(prefs.asMap())
            val known = foreign.filter { (id, value) -> id in SYNCED_KEYS && fitsType(id, value) }
            if (known.isEmpty()) return@edit
            val present = prefs.asMap().keys.mapTo(HashSet()) { it.name }
            for ((id, value) in known) if (id !in present) put(prefs, id, value)
            setForeign(prefs, foreign - known.keys)
            setShadowed(prefs, shadowedOf(prefs.asMap()) - known.keys)
            DiagLog.i(TAG, "Took in %s setting(s) synced by a newer build", known.size)
        }
    }

    override fun understood(kind: String, value: String): Boolean = decode(value) != null

    override fun same(kind: String, a: String, b: String): Boolean = a == b

    private fun put(prefs: androidx.datastore.preferences.core.MutablePreferences, id: String, value: String) {
        val typed = decode(value)
        if (typed != null && SYNCED_TYPES[id] != typed::class) {
            // Stored under this build's key type, it would make the settings unreadable.
            DiagLog.d(TAG, "Synced setting %s has a type this build doesn't store; not applied", safe(id))
            return
        }
        when (typed) {
            is Typed.Str -> prefs[stringPreferencesKey(id)] = typed.value
            is Typed.Bool -> prefs[booleanPreferencesKey(id)] = typed.value
            is Typed.Int32 -> prefs[intPreferencesKey(id)] = typed.value
            is Typed.Int64 -> prefs[longPreferencesKey(id)] = typed.value
            is Typed.Float32 -> prefs[floatPreferencesKey(id)] = typed.value
            is Typed.Float64 -> prefs[doublePreferencesKey(id)] = typed.value
            is Typed.StrSet -> prefs[stringSetPreferencesKey(id)] = typed.value
            // Not this build's to write; understood() kept it out of the merge already.
            null -> Unit
        }
    }

    internal sealed interface Typed {
        data class Str(val value: String) : Typed
        data class Bool(val value: Boolean) : Typed
        data class Int32(val value: Int) : Typed
        data class Int64(val value: Long) : Typed
        data class Float32(val value: Float) : Typed
        data class Float64(val value: Double) : Typed
        data class StrSet(val value: Set<String>) : Typed
    }

    companion object {
        const val KIND = "settings"
        private const val TAG = "SettingsSync"

        /** Written with each sync's result ([SyncedStore.mark]); never synced itself. */
        private val MARK = stringPreferencesKey("settings_sync_mark")

        /**
         * Synced settings this build doesn't know (a newer build's), as a JSON map of id to value: synced
         * on as they came, so they aren't taken for removed, and never read as settings here.
         */
        private val FOREIGN = stringPreferencesKey("settings_sync_foreign_json")
        private val foreignSerializer = MapSerializer(String.serializer(), String.serializer())

        private fun foreignOf(prefs: Map<Preferences.Key<*>, Any>): Map<String, String> {
            val text = prefs[FOREIGN] as? String ?: return emptyMap()
            return try {
                Json.decodeFromString(foreignSerializer, text)
            } catch (e: SerializationException) {
                // Only this class writes it; a broken copy is dropped and the next sync brings them back.
                DiagLog.w(TAG, "Newer build's synced settings unreadable (%s)", e.javaClass.simpleName)
                emptyMap()
            } catch (e: IllegalArgumentException) {
                DiagLog.w(TAG, "Newer build's synced settings unreadable (%s)", e.javaClass.simpleName)
                emptyMap()
            }
        }

        private fun setForeign(prefs: androidx.datastore.preferences.core.MutablePreferences, foreign: Map<String, String>) {
            if (foreign.isEmpty()) prefs.remove(FOREIGN) else prefs[FOREIGN] = Json.encodeToString(foreignSerializer, foreign.toSortedMap())
        }

        /**
         * For each known setting a peer sent as another type (held in [FOREIGN]), the encoded local value
         * it was kept over ("" when there was none). While the local value is still that, sync sees the
         * peer's value; once the user changes it, sync sees the change.
         */
        private val SHADOWED = stringPreferencesKey("settings_sync_shadowed_json")

        private fun shadowedOf(prefs: Map<Preferences.Key<*>, Any>): Map<String, String> {
            val text = prefs[SHADOWED] as? String ?: return emptyMap()
            return try {
                Json.decodeFromString(foreignSerializer, text)
            } catch (e: SerializationException) {
                // Only this class writes it; without it the local value shows, as before the peer's arrived.
                DiagLog.w(TAG, "Shadowed synced settings unreadable (%s)", e.javaClass.simpleName)
                emptyMap()
            } catch (e: IllegalArgumentException) {
                DiagLog.w(TAG, "Shadowed synced settings unreadable (%s)", e.javaClass.simpleName)
                emptyMap()
            }
        }

        private fun setShadowed(prefs: androidx.datastore.preferences.core.MutablePreferences, shadowed: Map<String, String>) {
            if (shadowed.isEmpty()) prefs.remove(SHADOWED) else prefs[SHADOWED] = Json.encodeToString(foreignSerializer, shadowed.toSortedMap())
        }

        /**
         * The settings that follow the user to each signed-in device (maintainer, 2026-12-18: units,
         * formats and clothes rules sync; the schedule stays per device). Anything not listed stays.
         */
        val SYNCED_KEYS: Set<String> get() = SYNCED_TYPES.keys

        /**
         * Each synced setting with the type SettingsRepository stores it as. A peer's value of another
         * type (a build where the setting changed type) is kept for that build, never written here,
         * where it would make the settings unreadable.
         */
        internal val SYNCED_TYPES: Map<String, KClass<out Typed>> = buildMap {
            fun put(type: KClass<out Typed>, vararg ids: String) = ids.forEach { put(it, type) }
            // Units, language and look.
            put(
                Typed.Str::class,
                "region", "temperature_unit", "wind_speed_unit", "distance_unit", "time_format",
                "theme_mode", "color_palette", "home_section_order_json",
            )
            // Clothes.
            put(
                Typed.Str::class,
                "clothes_rules_json", "default_top", "default_bottom", "rain_accessory",
                "outfit_top_colors_json", "outfit_bottom_colors_json", "outfit_hands_colors_json",
                "outfit_carried_colors_json", "outfit_outer_colors_json", "outfit_head_colors_json",
            )
            // What the forecast says (Format).
            put(
                Typed.Str::class,
                "clothes_mention_mode", "insight_range_format",
                "insight_clothes_format", "insight_bottoms_format", "insight_accessories_format",
                "insight_precip_time_format", "insight_period_preamble", "insight_wear_preamble",
                "insight_delta_format",
            )
            put(Typed.Bool::class, "omit_temperature_range")
            put(Typed.Float64::class, "insight_delta_threshold_c")
            // Voice style (the engine and device voice belong to the device).
            put(Typed.Str::class, "gemini_voice", "tts_style", "voice_locale")
            // Forecasters and alerts.
            put(Typed.StrSet::class, "forecast_models")
            put(Typed.Bool::class, "google_forecast", "weather_alerts")
            put(Typed.Str::class, "forecaster_color_slots_json", "weather_alerts_notify_level")
            // Holidays (public holidays only, never the calendar).
            put(Typed.StrSet::class, "holiday_overrides", "holiday_country_overrides")
            put(
                Typed.Bool::class,
                "holiday_country_home", "holiday_country_current",
                "holiday_country_global", "holiday_country_funny", "holiday_country_christian",
                "holiday_country_orthodox", "holiday_country_all",
            )
        }

        /** Whether [value] decodes as the type this build stores setting [id] as. */
        private fun fitsType(id: String, value: String): Boolean =
            decode(value)?.let { SYNCED_TYPES[id] == it::class } ?: false

        /** The synced entries and the sync mark, as they change: what tells a user's edit from a sync's write. */
        fun observe(dataStore: DataStore<Preferences>): Flow<Pair<Map<String, String>, String?>> =
            dataStore.data.map { entriesOf(it) to it[MARK] }.distinctUntilChanged()

        private fun entriesOf(prefs: Preferences): Map<String, String> = entriesOf(prefs.asMap())

        private fun entriesOf(prefs: Map<Preferences.Key<*>, Any>): Map<String, String> {
            val foreign = foreignOf(prefs)
            val local = localEntriesOf(prefs)
            val shadowed = shadowedOf(prefs).filterKeys { it in foreign }
            val out = sortedMapOf<String, String>()
            // A newer build's settings as they came; one this build now knows only until it's set here
            // (adoptForeign), so an update never reads as the setting removed.
            out.putAll(foreign - shadowed.keys)
            // What's stored here, set or removed, is the setting...
            out.putAll(local)
            // ...except that a peer's value of another type stands for it while the local value is still
            // the one it was kept over ([SHADOWED]).
            for ((id, kept) in shadowed) {
                if (local[id].orEmpty() == kept) out[id] = foreign.getValue(id)
            }
            return out
        }

        /** The synced settings as stored here, encoded. */
        private fun localEntriesOf(prefs: Map<Preferences.Key<*>, Any>): Map<String, String> {
            val out = HashMap<String, String>()
            for ((key, value) in prefs) {
                if (key.name !in SYNCED_KEYS) continue
                encode(value)?.let { out[key.name] = it }
            }
            return out
        }

        private val setJson = Json
        private val setSerializer = ListSerializer(String.serializer())

        internal fun encode(value: Any): String? = when (value) {
            is String -> "s:$value"
            is Boolean -> "b:$value"
            is Int -> "i:$value"
            is Long -> "l:$value"
            is Float -> "f:$value"
            is Double -> "d:$value"
            is Set<*> -> "ss:" + setJson.encodeToString(setSerializer, value.map { it.toString() }.sorted())
            else -> null
        }

        internal fun decode(value: String): Typed? {
            val type = value.substringBefore(':', missingDelimiterValue = "")
            val text = value.substringAfter(':', missingDelimiterValue = "")
            if (type.isEmpty()) return null
            return when (type) {
                "s" -> Typed.Str(text)
                "b" -> text.toBooleanStrictOrNull()?.let(Typed::Bool)
                "i" -> text.toIntOrNull()?.let(Typed::Int32)
                "l" -> text.toLongOrNull()?.let(Typed::Int64)
                "f" -> text.toFloatOrNull()?.let(Typed::Float32)
                "d" -> text.toDoubleOrNull()?.let(Typed::Float64)
                "ss" -> try {
                    Typed.StrSet(setJson.decodeFromString(setSerializer, text).toSet())
                } catch (e: SerializationException) {
                    // A shape this build can't read: a newer build's value, kept for that build.
                    DiagLog.d(TAG, "Synced set unreadable (%s)", e.javaClass.simpleName)
                    null
                } catch (e: IllegalArgumentException) {
                    DiagLog.d(TAG, "Synced set unreadable (%s)", e.javaClass.simpleName)
                    null
                }
                else -> null
            }
        }
    }
}
