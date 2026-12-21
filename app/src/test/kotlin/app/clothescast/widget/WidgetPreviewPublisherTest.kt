package app.clothescast.widget

import android.os.Build
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import app.clothescast.core.domain.model.ForecastPeriod
import app.clothescast.core.domain.model.OutfitSuggestion
import app.clothescast.core.domain.model.TemperatureUnit
import app.clothescast.core.domain.model.UserPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import kotlin.reflect.KClass

class WidgetPreviewPublisherTest {

    private fun fingerprint(
        prefs: UserPreferences = defaultPreviewPreferences(),
        generatedAt: Instant? = Instant.parse("2026-12-19T07:00:00Z"),
    ): WidgetPreviewFingerprint = WidgetPreviewFingerprint(
        inputs = prefs.toWidgetInputs(),
        snapshotGeneratedAt = generatedAt,
        snapshotPeriod = ForecastPeriod.TODAY,
        snapshotOvernight = false,
        snapshotDate = LocalDate.of(2026, 12, 19),
    )

    @Test
    fun preApi35_isNoOp() = runTest {
        val published = mutableListOf<KClass<out GlanceAppWidgetReceiver>>()
        val coordinator = WidgetPreviewCoordinator(
            sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
            elapsedMs = { 0L },
            logWarning = { _, _, _ -> },
            publish = { receiver ->
                published += receiver
                GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS
            },
        )

        val outcome = coordinator.publishIfNeeded(fingerprint())

        assertEquals(WidgetPreviewPublishOutcome.UNSUPPORTED_API, outcome)
        assertTrue(published.isEmpty())
    }

    @Test
    fun api35Plus_publishesAllFiveWidgets() = runTest {
        val published = mutableListOf<KClass<out GlanceAppWidgetReceiver>>()
        val coordinator = WidgetPreviewCoordinator(
            sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM,
            elapsedMs = { 1_000L },
            logWarning = { _, _, _ -> },
            publish = { receiver ->
                published += receiver
                GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS
            },
        )

        val outcome = coordinator.publishIfNeeded(fingerprint())

        assertEquals(WidgetPreviewPublishOutcome.PUBLISHED, outcome)
        assertEquals(
            listOf(
                OutfitWidgetReceiver::class,
                FeelsLikeWidgetReceiver::class,
                SevenDayFeelsLikeWidgetReceiver::class,
                ChanceOfRainWidgetReceiver::class,
                ConditionsWidgetReceiver::class,
            ),
            published,
        )
    }

    @Test
    fun unchangedFingerprintWithinInterval_isSkipped_andRepublishesAfterIntervalOrChange() = runTest {
        var nowMs = 1_000L
        var calls = 0
        val coordinator = WidgetPreviewCoordinator(
            sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM,
            elapsedMs = { nowMs },
            minRefreshIntervalMs = 60_000L,
            logWarning = { _, _, _ -> },
            publish = {
                calls++
                GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS
            },
        )

        val fp1 = fingerprint()
        assertEquals(WidgetPreviewPublishOutcome.PUBLISHED, coordinator.publishIfNeeded(fp1))
        assertEquals(5, calls)

        // Same fingerprint 10s later -> skipped
        nowMs += 10_000L
        assertEquals(WidgetPreviewPublishOutcome.SKIPPED_UNCHANGED, coordinator.publishIfNeeded(fp1))
        assertEquals(5, calls)

        // Different setting immediately -> republishes
        val fp2 = fingerprint(prefs = defaultPreviewPreferences().copy(temperatureUnit = TemperatureUnit.FAHRENHEIT))
        assertEquals(WidgetPreviewPublishOutcome.PUBLISHED, coordinator.publishIfNeeded(fp2))
        assertEquals(10, calls)

        // Same fingerprint after interval expires -> republishes
        nowMs += 60_000L
        assertEquals(WidgetPreviewPublishOutcome.PUBLISHED, coordinator.publishIfNeeded(fp2))
        assertEquals(15, calls)
    }

    @Test
    fun rateLimited_backsOffOnlyAffectedReceiver_andContinuesOthers() = runTest {
        var nowMs = 1_000L
        val published = mutableListOf<KClass<out GlanceAppWidgetReceiver>>()
        var shouldRateLimit = true
        val coordinator = WidgetPreviewCoordinator(
            sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM,
            elapsedMs = { nowMs },
            rateLimitBackoffMs = 300_000L,
            logWarning = { _, _, _ -> },
            publish = { receiver ->
                published += receiver
                if (shouldRateLimit && receiver == FeelsLikeWidgetReceiver::class) {
                    GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_RATE_LIMITED
                } else {
                    GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS
                }
            },
        )

        val fp1 = fingerprint()
        val outcome1 = coordinator.publishIfNeeded(fp1)
        assertEquals(WidgetPreviewPublishOutcome.RATE_LIMITED, outcome1)
        // All 5 receivers were attempted; only FeelsLikeWidgetReceiver was rate-limited.
        assertEquals(5, published.size)

        // Same fingerprint during backoff: the 4 succeeded receivers are unchanged,
        // and the 1 rate-limited receiver is backed off -> no publish calls.
        nowMs += 50_000L
        published.clear()
        assertEquals(WidgetPreviewPublishOutcome.RATE_LIMITED_BACKOFF, coordinator.publishIfNeeded(fp1))
        assertTrue(published.isEmpty())

        // Changed fingerprint during backoff: the 4 non-rate-limited receivers publish,
        // while FeelsLikeWidgetReceiver stays skipped until its backoff expires.
        nowMs += 50_000L
        val fpChanged = fingerprint(generatedAt = Instant.parse("2026-12-19T08:00:00Z"))
        assertEquals(WidgetPreviewPublishOutcome.PUBLISHED, coordinator.publishIfNeeded(fpChanged))
        assertEquals(
            listOf(
                OutfitWidgetReceiver::class,
                SevenDayFeelsLikeWidgetReceiver::class,
                ChanceOfRainWidgetReceiver::class,
                ConditionsWidgetReceiver::class,
            ),
            published,
        )

        // Once backoff expires, only the previously rate-limited receiver needs publishing for fpChanged.
        shouldRateLimit = false
        nowMs += 200_000L
        published.clear()
        assertEquals(WidgetPreviewPublishOutcome.PUBLISHED, coordinator.publishIfNeeded(fpChanged))
        assertEquals(listOf(FeelsLikeWidgetReceiver::class), published)
    }

    @Test
    fun singleReceiverFailure_continuesToOthers_andRetriesOnlyFailedReceiver() = runTest {
        val published = mutableListOf<KClass<out GlanceAppWidgetReceiver>>()
        val warnings = mutableListOf<String>()
        var failOnce = true
        val coordinator = WidgetPreviewCoordinator(
            sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM,
            elapsedMs = { 1_000L },
            logWarning = { _, msg, _ -> warnings += msg },
            publish = { receiver ->
                published += receiver
                if (failOnce && receiver == OutfitWidgetReceiver::class) {
                    throw IllegalStateException("binder hiccup")
                }
                GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS
            },
        )

        val fp = fingerprint()
        assertEquals(WidgetPreviewPublishOutcome.PARTIAL_FAILURE, coordinator.publishIfNeeded(fp))
        assertEquals(5, published.size)
        assertEquals(1, warnings.size)

        // Only the failed receiver retries on the next call; the 4 that already succeeded keep their quota.
        failOnce = false
        published.clear()
        assertEquals(WidgetPreviewPublishOutcome.PUBLISHED, coordinator.publishIfNeeded(fp))
        assertEquals(listOf(OutfitWidgetReceiver::class), published)
    }

    @Test(expected = CancellationException::class)
    fun cancellationException_rethrowsImmediately() = runTest {
        val coordinator = WidgetPreviewCoordinator(
            sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM,
            elapsedMs = { 1_000L },
            logWarning = { _, _, _ -> },
            publish = { throw CancellationException("cancelled") },
        )

        coordinator.publishIfNeeded(fingerprint())
    }

    @Test
    fun perProviderTimeout_skipsHungProviderAndContinuesOthers() = runTest {
        val published = mutableListOf<KClass<out GlanceAppWidgetReceiver>>()
        val warnings = mutableListOf<String>()
        val coordinator = WidgetPreviewCoordinator(
            sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM,
            elapsedMs = { 1_000L },
            perProviderTimeoutMs = 1_000L,
            logWarning = { _, msg, _ -> warnings += msg },
            publish = { receiver ->
                published += receiver
                if (receiver == OutfitWidgetReceiver::class) {
                    awaitCancellation()
                }
                GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS
            },
        )

        val outcome = coordinator.publishIfNeeded(fingerprint())

        assertEquals(WidgetPreviewPublishOutcome.PARTIAL_FAILURE, outcome)
        assertEquals(5, published.size)
        assertEquals(1, warnings.size)
    }

    @Test
    fun persistedState_survivesCoordinatorRestart_forBothDedupAndBackoff() = runTest {
        val store = InMemoryWidgetPreviewStateStore()
        var nowMs = 10_000L
        var calls = 0
        val fp = fingerprint()

        // First process: Outfit is rate-limited; the other 4 publish cleanly.
        val firstProcess = WidgetPreviewCoordinator(
            sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM,
            elapsedMs = { nowMs },
            minRefreshIntervalMs = 60_000L,
            rateLimitBackoffMs = 60_000L,
            stateStore = store,
            logWarning = { _, _, _ -> },
            publish = { receiver ->
                calls++
                if (receiver == OutfitWidgetReceiver::class) {
                    GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_RATE_LIMITED
                } else {
                    GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS
                }
            },
        )
        assertEquals(WidgetPreviewPublishOutcome.RATE_LIMITED, firstProcess.publishIfNeeded(fp))
        assertEquals(5, calls)

        // Second process (after lowMemory kill) 5s later with the same fingerprint:
        // Outfit is still backed off, the other 4 are still within minRefreshIntervalMs -> 0 calls!
        nowMs += 5_000L
        val secondProcess = WidgetPreviewCoordinator(
            sdkInt = Build.VERSION_CODES.VANILLA_ICE_CREAM,
            elapsedMs = { nowMs },
            minRefreshIntervalMs = 60_000L,
            rateLimitBackoffMs = 60_000L,
            stateStore = store,
            logWarning = { _, _, _ -> },
            publish = {
                calls++
                GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS
            },
        )
        assertEquals(WidgetPreviewPublishOutcome.RATE_LIMITED_BACKOFF, secondProcess.publishIfNeeded(fp))
        assertEquals(5, calls)

        // After the 60s window expires, all 5 republish.
        nowMs += 60_000L
        assertEquals(WidgetPreviewPublishOutcome.PUBLISHED, secondProcess.publishIfNeeded(fp))
        assertEquals(10, calls)
    }

    @Test
    fun samplePreviewInsight_providesCompleteDataAndHonorsUserDefaults() {
        val customPrefs = defaultPreviewPreferences().copy(
            clothesRules = emptyList(),
            defaultTop = OutfitSuggestion.Top.POLO,
            defaultBottom = OutfitSuggestion.Bottom.SHORTS,
        )
        val insight = samplePreviewInsight(customPrefs, today = LocalDate.of(2026, 12, 19))

        assertEquals(12, insight.hourly.size)
        assertNotNull(insight.currentDay)
        assertEquals(6, insight.upcomingDays.size)
        assertTrue(insight.currentDay!!.hourly.size >= 2)
        assertTrue(insight.upcomingDays.all { it.hourly.size >= 2 })
        assertEquals(OutfitSuggestion.Top.POLO, insight.outfit?.top)
        assertEquals(OutfitSuggestion.Bottom.SHORTS, insight.outfit?.bottom)
        assertNotNull(insight.nextOutfit)
    }
}
