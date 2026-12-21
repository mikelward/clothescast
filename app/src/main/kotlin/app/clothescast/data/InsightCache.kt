package app.clothescast.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.clothescast.calendar.CalendarPermission
import app.clothescast.core.domain.model.CalendarEvent
import app.clothescast.core.domain.model.ConfidenceInfo
import app.clothescast.core.domain.model.DailyForecast
import app.clothescast.core.domain.model.DailyHistoryEntry
import app.clothescast.core.domain.model.EventKind
import app.clothescast.core.domain.model.ForecastConfidence
import app.clothescast.core.domain.model.ForecastPeriod
import app.clothescast.core.domain.model.ForecastSnapshot
import app.clothescast.core.domain.model.HourlyForecast
import app.clothescast.core.domain.model.Location
import app.clothescast.core.domain.model.PerModelHour
import app.clothescast.core.domain.model.PerModelHourly
import app.clothescast.core.domain.model.UserPreferences
import app.clothescast.core.domain.model.WeatherCondition
import app.clothescast.core.domain.repository.ForecastBundle
import app.clothescast.core.domain.usecase.DailyInsightResult
import app.clothescast.core.domain.usecase.DeriveInsight
import app.clothescast.core.domain.usecase.resolveNextPeriod
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * Persists the most recently captured upstream [ForecastSnapshot]s — the raw
 * weather bundle from Open-Meteo plus the calendar events we read off the
 * device — so consumers can re-derive an [app.clothescast.core.domain.model.Insight]
 * against the *current* [UserPreferences] at any time without re-fetching the
 * forecast. Caching at this layer (the upstream inputs) rather than at the
 * derived [Insight] layer means a settings change — clothes rules, default
 * top / bottom, delta threshold, clothes-mention mode, range / clothes format
 * — re-renders the Today screen, the Format settings page preview, the home-
 * screen widget, the cast surface and the MQTT payload in the same frame as
 * the dropdown closes, with no preservation / re-gating logic on the cache.
 *
 * Two slots:
 *  - [Slot.THIS_PERIOD] — the snapshot for the 12-hour window the user is
 *    currently in (daytime in the morning, tonight in the evening). The Today
 *    screen's pager surfaces this on page 1. May be a few hours old by the
 *    time the user opens the app — the period itself is still "this one",
 *    even if the bytes were captured at the period's start.
 *  - [Slot.NEXT_PERIOD] — the snapshot pre-captured for the next 12-hour window.
 *    The morning alarm pre-renders tonight (same date); the evening alarm
 *    pre-renders tomorrow's daytime. The Today screen's pager surfaces this
 *    on page 2 so the "next" card always reads the next 12 hours, never the
 *    previous one.
 *
 * The role-based naming keeps the pager logic trivial — page 1 derives from
 * [Slot.THIS_PERIOD], page 2 from [Slot.NEXT_PERIOD] — and decouples the cache
 * layout from the [ForecastPeriod] kind (which is recorded inside the stored
 * snapshot's [ForecastSnapshot.period]).
 *
 * The cache stores the full [ForecastBundle] (so the delta clause keeps its
 * yesterday data and the precip clause keeps its per-model series across a
 * settings-driven re-render) plus a minimal projection of
 * each [CalendarEvent] — start / end / allDay / a location-presence boolean —
 * matching the subset [app.clothescast.core.domain.usecase.RenderInsightSummary]
 * actually reads. Event titles and free-form location strings are
 * deliberately not persisted, keeping the on-disk privacy posture identical
 * to what the previous derived-insight cache held (see PRIVACY.md).
 *
 * The cache is intentionally a single slot per role — there's no historical
 * browsing planned, and bounding storage at 2 entries keeps the cost of
 * corruption (deserialization failure → drop and regenerate) trivial.
 */
class InsightCache(
    dataStore: DataStore<Preferences>,
    private val deriveInsight: DeriveInsight = DeriveInsight(),
    json: Json = Json { ignoreUnknownKeys = true },
    // Whether cached calendar events may still be used. Snapshots persist the
    // events captured while permission was granted; revoking READ_CALENDAR in
    // system settings isn't reflected in prefs, so DeriveInsight's
    // calendarEventMentionsActive gate can't catch it. When this returns false
    // every read drops the stale events, so a since-revoked event can't
    // resurface in re-derived prose, the Today screen, or the MQTT has_events
    // flag on a cache hit / replay before the next fetch clears the cache.
    // Non-destructive: the stored bytes keep their events, so re-granting
    // permission restores them on the next read.
    private val calendarEventsReadable: () -> Boolean = { true },
) : JsonPreferenceStore(dataStore, json) {

    /**
     * Which 12-hour window a snapshot occupies relative to the rendering
     * surface: the window the user is currently inside ([THIS_PERIOD], page 1
     * of the pager / the home-screen widget) or the upcoming one
     * ([NEXT_PERIOD], page 2). Stored in separate DataStore keys so the worker
     * can overwrite each independently.
     */
    enum class Slot { THIS_PERIOD, NEXT_PERIOD }

    /** Raw snapshot stored for page 1 — the 12-hour window the user is currently in. */
    val thisPeriod: Flow<ForecastSnapshot?> =
        dataStore.data.map { it.readSlot(THIS_PERIOD_KEY, LEGACY_THIS_PERIOD_V7_KEY)?.gateCalendarEvents() }

    /** Raw snapshot stored for page 2 — the pre-captured next 12-hour window. */
    val nextPeriod: Flow<ForecastSnapshot?> =
        dataStore.data.map { it.readSlot(NEXT_PERIOD_KEY, LEGACY_NEXT_PERIOD_V7_KEY)?.gateCalendarEvents() }

    // Drops cached calendar events when calendar access is no longer readable
    // (see [calendarEventsReadable]); a no-op when there are none or access is
    // intact. Applied on the raw [thisPeriod] / [nextPeriod] reads (so .first()
    // consumers — the worker, the Smart Home replay / has_events flag — re-check
    // per read) AND re-applied inside [deriveFlow]'s combine, so a long-lived
    // Today collector re-evaluates the gate when permission changes: the cache
    // DataStore doesn't re-emit on a permission change, but the resume path
    // ticks prefs (calendar_permission_recheck_tick), which recombines. Without
    // the combine-side re-check the collector would keep the snapshot it cached
    // while access was still granted, events and all.
    private fun ForecastSnapshot.gateCalendarEvents(): ForecastSnapshot =
        if (events.isEmpty() || calendarEventsReadable()) this else copy(events = emptyList())

    /**
     * Derives the [DailyInsightResult] for [slot] against [prefs] using the
     * latest cached snapshot. Re-emits whenever either input changes, so the
     * Today screen / Format settings preview / widget always render the current
     * prefs against the most recent weather data without anyone having to
     * re-trigger a recompute.
     */
    fun deriveFlow(
        slot: Slot,
        prefsFlow: Flow<UserPreferences>,
    ): Flow<DailyInsightResult?> {
        val snapshotFlow = when (slot) {
            Slot.THIS_PERIOD -> thisPeriod
            // Validate NEXT_PERIOD against THIS_PERIOD so a stale cached
            // sibling (e.g. from an earlier day when a refresh updated
            // THIS_PERIOD without reaching generatePairedInsight) falls back
            // to thisPeriod.followingPeriod() instead of surfacing stale data.
            Slot.NEXT_PERIOD -> combine(thisPeriod, nextPeriod) { primary, cachedNext ->
                primary?.resolveNextPeriod(cachedNext)
            }
        }
        return combine(snapshotFlow, prefsFlow) { snapshot, prefs ->
            // Re-check the calendar gate on every recombine, not just when the
            // cache DataStore emits — a permission revoke surfaces here as a
            // prefs (recheck-tick) emission against an unchanged snapshot.
            snapshot?.gateCalendarEvents()?.let { deriveInsight(it, prefs) }
        }
    }

    suspend fun store(slot: Slot, snapshot: ForecastSnapshot) {
        dataStore.edit {
            it.writeJson(keyFor(slot), snapshot.toDto())
            // A fresh capture supersedes whatever the pre-update build left
            // under the old key names; drop them so the read fallback can't
            // resurrect a stale snapshot and the orphaned bytes don't linger.
            it.remove(legacyKeyFor(slot))
            it.remove(LEGACY_V6_KEYS.getValue(slot))
        }
    }

    /**
     * The just-delivered insight matching [today] and [period], derived from
     * the cached snapshot against the supplied [prefs]. Returns null when the
     * THIS_PERIOD slot holds nothing matching. Used by the worker to dedup
     * "Fire insight now" debug taps against the same-day alarm — the second
     * call redelivers the cached snapshot instead of burning another fetch.
     *
     * Only the THIS_PERIOD slot is consulted; the NEXT_PERIOD slot is a
     * pre-capture that hasn't been delivered yet, and dedup-matching against
     * it would silently cause the morning alarm to redeliver yesterday-
     * evening's pre-cached Saturday-daytime insight instead of fetching a
     * fresh Saturday forecast.
     */
    suspend fun deliveredForToday(
        today: LocalDate,
        period: ForecastPeriod,
        prefs: UserPreferences,
        // The caller's window flavor for TONIGHT: true in the post-midnight
        // tail (the ongoing overnight), false for the coming night. A date +
        // period match alone can't tell the two apart — both anchor
        // bundle.today.date on the real current day — and they describe
        // different nights: a pre-dawn silent refresh leaves an
        // overnight=true snapshot in THIS_PERIOD, and without this check the
        // same evening's tonight alarm would dedup against it and redeliver
        // the night that ended this morning instead of fetching the coming
        // one.
        overnight: Boolean = false,
        // Forwarded to [DeriveInsight] so cache-hit deliveries (debug-tap
        // redelivery later in the day, alarm re-fires) emit the same
        // `delta:` diagnostic line a fresh fetch would. The 300-line
        // DiagLog ring buffer can evict the morning's original entry by
        // the time a same-day redelivery happens, so logging it again on
        // each delivery is the only way to keep the trail.
        diagLog: (String) -> Unit = {},
    ): DailyInsightResult? {
        val snapshot = thisPeriod.first() ?: return null
        if (snapshot.bundle.today.date != today ||
            snapshot.period != period ||
            snapshot.overnight != overnight
        ) {
            return null
        }
        return deriveInsight(snapshot, prefs, diagLog = diagLog)
    }

    suspend fun clear() {
        dataStore.edit {
            it.remove(THIS_PERIOD_KEY)
            it.remove(NEXT_PERIOD_KEY)
            it.remove(LEGACY_THIS_PERIOD_V7_KEY)
            it.remove(LEGACY_NEXT_PERIOD_V7_KEY)
            LEGACY_V6_KEYS.values.forEach { key -> it.remove(key) }
        }
    }

    private fun Preferences.readSlot(
        key: Preferences.Key<String>,
        legacyKey: Preferences.Key<String>,
    ): ForecastSnapshot? {
        // Fall back to the pre-update v7 payload when the live key is empty so
        // an app update doesn't blank the Today screen / widget until the next
        // fetch lands. The v7 shape decodes into the current DTO (the event
        // date fields default to null and materialise against the snapshot's
        // own date), so only the key name needs bridging.
        return decodeJson<ForecastSnapshot?>(this[key] ?: this[legacyKey], null) {
            json.decodeFromString<ForecastSnapshotDto>(it).toDomain()
        }
    }

    private fun keyFor(slot: Slot): Preferences.Key<String> =
        when (slot) {
            Slot.THIS_PERIOD -> THIS_PERIOD_KEY
            Slot.NEXT_PERIOD -> NEXT_PERIOD_KEY
        }

    private fun legacyKeyFor(slot: Slot): Preferences.Key<String> =
        when (slot) {
            Slot.THIS_PERIOD -> LEGACY_THIS_PERIOD_V7_KEY
            Slot.NEXT_PERIOD -> LEGACY_NEXT_PERIOD_V7_KEY
        }

    @Serializable
    private data class ForecastSnapshotDto(
        val bundle: ForecastBundleDto,
        val events: List<CalendarEventDto> = emptyList(),
        val location: LocationDto? = null,
        val period: String = ForecastPeriod.TODAY.name,
        val generatedAtEpochMillis: Long,
        val historicYesterday: DailyHistoryDto? = null,
        // Defaults false for payloads cached before the overnight feature.
        val overnight: Boolean = false,
    ) {
        fun toDomain(): ForecastSnapshot {
            val domainBundle = bundle.toDomain()
            return ForecastSnapshot(
                bundle = domainBundle,
                events = events.map { it.toDomain(fallbackDate = domainBundle.today.date) },
                location = location?.toDomain(),
                period = runCatching { ForecastPeriod.valueOf(period) }.getOrDefault(ForecastPeriod.TODAY),
                generatedAt = Instant.ofEpochMilli(generatedAtEpochMillis),
                historicYesterday = historicYesterday?.toDomain(),
                overnight = overnight,
            )
        }
    }

    @Serializable
    private data class DailyHistoryDto(
        val dateEpochDays: Long,
        val feelsLikeMinC: Double,
        val feelsLikeMaxC: Double,
    ) {
        fun toDomain(): DailyHistoryEntry = DailyHistoryEntry(
            date = LocalDate.ofEpochDay(dateEpochDays),
            feelsLikeMinC = feelsLikeMinC,
            feelsLikeMaxC = feelsLikeMaxC,
        )
    }

    @Serializable
    private data class ForecastBundleDto(
        val today: DailyForecastDto,
        val yesterday: DailyForecastDto,
        val confidence: ConfidenceInfoDto? = null,
        val perModelHourly: PerModelHourlyDto? = null,
        val tomorrowHourly: List<HourlyDto> = emptyList(),
        val tomorrow: DailyForecastDto? = null,
        val upcomingDays: List<DailyForecastDto> = emptyList(),
        val forecastZoneId: String? = null,
        val googleForecastFailed: Boolean = false,
    ) {
        fun toDomain(): ForecastBundle = ForecastBundle(
            today = today.toDomain(),
            yesterday = yesterday.toDomain(),
            confidence = confidence?.toDomain(),
            perModelHourly = perModelHourly?.toDomain(),
            tomorrowHourly = tomorrowHourly.map { it.toDomain() },
            tomorrow = tomorrow?.toDomain(),
            upcomingDays = upcomingDays.map { it.toDomain() },
            forecastZone = forecastZoneId?.let { runCatching { ZoneId.of(it) }.getOrNull() },
            googleForecastFailed = googleForecastFailed,
        )
    }

    @Serializable
    private data class DailyForecastDto(
        val dateEpochDays: Long,
        val temperatureMinC: Double,
        val temperatureMaxC: Double,
        val feelsLikeMinC: Double,
        val feelsLikeMaxC: Double,
        val precipitationProbabilityMaxPct: Double,
        val precipitationMmTotal: Double,
        val condition: String,
        val hourly: List<HourlyDto> = emptyList(),
    ) {
        fun toDomain(): DailyForecast = DailyForecast(
            date = LocalDate.ofEpochDay(dateEpochDays),
            temperatureMinC = temperatureMinC,
            temperatureMaxC = temperatureMaxC,
            feelsLikeMinC = feelsLikeMinC,
            feelsLikeMaxC = feelsLikeMaxC,
            precipitationProbabilityMaxPct = precipitationProbabilityMaxPct,
            precipitationMmTotal = precipitationMmTotal,
            condition = runCatching { WeatherCondition.valueOf(condition) }
                .getOrDefault(WeatherCondition.UNKNOWN),
            hourly = hourly.map { it.toDomain() },
        )
    }

    @Serializable
    private data class HourlyDto(
        val secondOfDay: Int,
        val temperatureC: Double,
        val feelsLikeC: Double,
        val precipitationProbabilityPct: Double,
        val condition: String,
        val precipitationMm: Double = 0.0,
        val windSpeedKmh: Double? = null,
        val windGustKmh: Double? = null,
        val uvIndex: Double? = null,
    ) {
        fun toDomain(): HourlyForecast = HourlyForecast(
            time = LocalTime.ofSecondOfDay(secondOfDay.toLong()),
            temperatureC = temperatureC,
            feelsLikeC = feelsLikeC,
            precipitationProbabilityPct = precipitationProbabilityPct,
            condition = runCatching { WeatherCondition.valueOf(condition) }
                .getOrDefault(WeatherCondition.UNKNOWN),
            precipitationMm = precipitationMm,
            windSpeedKmh = windSpeedKmh,
            windGustKmh = windGustKmh,
            uvIndex = uvIndex,
        )
    }

    @Serializable
    private data class ConfidenceInfoDto(
        val level: String,
        val tempSpreadC: Double,
        val precipSpreadPp: Double,
        val modelsConsulted: List<String>,
    ) {
        fun toDomain(): ConfidenceInfo = ConfidenceInfo(
            level = runCatching { ForecastConfidence.valueOf(level) }
                .getOrDefault(ForecastConfidence.MEDIUM),
            tempSpreadC = tempSpreadC,
            precipSpreadPp = precipSpreadPp,
            modelsConsulted = modelsConsulted,
        )
    }

    @Serializable
    private data class PerModelHourlyDto(
        val byModel: Map<String, List<PerModelHourDto>>,
    ) {
        fun toDomain(): PerModelHourly? {
            val out = LinkedHashMap<String, List<PerModelHour>>(byModel.size)
            for ((model, hours) in byModel) {
                val converted = ArrayList<PerModelHour>(hours.size)
                for (dto in hours) converted += dto.toDomain() ?: return null
                out[model] = converted
            }
            return PerModelHourly(byModel = out)
        }
    }

    @Serializable
    private data class PerModelHourDto(
        // Per-entry date so the bundle's full per-model series (today + tomorrow,
        // up to 48 h depending on the upstream window) survives the round-trip
        // intact. Pairing every entry with a single `forDate` would alias
        // tomorrow's pre-dawn hours onto today's date and break tonight's
        // wrap-past-midnight slice in [DeriveInsight].
        val dateEpochDays: Long,
        val secondOfDay: Int,
        val apparentTemperatureC: Double,
        val temperatureC: Double? = null,
        val precipitationProbabilityPct: Double? = null,
        val precipitationMm: Double? = null,
        val windSpeedKmh: Double? = null,
        val windGustKmh: Double? = null,
        val relativeHumidityPct: Double? = null,
        val cloudCoverPct: Double? = null,
        val shortwaveRadiationWm2: Double? = null,
        val sunshineDurationSec: Double? = null,
        val uvIndex: Double? = null,
        val conditionName: String? = null,
    ) {
        fun toDomain(): PerModelHour? {
            val airTemp = temperatureC ?: return null
            return PerModelHour(
                time = LocalDateTime.of(
                    LocalDate.ofEpochDay(dateEpochDays),
                    LocalTime.ofSecondOfDay(secondOfDay.toLong()),
                ),
                apparentTemperatureC = apparentTemperatureC,
                temperatureC = airTemp,
                precipitationProbabilityPct = precipitationProbabilityPct,
                precipitationMm = precipitationMm,
                windSpeedKmh = windSpeedKmh,
                windGustKmh = windGustKmh,
                relativeHumidityPct = relativeHumidityPct,
                cloudCoverPct = cloudCoverPct,
                shortwaveRadiationWm2 = shortwaveRadiationWm2,
                sunshineDurationSec = sunshineDurationSec,
                uvIndex = uvIndex,
                condition = conditionName?.let {
                    runCatching { WeatherCondition.valueOf(it) }.getOrNull()
                },
            )
        }
    }

    @Serializable
    private data class LocationDto(
        val latitude: Double,
        val longitude: Double,
        val displayName: String? = null,
        val countryCode: String? = null,
        val addressDetail: String? = null,
        // Kept so a same-day redelivery from this cache still knows the
        // forecast followed a mocked fix and skips the daily-history write.
        // Defaults false for payloads cached before the field existed.
        val isMock: Boolean = false,
    ) {
        fun toDomain(): Location = Location(
            latitude = latitude,
            longitude = longitude,
            displayName = displayName,
            countryCode = countryCode,
            addressDetail = addressDetail,
            isMock = isMock,
        )
    }

    /**
     * Minimal projection of [CalendarEvent] for on-disk persistence: only the
     * fields `RenderInsightSummary` actually consults — `start`, `end`, `allDay`,
     * and a `hasLocation` *presence* flag — survive the round-trip. Each
     * endpoint is stored as a date + second-of-day pair, mirroring
     * [PerModelHourDto], so a midnight-crossing event round-trips with its end
     * on the next date and tomorrow's pre-dawn events keep their date.
     *
     * The date fields default to null so the time-only v7 payload (written by
     * pre-update builds) still decodes; materialisation then infers the dates
     * from the snapshot's own day — see [toDomain]. v8 writers always populate
     * them.
     *
     * Titles and free-form location strings are deliberately dropped, matching
     * the privacy posture of the previous derived-insight cache (which stored
     * `CalendarExtrasClause(item: String)` — a garment name, never the event
     * title). The renderer's only reads of `location` are presence checks
     * (`!it.location.isNullOrBlank()`), so on materialisation we surface a
     * placeholder `"x"` when `hasLocation == true` and `null` otherwise; titles
     * collapse to an empty string for the same reason. See PRIVACY.md.
     */
    @Serializable
    private data class CalendarEventDto(
        val startDateEpochDays: Long? = null,
        val startSecondOfDay: Int,
        val endDateEpochDays: Long? = null,
        val endSecondOfDay: Int,
        val allDay: Boolean = false,
        val hasLocation: Boolean = false,
    ) {
        /**
         * [fallbackDate] stands in for the date fields a v7 payload lacks: the
         * start lands on the snapshot's own day, and the end rolls to the next
         * day when its time-of-day precedes the start's (a 21:00–00:30 gig).
         * Best effort — v7 never recorded the real dates — and only consulted
         * until the first post-update fetch rewrites the slot in v8 form.
         */
        fun toDomain(fallbackDate: LocalDate): CalendarEvent {
            val startDate = startDateEpochDays?.let(LocalDate::ofEpochDay) ?: fallbackDate
            val endDate = endDateEpochDays?.let(LocalDate::ofEpochDay)
                ?: if (endSecondOfDay < startSecondOfDay) startDate.plusDays(1) else startDate
            return CalendarEvent(
                title = "",
                start = LocalDateTime.of(startDate, LocalTime.ofSecondOfDay(startSecondOfDay.toLong())),
                end = LocalDateTime.of(endDate, LocalTime.ofSecondOfDay(endSecondOfDay.toLong())),
                location = if (hasLocation) PLACEHOLDER_LOCATION else null,
                allDay = allDay,
                kind = EventKind.NORMAL,
                ownerAccount = null,
            )
        }
    }

    private fun ForecastSnapshot.toDto(): ForecastSnapshotDto = ForecastSnapshotDto(
        bundle = bundle.toDto(),
        events = events.map { it.toDto() },
        location = location?.let {
            LocationDto(it.latitude, it.longitude, it.displayName, it.countryCode, it.addressDetail, it.isMock)
        },
        period = period.name,
        generatedAtEpochMillis = generatedAt.toEpochMilli(),
        historicYesterday = historicYesterday?.let {
            DailyHistoryDto(
                dateEpochDays = it.date.toEpochDay(),
                feelsLikeMinC = it.feelsLikeMinC,
                feelsLikeMaxC = it.feelsLikeMaxC,
            )
        },
        overnight = overnight,
    )

    private fun ForecastBundle.toDto(): ForecastBundleDto = ForecastBundleDto(
        today = today.toDto(),
        yesterday = yesterday.toDto(),
        confidence = confidence?.toDto(),
        perModelHourly = perModelHourly?.toDto(),
        tomorrowHourly = tomorrowHourly.map { it.toDto() },
        tomorrow = tomorrow?.toDto(),
        upcomingDays = upcomingDays.map { it.toDto() },
        forecastZoneId = forecastZone?.id,
        googleForecastFailed = googleForecastFailed,
    )

    private fun DailyForecast.toDto(): DailyForecastDto = DailyForecastDto(
        dateEpochDays = date.toEpochDay(),
        temperatureMinC = temperatureMinC,
        temperatureMaxC = temperatureMaxC,
        feelsLikeMinC = feelsLikeMinC,
        feelsLikeMaxC = feelsLikeMaxC,
        precipitationProbabilityMaxPct = precipitationProbabilityMaxPct,
        precipitationMmTotal = precipitationMmTotal,
        condition = condition.name,
        hourly = hourly.map { it.toDto() },
    )

    private fun HourlyForecast.toDto(): HourlyDto = HourlyDto(
        secondOfDay = time.toSecondOfDay(),
        temperatureC = temperatureC,
        feelsLikeC = feelsLikeC,
        precipitationProbabilityPct = precipitationProbabilityPct,
        condition = condition.name,
        precipitationMm = precipitationMm,
        windSpeedKmh = windSpeedKmh,
        windGustKmh = windGustKmh,
        uvIndex = uvIndex,
    )

    private fun ConfidenceInfo.toDto(): ConfidenceInfoDto = ConfidenceInfoDto(
        level = level.name,
        tempSpreadC = tempSpreadC,
        precipSpreadPp = precipSpreadPp,
        modelsConsulted = modelsConsulted,
    )

    private fun PerModelHourly.toDto(): PerModelHourlyDto = PerModelHourlyDto(
        byModel = byModel.mapValues { (_, hours) -> hours.map { it.toDto() } },
    )

    private fun PerModelHour.toDto(): PerModelHourDto = PerModelHourDto(
        dateEpochDays = time.toLocalDate().toEpochDay(),
        secondOfDay = time.toLocalTime().toSecondOfDay(),
        apparentTemperatureC = apparentTemperatureC,
        temperatureC = temperatureC,
        precipitationProbabilityPct = precipitationProbabilityPct,
        precipitationMm = precipitationMm,
        windSpeedKmh = windSpeedKmh,
        windGustKmh = windGustKmh,
        relativeHumidityPct = relativeHumidityPct,
        cloudCoverPct = cloudCoverPct,
        shortwaveRadiationWm2 = shortwaveRadiationWm2,
        sunshineDurationSec = sunshineDurationSec,
        uvIndex = uvIndex,
        conditionName = condition?.name,
    )

    private fun CalendarEvent.toDto(): CalendarEventDto = CalendarEventDto(
        startDateEpochDays = start.toLocalDate().toEpochDay(),
        startSecondOfDay = start.toLocalTime().toSecondOfDay(),
        endDateEpochDays = end.toLocalDate().toEpochDay(),
        endSecondOfDay = end.toLocalTime().toSecondOfDay(),
        allDay = allDay,
        hasLocation = !location.isNullOrBlank(),
    )

    companion object {
        // Bumped to v7 with the schema switch from a derived `Insight` payload
        // to the raw `ForecastSnapshot` (bundle + minimal events) it's derived
        // from. Bumped to v8 when `CalendarEventDto` gained per-endpoint dates
        // for the LocalDateTime event model. The v7→v8 bump originally dropped
        // the cache to null on first read after an update, blanking the Today
        // screen and widget until the next fetch — slow or offline networks
        // made that gap user-visible — so reads now fall back to the v7 keys
        // (see `readSlot`) and stores/clears retire them. Future schema changes
        // should prefer defaulted fields over a key bump where possible; if a
        // bump is unavoidable, bridge the old key the same way.
        private val THIS_PERIOD_KEY = stringPreferencesKey("this_period_snapshot_v8")
        private val NEXT_PERIOD_KEY = stringPreferencesKey("next_period_snapshot_v8")
        private val LEGACY_THIS_PERIOD_V7_KEY = stringPreferencesKey("this_period_snapshot_v7")
        private val LEGACY_NEXT_PERIOD_V7_KEY = stringPreferencesKey("next_period_snapshot_v7")

        // v6 held the old derived-`Insight` shape — not decodable into the
        // snapshot DTO, so never read; removed on store/clear purely so the
        // orphaned bytes don't sit in the DataStore file forever.
        private val LEGACY_V6_KEYS = mapOf(
            Slot.THIS_PERIOD to stringPreferencesKey("this_period_insight_v6"),
            Slot.NEXT_PERIOD to stringPreferencesKey("next_period_insight_v6"),
        )

        // Surfaced on materialisation when the cached event had a location
        // string at fetch time. The renderer's only read of `location` is a
        // presence check (`!isNullOrBlank()`), so the placeholder content
        // never reaches prose, and dropping the real string on disk keeps
        // the on-disk privacy posture at parity with the previous derived-
        // insight cache.
        private const val PLACEHOLDER_LOCATION = "x"

        fun create(
            context: Context,
            deriveInsight: DeriveInsight = DeriveInsight(),
        ): InsightCache = InsightCache(
            context.insightDataStore,
            deriveInsight,
            calendarEventsReadable = { CalendarPermission.isGranted(context) },
        )
    }
}

private val Context.insightDataStore: DataStore<Preferences> by preferencesDataStore(name = "insight_cache")
