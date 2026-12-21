package app.clothescast.ui.today

import android.Manifest
import android.graphics.BitmapFactory
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.clothescast.notification.NotificationIconSweaterPreview
import app.clothescast.notification.NotificationIconTShirtPreview
import app.clothescast.notification.NotificationIconThickJacketPreview
import app.clothescast.ui.OverflowMenuStylePreview
import app.clothescast.ui.SettingsMenuStylePreview
import app.clothescast.ui.LauncherIconDevMonochromePreview
import app.clothescast.ui.LauncherIconDevPreview
import app.clothescast.ui.LauncherIconMonochromePreview
import app.clothescast.ui.LauncherIconPreview
import app.clothescast.ui.garment.ClothingJeansPreview
import app.clothescast.ui.garment.ClothingLongPantsPreview
import app.clothescast.ui.garment.ClothingRainPantsPreview
import app.clothescast.ui.garment.ClothingSnowPantsPreview
import app.clothescast.ui.garment.ClothingLongSkirtPreview
import app.clothescast.ui.garment.ClothingGlovesPreview
import app.clothescast.ui.garment.ClothingThickJacketWithGlovesPreview
import app.clothescast.ui.garment.ClothingUmbrellaPreview
import app.clothescast.ui.garment.ClothingBeaniePreview
import app.clothescast.ui.garment.ClothingPoloPreview
import app.clothescast.ui.garment.ClothingPufferJacketPreview
import app.clothescast.ui.garment.ClothingShortSkirtPreview
import app.clothescast.ui.garment.ClothingShortsPreview
import app.clothescast.ui.garment.ClothingSweaterPreview
import app.clothescast.ui.garment.ClothingTShirtPreview
import app.clothescast.ui.garment.ClothingThickCoatPreview
import app.clothescast.ui.garment.ClothingThickJacketPreview
import app.clothescast.ui.garment.ClothingThinJacketPreview
import app.clothescast.ui.garment.ClothingRainJacketPreview
import app.clothescast.ui.settings.SettingsAlertsCountriesPreview
import app.clothescast.ui.settings.SettingsAlertsPreview
import app.clothescast.ui.settings.SettingsAlertsOffPreview
import app.clothescast.ui.settings.SettingsCalendarPreview
import app.clothescast.ui.settings.SettingsClothesFahrenheitPreview
import app.clothescast.ui.settings.SettingsClothesPreview
import app.clothescast.ui.settings.SettingsClothesRuleDialogPreview
import app.clothescast.ui.settings.SettingsClothesRulePrecipDialogPreview
import app.clothescast.ui.settings.SettingsDisplayLargeTextPreview
import app.clothescast.ui.settings.SettingsDisplayPreview
import app.clothescast.ui.settings.SettingsDoneBarPreview
import app.clothescast.ui.settings.SettingsForecastersGoogleBlockedPreview
import app.clothescast.ui.settings.SettingsForecastersGoogleNoKeyPreview
import app.clothescast.ui.settings.SettingsForecastersGoogleSignedInPreview
import app.clothescast.ui.settings.SettingsForecastersGoogleSignedOutPreview
import app.clothescast.ui.settings.SettingsForecastersPreview
import app.clothescast.ui.settings.SettingsFormatClothesNeverPreview
import app.clothescast.ui.settings.SettingsFormatCurrentForecastPreview
import app.clothescast.ui.settings.SettingsFormatPreview
import app.clothescast.ui.settings.SettingsDeveloperPreview
import app.clothescast.ui.settings.SettingsGarmentColorPickerPreview
import app.clothescast.ui.settings.SettingsCalendarCelebrationsPreview
import app.clothescast.ui.settings.SettingsLicenseDetailsPreview
import app.clothescast.ui.settings.SettingsLicensesPreview
import app.clothescast.ui.settings.SettingsLocationManualPreview
import app.clothescast.ui.settings.SettingsLocationPreview
import app.clothescast.ui.settings.SettingsPrivacyPreview
import app.clothescast.ui.settings.SettingsRegionPreview
import app.clothescast.ui.settings.SettingsAccountPreview
import app.clothescast.ui.settings.SettingsRootPreview
import app.clothescast.ui.settings.SettingsScheduleNotificationsBlockedPreview
import app.clothescast.ui.settings.SettingsSchedulePreview
import app.clothescast.ui.settings.SettingsScheduleSmartHomePreview
import app.clothescast.ui.settings.SettingsSmartHomePreview
import app.clothescast.ui.settings.SettingsVoiceDevicePreview
import app.clothescast.ui.settings.SettingsVoiceGeminiNoKeyPreview
import app.clothescast.ui.settings.SettingsVoiceGeminiNoKeySharedPreview
import app.clothescast.ui.settings.SettingsVoiceGeminiSignedOutPreview
import app.clothescast.ui.settings.SettingsVoiceGeminiPreview
import app.clothescast.widget.FeelsLikeWidgetNoCurrentTimePreview
import app.clothescast.widget.FeelsLikeWidgetTodayDarkPreview
import app.clothescast.widget.FeelsLikeWidgetTodayPreview
import app.clothescast.widget.FeelsLikeWidgetWeekPreview
import app.clothescast.widget.FeelsLikeWidgetWidePreview
import app.clothescast.widget.RainWidgetDryPreview
import app.clothescast.widget.RainWidgetDryTonightPreview
import app.clothescast.widget.RainWidgetTodayDarkPreview
import app.clothescast.widget.RainWidgetTodayPreview
import app.clothescast.widget.RainWidgetWidePreview
import app.clothescast.widget.WidgetEmptyPreview
import app.clothescast.widget.WidgetTodayCoatPantsGlovesPreview
import app.clothescast.widget.WidgetTodayCoatGlovesUmbrellaPreview
import app.clothescast.widget.WidgetTodayCoatGlovesUmbrellaBeaniePreview
import app.clothescast.widget.WidgetTodayJacketUmbrellaPreview
import app.clothescast.widget.WidgetTodayCompactPreview
import app.clothescast.widget.WidgetTodayExtraLargePreview
import app.clothescast.widget.WidgetTodayJacketPantsPreview
import app.clothescast.widget.WidgetTodayLargePreview
import app.clothescast.widget.WidgetSideBySideAccessoriesNarrowPreview
import app.clothescast.widget.WidgetTodayTonightWidePreview
import app.clothescast.widget.WidgetTodayTShirtShortsPreview
import app.clothescast.widget.WidgetTonightDarkPreview
import app.clothescast.widget.WidgetTonightSweaterPantsPreview
import app.clothescast.widget.WidgetTonightTallPortraitPreview
import app.clothescast.widget.WidgetTonightTomorrowUmbrellaWidePreview
import app.clothescast.widget.WidgetTonightTomorrowWidePreview
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.File
import kotlin.math.abs
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

//
// Calls every preview wrapper across the app — `ui/today/TodayPreviews.kt`,
// `ui/settings/SettingsPreviews.kt`,
// `notification/NotificationIconPreviews.kt`, `widget/WidgetPreviews.kt` —
// and captures each to PNG under
// `app/snapshots/` — a *tracked* path, so GitHub renders image diffs natively
// in the PR's "Files changed" view. CI commits any new/updated PNGs back to
// the PR branch (see ci.yml), so reviewers see pixel changes inline without
// downloading anything. `roborazzi.test.record=true` in the build script means
// each run re-records; the diff "gate" is just "the PNGs in the repo changed".
// When/if a hard-fail regression gate is wanted on stable surfaces, switch
// those tests to verifyRoborazzi*.
//
// **Sizing:** Studio honours each `@Preview`'s `widthDp` / `heightDp` in its
// design pane, but those parameters are *metadata* — calling the preview
// composable directly (as we do here) doesn't apply them. Snapshots render
// at the Robolectric device size from `@Config(qualifiers = ...)` below.
// We pin `widthDp = 360` on each `@Preview` to match the qualifier so Studio
// and snapshots agree on width; vertical extent is whatever the content
// needs at that width.
//
// To add a new captured state, add a `@Preview internal fun XxxPreview()` to
// the relevant `*Previews.kt` file and a one-line `capture { XxxPreview() }`
// test below.
//
// Robolectric `@GraphicsMode(NATIVE)` switches to the real Skia pipeline so
// Compose can actually rasterise. SDK is pinned so renders are reproducible
// across host machines.
//
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w360dp-h640dp-xhdpi")
class PreviewSnapshots {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    // Override Roborazzi's default `<package>.<class>.<method>.png` naming with
    // just `<method>.png`. The PNGs all live under `app/snapshots/` already, so
    // the package + class prefix was pure noise on every filename and every
    // `git mv` if the test class ever got renamed or moved.
    @get:Rule
    val testName = TestName()

    // `captureRoboImage(filePath = ...)` resolves a bare filename against the test
    // working dir (the `:app` module root), bypassing `roborazzi.output.dir` from
    // the build script. Prefix it explicitly so PNGs land under the tracked
    // snapshots directory and CI's `git add app/snapshots` finds them.
    private val outputDir: String = System.getProperty("roborazzi.output.dir")
        ?: error("roborazzi.output.dir not set; configure in app/build.gradle.kts testOptions")

    // Robolectric creates a fresh Application per test method by default, but
    // AndroidJUnit4 doesn't guarantee source-order execution: if a test that
    // grants POST_NOTIFICATIONS (e.g. `settings_schedule`) ran before one that
    // expects the permission denied (`settings_schedule_notifications_blocked`)
    // *and* a future Robolectric / lifecycle change started sharing application
    // state across methods, the blocked snapshot would silently capture the
    // wrong baseline. Explicitly denying both perms before every test pins the
    // starting state regardless of the surrounding harness's reset semantics.
    @Before
    fun resetPermissions() {
        shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(
            Manifest.permission.POST_NOTIFICATIONS,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        )
    }

    // Pin the Compose test clock before any setContent runs. Vico 2.1+'s
    // CartesianChartHost requests an animation frame on every frame for the
    // life of the composition — even with scroll, zoom, and entry animation
    // all disabled and a static dataset, it never reports idle. Under the
    // default auto-advancing clock that makes waitForIdle() (including the one
    // setContent calls internally) pump frames until Espresso's 60s ceiling
    // and throw AppNotIdleException, so a chart-bearing preview can't be
    // captured at all. Driving the clock by hand (see captureUntilStable)
    // sidesteps the perpetual-frame loop: waitForIdle() no longer advances
    // time, so it returns once the *non-clock* work has drained, and we choose
    // exactly how far to step the clock to settle the chart.
    @Before
    fun pinClock() {
        composeRule.mainClock.autoAdvance = false
    }

    private fun capture(content: @Composable () -> Unit) {
        composeRule.setContent { content() }
        captureUntilStable {
            composeRule.onRoot().captureRoboImage(filePath = "$outputDir/${testName.methodName}.png")
        }
    }

    // Dialog previews live in their own popup window — `composeRule.onRoot()`
    // sees both the host composition and the popup and errors with "Expected
    // exactly 1 node but found 2 that satisfy isRoot". Capture the dialog
    // node directly instead so the snapshot covers the popup contents (which
    // is the visible thing here).
    private fun captureDialog(content: @Composable () -> Unit) {
        composeRule.setContent { content() }
        captureUntilStable {
            composeRule.onNode(isDialog()).captureRoboImage(filePath = "$outputDir/${testName.methodName}.png")
        }
    }

    /**
     * Captures a snapshot to disk and re-captures until two consecutive
     * attempts produce the same bytes — i.e. the rendering has settled.
     *
     * The test clock is pinned (see [pinClock]) because Vico's chart host
     * requests an animation frame on every frame for the life of the
     * composition — under the default auto-advancing clock that pumps
     * frames forever and throws AppNotIdleException. With the clock pinned,
     * we step it by hand: one generous [SETTLE_MILLIS] slice up front so
     * `animateFloatAsState`-driven on-load animations settle to their final
     * values (e.g. [app.clothescast.ui.EdgeFadeOverlay]'s top/bottom fade
     * alphas), then one frame per attempt so the settled picture paints
     * before we rasterise. Under inspection mode (set in [Frame]),
     * [ChartModelTransaction] builds every chart's model during composition,
     * so there's no background-dispatcher race to wait on and no data-diff
     * animation to settle — chart animations are disabled everywhere (see
     * [CHART_ANIMATION_SPEC]).
     *
     * After the in-session stable check passes, the result is compared
     * against the pre-capture baseline (the PNG already on disk, i.e.
     * whatever `main` last committed). If the only differences are
     * sub-perceptual rendering noise — anti-aliasing wobble on a chart
     * line, font hinting jitter between Robolectric sessions — the
     * baseline bytes are restored. This stops the regen bot from
     * committing 41-byte "look at me, I'm a UI change" diffs that are
     * invisible to the eye but break apart inline image-diff review.
     *
     * [looksEmpty] stays as a separate guard so a *completely* blank
     * capture (every sampled pixel matching the first) never gets to
     * "stable" status just by failing the same way twice in a row.
     */
    private fun captureUntilStable(maxAttempts: Int = 10, snapshot: () -> Unit) {
        val outputFile = File("$outputDir/${testName.methodName}.png")
        // Snapshot the pre-capture bytes for the noise-tolerant baseline
        // restore at the end. Null when this is a new preview with no
        // existing PNG; in that case any capture is the new baseline.
        val baseline = if (outputFile.exists()) outputFile.readBytes() else null
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(SETTLE_MILLIS)
        var prior: ByteArray? = null
        repeat(maxAttempts) {
            composeRule.waitForIdle()
            // Drive one frame so the latest composition paints before we
            // rasterise. Vico keeps requesting frames forever, but the pixels
            // are static once composition has settled, so consecutive captures
            // match and the stability check converges.
            composeRule.mainClock.advanceTimeByFrame()
            snapshot()
            val current = if (looksEmpty(outputFile)) null else outputFile.readBytes()
            if (current != null && prior != null && prior.contentEquals(current)) {
                restoreBaselineIfOnlyNoise(outputFile, current, baseline)
                return
            }
            prior = current
        }
        // Never converged on a settled capture within the budget. When we have
        // a content-bearing baseline, keep it rather than commit something
        // unstable — a genuine change repaints on a less-loaded run. New
        // previews (no baseline) keep the last capture for the author to review.
        if (baseline != null) {
            outputFile.writeBytes(baseline)
            System.err.println(
                "WARN: snapshot ${testName.methodName} did not stabilise after " +
                    "$maxAttempts attempts; kept the existing baseline",
            )
        } else {
            System.err.println(
                "WARN: snapshot ${testName.methodName} did not stabilise after " +
                    "$maxAttempts attempts",
            )
        }
    }

    /**
     * After a stable capture lands, compare it pixel-wise against the
     * pre-capture [baseline]. Restore [baseline] only when the
     * differences look like rendering noise rather than a real UI
     * change. Two thresholds, both of which must hold:
     *
     *  - At most [NOISY_PIXEL_BUDGET] pixels exceed [INTENSITY_TOLERANCE]
     *    in any RGB channel. Bounds the "moved-label" / "swapped-glyph"
     *    style of regression, where a handful of pixels go from full
     *    foreground intensity to full background intensity.
     *
     *  - At most [IN_TOLERANCE_PIXEL_BUDGET] pixels differ at all but
     *    within tolerance. Without this an across-the-board ≤8/255
     *    intensity shift — e.g. a Material colour token tweak applied
     *    to every pixel of a card surface — would never bump the
     *    high-diff counter and the real change would be discarded as
     *    noise. Anti-aliasing wobble on chart lines typically affects
     *    a few hundred edge pixels at low intensity; a broad surface
     *    shift hits tens of thousands.
     *
     * If both budgets hold, the captured PNG is functionally identical
     * to what `main` already has and rewriting it just flips a few
     * sub-perceptual bits — exactly the spurious-regen pattern we're
     * trying to avoid.
     */
    private fun restoreBaselineIfOnlyNoise(
        file: File,
        captured: ByteArray,
        baseline: ByteArray?,
    ) {
        if (baseline == null) return
        if (baseline.contentEquals(captured)) return
        val a = runCatching { BitmapFactory.decodeByteArray(baseline, 0, baseline.size) }.getOrNull()
            ?: return
        val b = runCatching { BitmapFactory.decodeByteArray(captured, 0, captured.size) }.getOrNull()
            ?: return
        if (a.width != b.width || a.height != b.height) return
        val total = a.width * a.height
        val pa = IntArray(total).also { a.getPixels(it, 0, a.width, 0, 0, a.width, a.height) }
        val pb = IntArray(total).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
        var noisyPixels = 0
        var inToleranceDiffs = 0
        for (i in 0 until total) {
            val d = maxChannelDiff(pa[i], pb[i])
            if (d == 0) continue
            if (d > INTENSITY_TOLERANCE) {
                if (++noisyPixels > NOISY_PIXEL_BUDGET) return
            } else {
                if (++inToleranceDiffs > IN_TOLERANCE_PIXEL_BUDGET) return
            }
        }
        file.writeBytes(baseline)
    }

    /**
     * Largest per-channel absolute difference between two ARGB-packed
     * pixels. Alpha is ignored: the captured PNGs are all fully opaque,
     * so any alpha variance is rendering-pipeline noise rather than a
     * meaningful colour change.
     */
    private fun maxChannelDiff(a: Int, b: Int): Int {
        val rDiff = abs(((a shr 16) and 0xff) - ((b shr 16) and 0xff))
        val gDiff = abs(((a shr 8) and 0xff) - ((b shr 8) and 0xff))
        val bDiff = abs((a and 0xff) - (b and 0xff))
        return maxOf(rDiff, gDiff, bDiff)
    }

    // Virtual time to advance the pinned clock once before capturing, to let
    // any `animateFloatAsState`-driven on-load animations settle to their
    // final values before we rasterise — e.g. EdgeFadeOverlay's top/bottom
    // fade alphas, which spring from 0 to their target visibility. 1s sits
    // comfortably above any tween a preview is realistically running and
    // well under the 60s live-"now" minute tick so those LaunchedEffects
    // don't re-loop mid-capture. Costs ~near-zero wall-clock under
    // Robolectric — the clock is virtual — so we spend it on every preview
    // rather than gating it case by case.
    //
    // Noise tolerances for the baseline-restore comparison.
    //
    // INTENSITY_TOLERANCE = 8/255 per channel: below this, a pixel diff is
    // considered "rendering wobble" rather than a meaningful colour change.
    // Above, it's a hard regression signal.
    //
    // NOISY_PIXEL_BUDGET = 64: how many pixels may exceed the intensity
    // threshold before we stop calling it noise. A 1-pixel label shift
    // swaps text-foreground for text-background across hundreds of pixels
    // and blows through this immediately.
    //
    // IN_TOLERANCE_PIXEL_BUDGET = 4096 (~1% of a 720x540 card): how many
    // pixels may *differ at all* — even by a single intensity level —
    // before we stop calling it noise. Without this, a uniform ≤8/255
    // colour-token tweak applied to every pixel of a surface would slip
    // past unnoticed; with it, broad palette / theme changes are caught.
    // Anti-aliasing on chart-line edges and font hinting across the
    // ~20 axis labels on a chart card typically affects a few hundred
    // sub-tolerance pixels, well under the cap.
    private companion object {
        const val SETTLE_MILLIS = 1_000L
        const val INTENSITY_TOLERANCE = 8
        const val NOISY_PIXEL_BUDGET = 64
        const val IN_TOLERANCE_PIXEL_BUDGET = 4096
    }

    // "Empty" = unreadable as a PNG, or every sampled pixel matches (0,0). The
    // 16x16 grid is sparse enough to be cheap and dense enough that a centred
    // launcher icon or any non-trivial UI registers at least one differing
    // pixel. BitmapFactory rather than javax.imageio because Android unit
    // tests compile against android.jar (which omits javax.imageio); under
    // GraphicsMode.NATIVE Robolectric decodes via real Skia, so getPixel
    // returns the actual rasterised colour.
    private fun looksEmpty(file: File): Boolean {
        if (!file.exists() || file.length() == 0L) return true
        val bitmap = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
            ?: return true
        if (bitmap.width == 0 || bitmap.height == 0) return true
        val firstPixel = bitmap.getPixel(0, 0)
        val stepX = (bitmap.width / 16).coerceAtLeast(1)
        val stepY = (bitmap.height / 16).coerceAtLeast(1)
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                if (bitmap.getPixel(x, y) != firstPixel) return false
                x += stepX
            }
            y += stepY
        }
        return true
    }

    @Test fun outfit_tshirt_shorts() = capture { OutfitTShirtShortsPreview() }
    @Test fun outfit_tshirt_pants() = capture { OutfitTShirtPantsPreview() }
    @Test fun outfit_sweater_shorts() = capture { OutfitSweaterShortsPreview() }
    @Test fun outfit_sweater_pants() = capture { OutfitSweaterPantsPreview() }
    @Test fun outfit_jacket_shorts() = capture { OutfitJacketShortsPreview() }
    @Test fun outfit_jacket_pants() = capture { OutfitJacketPantsPreview() }
    @Test fun outfit_sweater_pants_dark() = capture { OutfitSweaterPantsDarkPreview() }
    @Test fun outfit_coat_pants_gloves() = capture { OutfitCoatPantsGlovesPreview() }
    @Test fun outfit_jacket_jeans_umbrella() = capture { OutfitJacketJeansUmbrellaPreview() }
    @Test fun outfit_coat_pants_gloves_umbrella() = capture { OutfitCoatPantsGlovesUmbrellaPreview() }
    @Test fun outfit_coat_pants_gloves_umbrella_beanie() = capture { OutfitCoatPantsGlovesUmbrellaBeaniePreview() }
    @Test fun outfit_sweater_jeans_rain_jacket() = capture { OutfitSweaterJeansRainJacketPreview() }
    @Test fun outfit_row_today_tonight() = capture { OutfitRowTodayTonightPreview() }
    @Test fun outfit_row_tonight_tomorrow() = capture { OutfitRowTonightTomorrowPreview() }
    @Test fun outfit_row_tomorrow_night() = capture { OutfitRowTomorrowNightPreview() }
    @Test fun outfit_row_rain_jacket_umbrella() = capture { OutfitRowRainJacketUmbrellaPreview() }
    @Test fun outfit_rationale_dialog() = captureDialog { OutfitRationaleDialogPreview() }
    @Test fun outfit_rationale_dialog_tuned() = captureDialog { OutfitRationaleDialogTunedPreview() }

    @Test fun today_empty_state() = capture { TodayEmptyStatePreview() }
    @Test fun today_empty_state_location_required() = capture { TodayEmptyStateLocationRequiredPreview() }
    @Test fun today_insight_card() = capture { TodayInsightCardPreview() }
    @Test fun today_insight_card_layered() = capture { TodayInsightCardLayeredPreview() }
    @Test fun today_insight_card_dark() = capture { TodayInsightCardDarkPreview() }
    @Test fun today_insight_card_with_location() = capture { TodayInsightCardWithLocationPreview() }
    @Test fun today_insight_card_location_unknown() = capture { TodayInsightCardLocationUnknownPreview() }
    @Test fun today_insight_card_long() = capture { TodayInsightCardLongPreview() }
    @Test fun today_insight_card_with_chevron_right() = capture { TodayInsightCardWithChevronRightPreview() }
    @Test fun today_insight_card_with_chevron_left() = capture { TodayInsightCardWithChevronLeftPreview() }
    @Test fun today_insight_card_with_chevron_both() = capture { TodayInsightCardWithChevronBothPreview() }
    @Test fun today_insight_card_with_chevron_dark() = capture { TodayInsightCardWithChevronDarkPreview() }
    @Test fun missing_tonight_placeholder() = capture { MissingTonightPlaceholderPreview() }
    @Test fun missing_today_placeholder() = capture { MissingTodayPlaceholderPreview() }
    @Test fun missing_tonight_placeholder_dark() = capture { MissingTonightPlaceholderDarkPreview() }

    @Test fun edge_fade_bottom_only() = capture { EdgeFadeBottomOnlyPreview() }
    @Test fun edge_fade_both() = capture { EdgeFadeBothPreview() }
    @Test fun edge_fade_top_only() = capture { EdgeFadeTopOnlyPreview() }
    @Test fun edge_fade_both_dark() = capture { EdgeFadeBothDarkPreview() }

    @Test fun forecast_chart() = capture { ForecastChartPreview() }
    @Test fun forecast_chart_morning_slice() = capture { ForecastChartMorningSlicePreview() }
    @Test fun forecast_chart_dark() = capture { ForecastChartDarkPreview() }
    @Test fun seven_day_page() = capture { SevenDayPagePreview() }
    @Test fun seven_day_page_with_location() = capture { SevenDayPageWithLocationPreview() }
    @Test fun seven_day_page_with_per_model_spread_off() = capture { SevenDayPageWithPerModelSpreadOffPreview() }
    @Test fun seven_day_page_with_per_model_spread_on() = capture { SevenDayPageWithPerModelSpreadOnPreview() }
    @Test fun seven_day_page_with_forward_chevron() = capture { SevenDayPageWithForwardChevronPreview() }
    @Test fun following_week_page() = capture { FollowingWeekPagePreview() }
    // Taller viewport than the class default (h640dp): the four-card deck runs
    // well past one screen, and the capture clips to the window, so a 640dp
    // height would drop the two precipitation cards. "+h1600dp" merges onto the
    // class qualifiers (overriding only height) so the whole stack is captured.
    @Test
    @Config(qualifiers = "+h4500dp")
    fun following_week_chart_deck() = capture { FollowingWeekChartDeckPreview() }
    @Test fun forecast_card_week_scrubbed() = capture { ForecastCardWeekScrubbedPreview() }
    @Test fun forecast_chart_with_current_time() = capture { ForecastChartWithCurrentTimePreview() }
    @Test fun forecast_chart_with_model_spread() = capture { ForecastChartWithModelSpreadPreview() }
    @Test fun forecast_card_with_model_spread() = capture { ForecastCardWithModelSpreadPreview() }
    @Test fun forecast_card_consensus() = capture { ForecastCardConsensusPreview() }
    @Test fun forecast_card_large_text() = capture { ForecastCardLargeTextPreview() }
    @Test fun forecast_card_small_text() = capture { ForecastCardSmallTextPreview() }
    @Test fun air_temperature_card_consensus() = capture { AirTemperatureCardConsensusPreview() }
    @Test fun precipitation_card_consensus() = capture { PrecipitationCardConsensusPreview() }
    @Test fun precipitation_amount_card_consensus() = capture { PrecipitationAmountCardConsensusPreview() }
    @Test fun forecast_card_scrubbed() = capture { ForecastCardScrubbedPreview() }
    @Test fun air_temperature_card_with_model_spread() = capture { AirTemperatureCardWithModelSpreadPreview() }
    @Test fun air_temperature_card_five_model_spread() = capture { AirTemperatureCardFiveModelSpreadPreview() }
    @Test fun air_temperature_card_five_model_spread_dark() = capture { AirTemperatureCardFiveModelSpreadDarkPreview() }
    @Test fun air_temperature_card_five_model_spread_accessible() = capture { AirTemperatureCardFiveModelSpreadAccessiblePreview() }
    @Test fun air_temperature_card_five_model_spread_highlighter() = capture { AirTemperatureCardFiveModelSpreadHighlighterPreview() }
    @Test fun precipitation_card_with_model_spread() = capture { PrecipitationCardWithModelSpreadPreview() }
    @Test fun forecast_card_with_model_spread_accessible() = capture { ForecastCardWithModelSpreadAccessiblePreview() }
    @Test fun precipitation_card_with_model_spread_accessible() = capture { PrecipitationCardWithModelSpreadAccessiblePreview() }
    @Test fun forecast_card_with_model_spread_highlighter() = capture { ForecastCardWithModelSpreadHighlighterPreview() }
    @Test fun precipitation_card_with_model_spread_highlighter() = capture { PrecipitationCardWithModelSpreadHighlighterPreview() }
    @Test fun wind_card_with_model_spread() = capture { WindCardWithModelSpreadPreview() }
    @Test fun gusts_card_with_model_spread() = capture { GustsCardWithModelSpreadPreview() }
    @Test fun wind_card_scrubbed() = capture { WindCardScrubbedPreview() }
    @Test fun wind_card_with_model_spread_mph() = capture { WindCardWithModelSpreadMphPreview() }
    @Test fun cloud_card_with_model_spread() = capture { CloudCardWithModelSpreadPreview() }
    @Test fun humidity_card_with_model_spread() = capture { HumidityCardWithModelSpreadPreview() }
    @Test fun solar_radiation_card_with_model_spread() = capture { SolarRadiationCardWithModelSpreadPreview() }
    @Test fun sunshine_card_with_model_spread() = capture { SunshineCardWithModelSpreadPreview() }
    @Test fun uv_index_card_with_model_spread() = capture { UvIndexCardWithModelSpreadPreview() }
    // Consensus-only variants — the default state of each diagnostic card
    // when the model-spread tap toggle is off. Locks in the "main line only"
    // appearance so a regression that accidentally renders overlay lines
    // when the toggle is off would surface as a snapshot diff.
    @Test fun wind_card_consensus() = capture { WindCardConsensusPreview() }
    @Test fun cloud_card_consensus() = capture { CloudCardConsensusPreview() }
    @Test fun humidity_card_consensus() = capture { HumidityCardConsensusPreview() }
    @Test fun solar_radiation_card_consensus() = capture { SolarRadiationCardConsensusPreview() }
    @Test fun sunshine_card_consensus() = capture { SunshineCardConsensusPreview() }
    @Test fun sunshine_card_tonight() = capture { SunshineCardTonightPreview() }
    @Test fun uv_index_card_consensus() = capture { UvIndexCardConsensusPreview() }
    @Test fun wind_card_sparse_trailing() = capture { WindCardSparseTrailingPreview() }

    @Test fun precipitation_card() = capture { PrecipitationCardPreview() }
    @Test fun precipitation_card_dark() = capture { PrecipitationCardDarkPreview() }
    @Test fun precipitation_card_dry() = capture { PrecipitationCardDryPreview() }
    @Test fun precipitation_card_snow() = capture { PrecipitationCardSnowPreview() }

    @Test fun precipitation_amount_card() = capture { PrecipitationAmountCardPreview() }
    @Test fun precipitation_amount_card_dark() = capture { PrecipitationAmountCardDarkPreview() }
    @Test fun precipitation_amount_card_dry() = capture { PrecipitationAmountCardDryPreview() }
    @Test fun precipitation_amount_card_snow() = capture { PrecipitationAmountCardSnowPreview() }
    @Test fun precipitation_amount_card_with_model_spread() = capture { PrecipitationAmountCardWithModelSpreadPreview() }

    @Test fun today_insight_card_large_font() = capture { TodayInsightCardLargeFontPreview() }
    @Test fun outfit_tshirt_shorts_rtl() = capture { OutfitTShirtShortsRtlPreview() }

    @Test fun confidence_high() = capture { ConfidenceHighPreview() }
    @Test fun confidence_medium() = capture { ConfidenceMediumPreview() }
    @Test fun confidence_low() = capture { ConfidenceLowPreview() }
    @Test fun confidence_google_unavailable() = capture { ConfidenceGoogleUnavailablePreview() }
    @Test fun confidence_google_unavailable_dark() = capture { ConfidenceGoogleUnavailableDarkPreview() }
    @Test fun confidence_medium_tap_to_show() = capture { ConfidenceMediumTapToShowPreview() }
    @Test fun confidence_medium_tap_to_hide() = capture { ConfidenceMediumTapToHidePreview() }
    @Test fun confidence_medium_precip_only() = capture { ConfidenceMediumPrecipOnlyPreview() }
    @Test fun confidence_medium_no_detail() = capture { ConfidenceMediumNoDetailPreview() }

    // Holiday-themed banner + outfit-row previews. One per HolidayId so each
    // palette is reviewable as an inline image diff in the PR. Calendar
    // order matches HolidayCatalog.all.
    @Test fun holiday_new_years_day() = capture { HolidayNewYearsDayPreview() }
    @Test fun holiday_japan_coming_of_age_day() = capture { HolidayJapanComingOfAgeDayPreview() }
    @Test fun holiday_mlk_day() = capture { HolidayMlkDayPreview() }
    @Test fun holiday_burns_night() = capture { HolidayBurnsNightPreview() }
    @Test fun holiday_australia_day() = capture { HolidayAustraliaDayPreview() }
    @Test fun holiday_waitangi_day() = capture { HolidayWaitangiDayPreview() }
    @Test fun holiday_valentines_day() = capture { HolidayValentinesDayPreview() }
    @Test fun holiday_us_presidents_day() = capture { HolidayUsPresidentsDayPreview() }
    @Test fun holiday_st_davids_day() = capture { HolidayStDavidsDayPreview() }
    @Test fun holiday_korean_independence_movement_day() = capture { HolidayKoreanIndependenceMovementDayPreview() }
    @Test fun holiday_st_patricks_day() = capture { HolidayStPatricksDayPreview() }
    @Test fun holiday_st_georges_day() = capture { HolidayStGeorgesDayPreview() }
    @Test fun holiday_anzac_day() = capture { HolidayAnzacDayPreview() }
    @Test fun holiday_mothers_day() = capture { HolidayMothersDayPreview() }
    @Test fun holiday_japan_greenery_day() = capture { HolidayJapanGreeneryDayPreview() }
    @Test fun holiday_cinco_de_mayo() = capture { HolidayCincoDeMayoPreview() }
    @Test fun holiday_croatia_statehood_day() = capture { HolidayCroatiaStatehoodDayPreview() }
    @Test fun holiday_us_memorial_day() = capture { HolidayUsMemorialDayPreview() }
    @Test fun holiday_towel_day() = capture { HolidayTowelDayPreview() }
    @Test fun holiday_bank_holiday_with_towel() = capture { HolidayBankHolidayWithTowelPreview() }
    @Test fun holiday_italy_republic_day() = capture { HolidayItalyRepublicDayPreview() }
    @Test fun holiday_korean_memorial_day() = capture { HolidayKoreanMemorialDayPreview() }
    @Test fun holiday_juneteenth() = capture { HolidayJuneteenthPreview() }
    @Test fun holiday_fathers_day_jun() = capture { HolidayFathersDayJunPreview() }
    @Test fun holiday_canada_day() = capture { HolidayCanadaDayPreview() }
    @Test fun holiday_us_independence_day() = capture { HolidayUsIndependenceDayPreview() }
    @Test fun holiday_bastille_day() = capture { HolidayBastilleDayPreview() }
    @Test fun holiday_japan_marine_day() = capture { HolidayJapanMarineDayPreview() }
    @Test fun holiday_korean_liberation_day() = capture { HolidayKoreanLiberationDayPreview() }
    @Test fun holiday_fathers_day_sep() = capture { HolidayFathersDaySepPreview() }
    @Test fun holiday_us_labor_day() = capture { HolidayUsLaborDayPreview() }
    @Test fun holiday_brazil_independence_day() = capture { HolidayBrazilIndependenceDayPreview() }
    @Test fun holiday_pirate_day() = capture { HolidayPirateDayPreview() }
    @Test fun holiday_german_unity_day() = capture { HolidayGermanUnityDayPreview() }
    @Test fun holiday_korean_hangeul_day() = capture { HolidayKoreanHangeulDayPreview() }
    @Test fun holiday_canadian_thanksgiving() = capture { HolidayCanadianThanksgivingPreview() }
    @Test fun holiday_spain_hispanic_day() = capture { HolidaySpainHispanicDayPreview() }
    @Test fun holiday_nz_labour_day() = capture { HolidayNzLabourDayPreview() }
    @Test fun holiday_halloween() = capture { HolidayHalloweenPreview() }
    @Test fun holiday_japan_culture_day() = capture { HolidayJapanCultureDayPreview() }
    @Test fun holiday_melbourne_cup_day() = capture { HolidayMelbourneCupDayPreview() }
    @Test fun holiday_us_election_day() = capture { HolidayUsElectionDayPreview() }
    @Test fun holiday_bonfire_night() = capture { HolidayBonfireNightPreview() }
    @Test fun holiday_uk_remembrance_sunday() = capture { HolidayUkRemembranceSundayPreview() }
    @Test fun holiday_remembrance_day() = capture { HolidayRemembranceDayPreview() }
    @Test fun holiday_remembrance_day_us() = capture { HolidayRemembranceDayUsPreview() }
    @Test fun holiday_remembrance_day_fr() = capture { HolidayRemembranceDayFrPreview() }
    @Test fun holiday_us_thanksgiving() = capture { HolidayUsThanksgivingPreview() }
    @Test fun holiday_st_andrews_day() = capture { HolidayStAndrewsDayPreview() }
    @Test fun holiday_christmas_day() = capture { HolidayChristmasDayPreview() }
    @Test fun holiday_christmas_day_dark() = capture { HolidayChristmasDayDarkPreview() }
    @Test fun holiday_boxing_day() = capture { HolidayBoxingDayPreview() }

    // Synthetic birthday theme — calendar-sourced, no HolidayId entry, so
    // it can't be rendered via HolidayShowcase like the entries above.
    @Test fun birthday() = capture { BirthdayPreview() }

    @Test fun work_status_running() = capture { WorkStatusRunningPreview() }
    @Test fun work_status_retrying() = capture { WorkStatusRetryingPreview() }
    @Test fun work_status_failed() = capture { WorkStatusFailedPreview() }
    @Test fun work_status_failed_unhandled() = capture { WorkStatusFailedUnhandledPreview() }
    @Test fun work_status_failed_no_location() = capture { WorkStatusFailedNoLocationPreview() }
    @Test fun location_action_required_banner() = capture { LocationActionRequiredBannerPreview() }
    // POST_NOTIFICATIONS is denied by the @Before default, so the banner
    // renders here (it draws nothing once granted / on pre-Android-13). Covers
    // the card now that it lives in the Today banner stack rather than Settings.
    @Test fun notification_permission_banner() = capture { NotificationPermissionBannerPreview() }
    @Test fun last_crash_banner() = capture { LastCrashBannerPreview() }
    @Test fun bug_report_consent_dialog() = captureDialog { BugReportConsentDialogPreview() }
    @Test fun update_available_banner() = capture { UpdateAvailableBannerPreview() }
    @Test fun update_downloading_banner() = capture { UpdateDownloadingBannerPreview() }
    @Test fun update_downloaded_banner() = capture { UpdateDownloadedBannerPreview() }
    @Test fun local_build_banner() = capture { LocalBuildBannerPreview() }
    @Test fun local_build_banner_dirty() = capture { LocalBuildBannerDirtyPreview() }
    @Test fun telemetry_notice_banner() = capture { TelemetryNoticeBannerPreview() }
    @Test fun clothes_promo_card() = capture { ClothesPromoCardPreview() }
    @Test fun schedule_promo_card() = capture { SchedulePromoCardPreview() }
    @Test fun play_promo_card() = capture { PlayPromoCardPreview() }
    @Test fun gemini_tts_promo_card() = capture { GeminiTtsPromoCardPreview() }
    @Test fun google_forecast_promo_card() = capture { GoogleForecastPromoCardPreview() }
    @Test fun weather_alerts_promo_card() = capture { WeatherAlertsPromoCardPreview() }
    @Test fun weather_alert_cards() = capture { WeatherAlertCardsPreview() }
    @Test fun weather_alert_cards_dark() = capture { WeatherAlertCardsDarkPreview() }
    @Test fun weather_alert_levels() = capture { WeatherAlertLevelsPreview() }
    @Test fun weather_alert_card_expanded() = capture { WeatherAlertCardExpandedPreview() }
    @Test fun weather_alert_card_credited() = capture { WeatherAlertCardCreditedPreview() }
    @Test fun alert_disclaimer_expanded() = capture { AlertDisclaimerExpandedPreview() }
    @Test fun gemini_tts_limit_card() = capture { GeminiTtsLimitCardPreview() }
    @Test fun celebration_themes_card() = capture { CelebrationThemesCardPreview() }

    @Test fun overflow_menu_style() = capture { OverflowMenuStylePreview() }
    @Test fun settings_menu_style() = capture { SettingsMenuStylePreview() }
    @Test fun launcher_icon() = capture { LauncherIconPreview() }
    @Test fun launcher_icon_monochrome() = capture { LauncherIconMonochromePreview() }
    @Test fun launcher_icon_dev() = capture { LauncherIconDevPreview() }
    @Test fun launcher_icon_dev_monochrome() = capture { LauncherIconDevMonochromePreview() }

    @Test fun notification_icon_tshirt() = capture { NotificationIconTShirtPreview() }
    @Test fun notification_icon_sweater() = capture { NotificationIconSweaterPreview() }
    @Test fun notification_icon_thick_jacket() = capture { NotificationIconThickJacketPreview() }

    @Test fun clothing_tshirt() = capture { ClothingTShirtPreview() }
    @Test fun clothing_polo() = capture { ClothingPoloPreview() }
    @Test fun clothing_sweater() = capture { ClothingSweaterPreview() }
    @Test fun clothing_thin_jacket() = capture { ClothingThinJacketPreview() }
    @Test fun clothing_thick_jacket() = capture { ClothingThickJacketPreview() }
    @Test fun clothing_thick_coat() = capture { ClothingThickCoatPreview() }
    @Test fun clothing_rain_jacket() = capture { ClothingRainJacketPreview() }
    @Test fun clothing_puffer_jacket() = capture { ClothingPufferJacketPreview() }
    @Test fun clothing_shorts() = capture { ClothingShortsPreview() }
    @Test fun clothing_short_skirt() = capture { ClothingShortSkirtPreview() }
    @Test fun clothing_long_skirt() = capture { ClothingLongSkirtPreview() }
    @Test fun clothing_jeans() = capture { ClothingJeansPreview() }
    @Test fun clothing_long_pants() = capture { ClothingLongPantsPreview() }
    @Test fun clothing_rain_pants() = capture { ClothingRainPantsPreview() }
    @Test fun clothing_snow_pants() = capture { ClothingSnowPantsPreview() }
    @Test fun clothing_gloves() = capture { ClothingGlovesPreview() }
    @Test fun clothing_thick_jacket_with_gloves() = capture { ClothingThickJacketWithGlovesPreview() }
    @Test fun clothing_umbrella() = capture { ClothingUmbrellaPreview() }
    @Test fun clothing_beanie() = capture { ClothingBeaniePreview() }

    @Test fun widget_today_tshirt_shorts() = capture { WidgetTodayTShirtShortsPreview() }
    @Test fun widget_tonight_sweater_pants() = capture { WidgetTonightSweaterPantsPreview() }
    @Test fun widget_today_jacket_pants() = capture { WidgetTodayJacketPantsPreview() }
    @Test fun widget_today_coat_pants_gloves() = capture { WidgetTodayCoatPantsGlovesPreview() }
    @Test fun widget_today_jacket_umbrella() = capture { WidgetTodayJacketUmbrellaPreview() }
    @Test fun widget_today_coat_gloves_umbrella() = capture { WidgetTodayCoatGlovesUmbrellaPreview() }
    @Test fun widget_today_coat_gloves_umbrella_beanie() = capture { WidgetTodayCoatGlovesUmbrellaBeaniePreview() }
    @Test fun widget_tonight_dark() = capture { WidgetTonightDarkPreview() }
    @Test fun widget_empty() = capture { WidgetEmptyPreview() }
    @Test fun widget_today_compact() = capture { WidgetTodayCompactPreview() }
    @Test fun widget_today_large() = capture { WidgetTodayLargePreview() }
    @Test fun widget_today_extra_large() = capture { WidgetTodayExtraLargePreview() }
    @Test fun widget_today_tonight_wide() = capture { WidgetTodayTonightWidePreview() }
    @Test fun widget_side_by_side_accessories_narrow() = capture { WidgetSideBySideAccessoriesNarrowPreview() }
    @Test fun widget_tonight_tomorrow_wide() = capture { WidgetTonightTomorrowWidePreview() }
    @Test fun widget_tonight_tomorrow_umbrella_wide() = capture { WidgetTonightTomorrowUmbrellaWidePreview() }

    @Test fun feels_like_widget_today() = capture { FeelsLikeWidgetTodayPreview() }
    @Test fun feels_like_widget_today_dark() = capture { FeelsLikeWidgetTodayDarkPreview() }
    @Test fun feels_like_widget_week() = capture { FeelsLikeWidgetWeekPreview() }

    // Wider viewport so the 540x180dp (3:1) wide widget fits without clipping —
    // the class-level w360dp would crop it.
    @Test
    @Config(qualifiers = "w600dp-h360dp-xhdpi")
    fun feels_like_widget_wide() = capture { FeelsLikeWidgetWidePreview() }
    @Test fun feels_like_widget_no_current_time() = capture { FeelsLikeWidgetNoCurrentTimePreview() }

    @Test fun rain_widget_today() = capture { RainWidgetTodayPreview() }
    @Test fun rain_widget_today_dark() = capture { RainWidgetTodayDarkPreview() }
    @Test fun rain_widget_dry() = capture { RainWidgetDryPreview() }
    @Test fun rain_widget_dry_tonight() = capture { RainWidgetDryTonightPreview() }

    @Test
    @Config(qualifiers = "w600dp-h360dp-xhdpi")
    fun rain_widget_wide() = capture { RainWidgetWidePreview() }

    // 480dp-tall preview overflows the class-level 640dp viewport; widen it
    // so the bottom of the column doesn't get clipped.
    @Test
    @Config(qualifiers = "w480dp-h720dp-xhdpi")
    fun widget_tonight_tall_portrait() = capture { WidgetTonightTallPortraitPreview() }

    // Stretch tall enough to capture every menu row in one frame — the
    // default class-level 640dp viewport clips at "Speech", which leaves
    // Calendar / Forecasters / Smart Home / Privacy invisible in the
    // snapshot and means changes to that part of the list aren't caught.
    @Test
    @Config(qualifiers = "w360dp-h1600dp-xhdpi")
    fun settings_root() = capture { SettingsRootPreview() }

    @Test fun settings_account() = capture { SettingsAccountPreview() }
    // ScheduleContent reads POST_NOTIFICATIONS via LocalContext to decide
    // whether the notification channel toggles read as on; grant it so the
    // preview captures the enabled-and-permitted happy path rather than the
    // permission-blocked state (toggles read off), which the
    // settings_schedule_notifications_blocked snapshot covers.
    @Test fun settings_schedule() {
        shadowOf(RuntimeEnvironment.getApplication())
            .grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        capture { SettingsSchedulePreview() }
    }
    // The same screen with the Cast + MQTT delivery sections showing — they
    // appear once those destinations' master switches are on in Smart Home
    // settings. Taller viewport so the extra sections aren't clipped.
    @Test
    @Config(qualifiers = "w360dp-h1600dp-xhdpi")
    fun settings_schedule_smart_home() {
        shadowOf(RuntimeEnvironment.getApplication())
            .grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        capture { SettingsScheduleSmartHomePreview() }
    }

    // The permission-blocked counterpart: with POST_NOTIFICATIONS denied (the
    // @Before default) the notification toggles read off regardless of the
    // stored delivery mode. The recoverable-grant banner now lives in the Today
    // banner stack (see notification_permission_banner), not here.
    @Test
    @Config(qualifiers = "w360dp-h900dp-xhdpi")
    fun settings_schedule_notifications_blocked() =
        capture { SettingsScheduleNotificationsBlockedPreview() }
    @Test fun settings_done_bar() = capture { SettingsDoneBarPreview() }
    @Test fun settings_format() = capture { SettingsFormatPreview() }
    @Test fun settings_format_clothes_never() = capture { SettingsFormatClothesNeverPreview() }
    @Test fun settings_format_current_forecast() = capture { SettingsFormatCurrentForecastPreview() }
    @Test fun settings_clothes() = capture { SettingsClothesPreview() }
    @Test fun settings_clothes_fahrenheit() = capture { SettingsClothesFahrenheitPreview() }
    // Rendered as a card, not the real AlertDialog (an editable text field
    // inside a Material3 dialog loops forever under Robolectric) — so it's a
    // plain onRoot capture, not captureDialog. See ClothesRuleEditPreviewCard.
    @Test fun settings_clothes_rule_dialog() = capture { SettingsClothesRuleDialogPreview() }
    @Test fun settings_clothes_rule_precip_dialog() = capture { SettingsClothesRulePrecipDialogPreview() }
    @Test fun settings_region() = capture { SettingsRegionPreview() }
    @Test fun settings_display() = capture { SettingsDisplayPreview() }
    @Test fun settings_display_large_text() = capture { SettingsDisplayLargeTextPreview() }
    @Test fun settings_voice_device() = capture { SettingsVoiceDevicePreview() }
    @Test fun settings_voice_gemini() = capture { SettingsVoiceGeminiPreview() }
    @Test fun settings_voice_gemini_no_key() = capture { SettingsVoiceGeminiNoKeyPreview() }
    @Test fun settings_voice_gemini_no_key_shared() = capture { SettingsVoiceGeminiNoKeySharedPreview() }
    @Test fun settings_voice_gemini_signed_out() = capture { SettingsVoiceGeminiSignedOutPreview() }
    // The debug-only Voice → App Check debug token row is snapshotted by
    // `DebugPreviewSnapshots` in the `testDebug` source set, since the
    // preview composable is itself debug-variant-only and a reference
    // from this shared file would break `:app:testReleaseUnitTest`.
    @Test fun settings_location() = capture { SettingsLocationPreview() }
    @Test fun settings_location_manual() = capture { SettingsLocationManualPreview() }

    // Forecasters has seven enabled rows + the disabled BOM placeholder +
    // the Open-Meteo attribution button, which together overflow the
    // class-level 640dp viewport. Stretch to 1024dp so the whole picker
    // (including the BOM row that's the point of the regression net) is
    // in-frame.
    @Test
    @Config(qualifiers = "w360dp-h1024dp-xhdpi")
    fun settings_forecasters() = capture { SettingsForecastersPreview() }

    // Google forecaster selected with a blocked key — captures the probe
    // status line's error path (the 403 guidance + "Check again"). Taller than
    // the plain Forecasters preview so the status block + key entry below the
    // Google row aren't clipped.
    @Test
    @Config(qualifiers = "w360dp-h1400dp-xhdpi")
    fun settings_forecasters_google_blocked() = capture { SettingsForecastersGoogleBlockedPreview() }

    // Google checked with no key — the row stays enabled so it can be removed.
    @Test
    @Config(qualifiers = "w360dp-h1400dp-xhdpi")
    fun settings_forecasters_google_no_key() = capture { SettingsForecastersGoogleNoKeyPreview() }

    // The Google forecaster without a key of the user's own: signed out (the
    // sign-in button) and signed in with Auto on (Google added to Auto's set).
    // The account section sits at the bottom of the page, hence the height.
    @Test
    @Config(qualifiers = "w360dp-h2400dp-xhdpi")
    fun settings_forecasters_google_signed_out() = capture { SettingsForecastersGoogleSignedOutPreview() }

    @Test
    @Config(qualifiers = "w360dp-h2400dp-xhdpi")
    fun settings_forecasters_google_signed_in() = capture { SettingsForecastersGoogleSignedInPreview() }

    @Test
    fun settings_alerts() = capture { SettingsAlertsPreview() }

    @Test
    @Config(qualifiers = "w360dp-h1600dp-xhdpi")
    fun settings_alerts_countries() = capture { SettingsAlertsCountriesPreview() }

    @Test
    fun settings_alerts_off() = capture { SettingsAlertsOffPreview() }

    // The merged Calendar page renders the permission + feature toggle cards,
    // the celebration sources card, the two calendar listings, one collapsible
    // per country (15), and a flat "All" collapsible — well past the
    // class-level 640dp viewport. Stretch tall enough to capture the whole stack.
    @Test
    @Config(qualifiers = "w360dp-h1600dp-xhdpi")
    fun settings_calendar() = capture { SettingsCalendarPreview() }
    @Test fun settings_calendar_celebrations() = capture { SettingsCalendarCelebrationsPreview() }
    @Test
    @Config(qualifiers = "w360dp-h1200dp-xhdpi")
    fun settings_developer() = capture { SettingsDeveloperPreview() }
    @Test fun settings_privacy() = capture { SettingsPrivacyPreview() }
    // The MQTT card stretches well past the 640dp class-level viewport once
    // the discovery picker is showing hits + the full form (host / port /
    // TLS / username / password / topic + Save / Publish now / setup-guide
    // links). Same workaround as the Forecasters preview above but with a
    // taller viewport so every row fits in one frame.
    @Test
    @Config(qualifiers = "w360dp-h1600dp-xhdpi")
    fun settings_smart_home() = capture { SettingsSmartHomePreview() }
    @Test fun settings_garment_color_picker() = captureDialog { SettingsGarmentColorPickerPreview() }
    @Test fun settings_licenses() = capture { SettingsLicensesPreview() }
    @Test fun settings_license_details() = captureDialog { SettingsLicenseDetailsPreview() }

    // Meta-test: verifies that every `@Preview internal fun XxxPreview()` declared
    // in the app's `*Previews.kt` files has a corresponding `@Test` in this class.
    // Also checks the reverse — no stale `@Test` calling a preview that no longer
    // exists. Fails with a descriptive message listing the mismatch(es).
    //
    // Name mapping: "TodayInsightCardPreview" → remove "Preview" → "TodayInsightCard"
    //   → insert "_" at every lowercase→UPPERCASE boundary → "Today_Insight_Card"
    //   → lowercase → "today_insight_card". Consecutive-uppercase runs (e.g. "TShirt")
    //   are treated as one word because there is no lowercase→UPPERCASE boundary
    //   within the run, yielding "tshirt" rather than "t_shirt".
    @Test fun no_preview_without_snapshot() {
        val previewClasses = listOf(
            "app.clothescast.ui.LauncherIconPreviewsKt",
            "app.clothescast.ui.MenuPreviewsKt",
            "app.clothescast.ui.today.TodayPreviewsKt",
            "app.clothescast.ui.today.TodayAlertsPreviewsKt",
            "app.clothescast.ui.settings.SettingsPreviewsKt",
            "app.clothescast.ui.garment.GarmentDrawablePreviewsKt",
            "app.clothescast.notification.NotificationIconPreviewsKt",
            "app.clothescast.widget.WidgetPreviewsKt",
        ).map { Class.forName(it) }

        val allPreviewFunctions = previewClasses
            .flatMap { it.declaredMethods.toList() }
            .filter { !it.isSynthetic && !it.isBridge && it.name.endsWith("Preview") }
            .map { it.name }
            .toSortedSet()

        fun previewNameToTestName(name: String): String =
            name.removeSuffix("Preview")
                .replace(Regex("([a-z])([A-Z])"), "$1_$2")
                .lowercase()

        val expectedTestNames = allPreviewFunctions.map(::previewNameToTestName).toSortedSet()

        val captureTestNames = PreviewSnapshots::class.java.methods
            .filter { it.isAnnotationPresent(Test::class.java) && it.name != "no_preview_without_snapshot" }
            .map { it.name }
            .toSortedSet()

        val untested = expectedTestNames - captureTestNames
        val orphaned = captureTestNames - expectedTestNames

        val errors = buildList {
            if (untested.isNotEmpty()) {
                add("@Preview functions missing a snapshot @Test — add capture { XxxPreview() }: $untested")
            }
            if (orphaned.isNotEmpty()) {
                add("@Test methods without a matching @Preview function — rename to match or remove: $orphaned")
            }
        }
        check(errors.isEmpty()) { errors.joinToString("\n") }
    }
}
