package app.clothescast.widget

import android.content.Context
import android.os.Build
import android.os.SystemClock
import androidx.annotation.RequiresApi
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import app.clothescast.ClothesCastApplication
import app.clothescast.core.domain.model.BandClause
import app.clothescast.core.domain.model.ClothesRule
import app.clothescast.core.domain.model.DailyForecast
import app.clothescast.core.domain.model.DeliveryMode
import app.clothescast.core.domain.model.ForecastPeriod
import app.clothescast.core.domain.model.HourlyForecast
import app.clothescast.core.domain.model.Insight
import app.clothescast.core.domain.model.InsightSummary
import app.clothescast.core.domain.model.OutfitSuggestion
import app.clothescast.core.domain.model.Schedule
import app.clothescast.core.domain.model.TemperatureBand
import app.clothescast.core.domain.model.TemperatureUnit
import app.clothescast.core.domain.model.UserPreferences
import app.clothescast.core.domain.model.WeatherCondition
import app.clothescast.core.domain.model.WindSpeedUnit
import app.clothescast.diag.DiagLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.reflect.KClass

/**
 * Snapshot of every input that can change what the widget-picker previews show:
 * the widget-relevant settings plus the cached forecast's identity. Used to
 * dedup [GlanceAppWidgetManager.setWidgetPreviews] calls so repeated refreshes
 * or process restarts don't burn Android 15+'s preview rate limit.
 */
internal data class WidgetPreviewFingerprint(
    val inputs: WidgetInputs,
    val snapshotGeneratedAt: Instant?,
    val snapshotPeriod: ForecastPeriod?,
    val snapshotOvernight: Boolean?,
    val snapshotDate: LocalDate?,
)

/** Outcome of one [WidgetPreviewCoordinator.publishIfNeeded] attempt. */
internal enum class WidgetPreviewPublishOutcome {
    /** API < 35: static `android:previewImage` drawables are used instead. */
    UNSUPPORTED_API,

    /** Every receiver's fingerprint was unchanged within [WidgetPreviewCoordinator.minRefreshIntervalMs]. */
    SKIPPED_UNCHANGED,

    /** Every pending receiver is still inside its rate-limit backoff window. */
    RATE_LIMITED_BACKOFF,

    /** At least one receiver was rate-limited by the platform (others still ran). */
    RATE_LIMITED,

    /** Every due widget receiver's preview was published. */
    PUBLISHED,

    /** At least one receiver threw (others still ran; failed receivers will retry). */
    PARTIAL_FAILURE,
}

/**
 * Coordinates publishing Glance-generated widget previews to the Android 15+
 * (API 35+) widget picker.
 *
 * Android rate-limits `AppWidgetManager.setWidgetPreview` per provider, so this
 * coordinator:
 *  - No-ops on API < 35 (where static `android:previewImage` drawables apply).
 *  - Serializes calls behind a [Mutex].
 *  - Tracks each receiver's last published [WidgetPreviewFingerprint], publish
 *    timestamp, and rate-limit backoff independently so one failing or
 *    rate-limited provider neither blocks other providers nor forces already-
 *    published providers to spend quota again on retry.
 */
internal class WidgetPreviewCoordinator(
    private val sdkInt: Int = Build.VERSION.SDK_INT,
    private val elapsedMs: () -> Long = SystemClock::elapsedRealtime,
    private val minRefreshIntervalMs: Long = DEFAULT_MIN_REFRESH_INTERVAL_MS,
    private val rateLimitBackoffMs: Long = DEFAULT_RATE_LIMIT_BACKOFF_MS,
    private val perProviderTimeoutMs: Long = DEFAULT_PER_PROVIDER_TIMEOUT_MS,
    private val receivers: List<Pair<String, KClass<out GlanceAppWidgetReceiver>>> =
        CLOTHESCAST_WIDGET_KINDS.map { it.label to it.receiver.kotlin },
    private val logWarning: (Throwable?, String, Array<out Any?>) -> Unit = { throwable, msg, args ->
        if (throwable != null) {
            DiagLog.w(TAG, throwable, msg, *args)
        } else {
            DiagLog.w(TAG, msg, *args)
        }
    },
    private val publish: suspend (KClass<out GlanceAppWidgetReceiver>) -> Int,
) {
    private class ReceiverState(
        var lastPublishedFingerprint: WidgetPreviewFingerprint? = null,
        var lastPublishedAtMs: Long? = null,
        var rateLimitedUntilMs: Long? = null,
    )

    private val mutex = Mutex()
    private val states = mutableMapOf<KClass<out GlanceAppWidgetReceiver>, ReceiverState>()

    suspend fun publishIfNeeded(fingerprint: WidgetPreviewFingerprint): WidgetPreviewPublishOutcome {
        if (sdkInt < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            return WidgetPreviewPublishOutcome.UNSUPPORTED_API
        }
        return mutex.withLock {
            var anyPublished = false
            var anyRateLimited = false
            var anyFailure = false
            var anyBackedOff = false

            for ((label, receiver) in receivers) {
                val state = states.getOrPut(receiver) { ReceiverState() }
                val now = elapsedMs()
                val backoffUntil = state.rateLimitedUntilMs
                if (backoffUntil != null && now < backoffUntil) {
                    anyBackedOff = true
                    continue
                }
                val lastAt = state.lastPublishedAtMs
                if (state.lastPublishedFingerprint == fingerprint &&
                    lastAt != null &&
                    (now - lastAt) < minRefreshIntervalMs
                ) {
                    continue
                }

                val result = try {
                    withTimeout(perProviderTimeoutMs) {
                        publish(receiver)
                    }
                } catch (t: TimeoutCancellationException) {
                    anyFailure = true
                    logWarning(
                        t,
                        "%s widget preview publish timed out after %sms.",
                        arrayOf<Any?>(label, perProviderTimeoutMs),
                    )
                    continue
                } catch (c: CancellationException) {
                    throw c
                } catch (t: Throwable) {
                    anyFailure = true
                    logWarning(t, "%s widget preview publish failed.", arrayOf(label))
                    continue
                }

                if (result == GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_RATE_LIMITED) {
                    anyRateLimited = true
                    state.rateLimitedUntilMs = elapsedMs() + rateLimitBackoffMs
                    logWarning(
                        null,
                        "%s widget preview publish rate-limited by platform; backing off.",
                        arrayOf(label),
                    )
                } else {
                    anyPublished = true
                    state.lastPublishedFingerprint = fingerprint
                    state.lastPublishedAtMs = elapsedMs()
                    state.rateLimitedUntilMs = null
                }
            }

            when {
                anyFailure -> WidgetPreviewPublishOutcome.PARTIAL_FAILURE
                anyRateLimited -> WidgetPreviewPublishOutcome.RATE_LIMITED
                anyPublished -> WidgetPreviewPublishOutcome.PUBLISHED
                anyBackedOff -> WidgetPreviewPublishOutcome.RATE_LIMITED_BACKOFF
                else -> WidgetPreviewPublishOutcome.SKIPPED_UNCHANGED
            }
        }
    }

    companion object {
        const val DEFAULT_MIN_REFRESH_INTERVAL_MS: Long = 6L * 60 * 60 * 1000
        const val DEFAULT_RATE_LIMIT_BACKOFF_MS: Long = 6L * 60 * 60 * 1000
        const val DEFAULT_PER_PROVIDER_TIMEOUT_MS: Long = 15_000L
    }
}

private val previewCoordinatorLock = Any()

@Volatile
private var sharedPreviewCoordinator: WidgetPreviewCoordinator? = null

@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
private fun previewCoordinator(context: Context): WidgetPreviewCoordinator {
    val existing = sharedPreviewCoordinator
    if (existing != null) return existing
    return synchronized(previewCoordinatorLock) {
        sharedPreviewCoordinator ?: WidgetPreviewCoordinator(
            publish = { receiver ->
                GlanceAppWidgetManager(context.applicationContext).setWidgetPreviews(receiver)
            },
        ).also { sharedPreviewCoordinator = it }
    }
}

/**
 * Publishes live widget-picker previews on Android 15+ (API 35+) when the
 * cached forecast or widget-relevant settings have changed. Runs even when zero
 * widgets are placed on the home screen, so the picker reflects the user's
 * current forecast, units, palette, theme, and clothes rules before they place
 * their first widget.
 */
internal suspend fun publishWidgetPreviewsIfNeeded(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
    val app = context.applicationContext as? ClothesCastApplication ?: return
    val prefs = try {
        app.settingsRepository.preferences.first()
    } catch (c: CancellationException) {
        throw c
    } catch (t: Throwable) {
        DiagLog.w(TAG, t, "Widget preview: reading preferences failed; using defaults")
        defaultPreviewPreferences()
    }
    val snapshot = try {
        app.insightCache.thisPeriod.first()
    } catch (c: CancellationException) {
        throw c
    } catch (t: Throwable) {
        DiagLog.w(TAG, t, "Widget preview: reading cached snapshot failed; using sample")
        null
    }
    val fingerprint = WidgetPreviewFingerprint(
        inputs = prefs.toWidgetInputs(),
        snapshotGeneratedAt = snapshot?.generatedAt,
        snapshotPeriod = snapshot?.period,
        snapshotOvernight = snapshot?.overnight,
        snapshotDate = snapshot?.bundle?.today?.date,
    )
    previewCoordinator(app).publishIfNeeded(fingerprint)
}

/**
 * Read-only counterpart to [loadCurrentInsight] for `GlanceAppWidget.providePreview`.
 *
 * Unlike [loadCurrentInsight], this never arms background refresh alarms or
 * enqueues network fetches — generating a picker preview is not a signal that a
 * widget is placed. When no fresh cached forecast exists yet (e.g. a fresh
 * install before the first fetch), it returns a deterministic sample forecast
 * evaluated against the user's real [UserPreferences] so every widget shows a
 * rich, properly themed preview instead of the "Tap to open" empty state.
 */
internal suspend fun loadPreviewInsight(context: Context): Pair<Insight, UserPreferences> {
    val app = context.applicationContext as? ClothesCastApplication
        ?: return defaultPreviewPreferences().let { samplePreviewInsight(it) to it }
    val prefs = try {
        app.settingsRepository.preferences.first()
    } catch (c: CancellationException) {
        throw c
    } catch (t: Throwable) {
        DiagLog.w(TAG, t, "Widget preview: reading preferences failed; using defaults")
        defaultPreviewPreferences()
    }
    val snapshot = try {
        app.insightCache.thisPeriod.first()
    } catch (c: CancellationException) {
        throw c
    } catch (t: Throwable) {
        DiagLog.w(TAG, t, "Widget preview: reading cached snapshot failed; using sample")
        null
    }
    if (snapshot != null) {
        val derived = try {
            app.deriveInsight(snapshot, prefs).insight
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            DiagLog.w(TAG, t, "Widget preview: deriveInsight failed; using sample")
            null
        }
        if (derived != null &&
            widgetCacheAction(derived, Instant.now(), prefs.schedule.time, prefs.tonightSchedule.time) !=
            WidgetCacheAction.REFRESH
        ) {
            return derived to prefs
        }
    }
    return samplePreviewInsight(prefs) to prefs
}

internal fun defaultPreviewPreferences(): UserPreferences = UserPreferences(
    schedule = Schedule(time = LocalTime.of(7, 0), days = Schedule.EVERY_DAY, zoneId = ZoneId.systemDefault()),
    deliveryMode = DeliveryMode.NOTIFICATION_AND_TTS,
    temperatureUnit = TemperatureUnit.CELSIUS,
    windSpeedUnit = WindSpeedUnit.KMH,
    clothesRules = ClothesRule.DEFAULTS,
)

/**
 * Realistic, deterministic fallback forecast for widget-picker previews when no
 * fresh cached forecast is available yet. Respects [prefs]'s clothes rules and
 * default top/bottom so the outfit preview matches the user's wardrobe settings.
 */
internal fun samplePreviewInsight(
    prefs: UserPreferences,
    today: LocalDate = LocalDate.now(),
    zone: ZoneId = ZoneId.systemDefault(),
): Insight {
    val daytimeHourly = listOf(
        HourlyForecast(LocalTime.of(7, 0), 10.0, 9.0, 10.0, WeatherCondition.PARTLY_CLOUDY, 0.0, 10.0, 16.0, 1.0),
        HourlyForecast(LocalTime.of(8, 0), 11.0, 10.5, 10.0, WeatherCondition.PARTLY_CLOUDY, 0.0, 11.0, 17.0, 2.0),
        HourlyForecast(LocalTime.of(9, 0), 12.5, 12.0, 15.0, WeatherCondition.PARTLY_CLOUDY, 0.0, 12.0, 18.0, 3.0),
        HourlyForecast(LocalTime.of(10, 0), 14.0, 13.5, 15.0, WeatherCondition.PARTLY_CLOUDY, 0.0, 13.0, 20.0, 4.0),
        HourlyForecast(LocalTime.of(11, 0), 15.5, 15.0, 20.0, WeatherCondition.CLOUDY, 0.0, 14.0, 22.0, 5.0),
        HourlyForecast(LocalTime.of(12, 0), 17.0, 16.5, 25.0, WeatherCondition.CLOUDY, 0.0, 15.0, 24.0, 5.5),
        HourlyForecast(LocalTime.of(13, 0), 18.0, 17.5, 35.0, WeatherCondition.CLOUDY, 0.2, 16.0, 25.0, 5.0),
        HourlyForecast(LocalTime.of(14, 0), 18.5, 18.0, 50.0, WeatherCondition.RAIN, 0.8, 16.0, 26.0, 4.0),
        HourlyForecast(LocalTime.of(15, 0), 18.0, 17.0, 60.0, WeatherCondition.RAIN, 1.4, 15.0, 24.0, 3.0),
        HourlyForecast(LocalTime.of(16, 0), 17.0, 16.0, 40.0, WeatherCondition.DRIZZLE, 0.4, 13.0, 20.0, 2.0),
        HourlyForecast(LocalTime.of(17, 0), 15.5, 14.5, 20.0, WeatherCondition.PARTLY_CLOUDY, 0.0, 11.0, 18.0, 1.0),
        HourlyForecast(LocalTime.of(18, 0), 14.0, 13.0, 10.0, WeatherCondition.CLEAR, 0.0, 10.0, 15.0, 0.5),
    )

    val dayOffsetsC = listOf(0.0, 1.5, -1.0, -2.5, 0.5, 2.5, 1.0)
    val weekDays = dayOffsetsC.mapIndexed { index, offset ->
        val date = today.plusDays(index.toLong())
        val hourly = daytimeHourly.map { h ->
            h.copy(
                temperatureC = h.temperatureC + offset,
                feelsLikeC = h.feelsLikeC + offset,
            )
        }
        DailyForecast(
            date = date,
            temperatureMinC = hourly.minOf { it.temperatureC },
            temperatureMaxC = hourly.maxOf { it.temperatureC },
            feelsLikeMinC = hourly.minOf { it.feelsLikeC },
            feelsLikeMaxC = hourly.maxOf { it.feelsLikeC },
            precipitationProbabilityMaxPct = hourly.maxOf { it.precipitationProbabilityPct },
            precipitationMmTotal = hourly.sumOf { it.precipitationMm },
            condition = if (index == 0 || index == 3) WeatherCondition.RAIN else WeatherCondition.PARTLY_CLOUDY,
            hourly = hourly,
        )
    }

    val currentDay = weekDays.first()
    val tonightForecast = DailyForecast(
        date = today,
        temperatureMinC = 7.0,
        temperatureMaxC = 12.0,
        feelsLikeMinC = 6.0,
        feelsLikeMaxC = 11.0,
        precipitationProbabilityMaxPct = 15.0,
        precipitationMmTotal = 0.0,
        condition = WeatherCondition.CLEAR,
    )
    val outfit = OutfitSuggestion.fromForecast(
        forecast = currentDay,
        clothesRules = prefs.clothesRules,
        defaultBottom = prefs.defaultBottom,
        defaultTop = prefs.defaultTop,
    )
    val nextOutfit = OutfitSuggestion.fromForecast(
        forecast = tonightForecast,
        clothesRules = prefs.clothesRules,
        defaultBottom = prefs.defaultBottom,
        defaultTop = prefs.defaultTop,
    )

    return Insight(
        summary = InsightSummary(
            period = ForecastPeriod.TODAY,
            band = BandClause(
                low = TemperatureBand.forCelsius(currentDay.feelsLikeMinC),
                high = TemperatureBand.forCelsius(currentDay.feelsLikeMaxC),
                feelsLikeMinC = currentDay.feelsLikeMinC,
                feelsLikeMaxC = currentDay.feelsLikeMaxC,
            ),
        ),
        recommendedItems = emptyList(),
        generatedAt = Instant.now(),
        forDate = today,
        hourly = daytimeHourly,
        outfit = outfit,
        nextOutfit = nextOutfit,
        period = ForecastPeriod.TODAY,
        forecastZone = zone,
        currentDay = currentDay,
        upcomingDays = weekDays.drop(1),
    )
}

private const val TAG = "WidgetPreview"
