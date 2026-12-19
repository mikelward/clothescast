package app.clothescast.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.PreviewSizeMode
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.ContentScale
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import app.clothescast.R
import app.clothescast.alerts.insightAlerts
import app.clothescast.alerts.withAlerts
import app.clothescast.diag.DiagLog
import app.clothescast.insight.InsightFormatter
import app.clothescast.ui.garment.OutfitCardInfoLines
import app.clothescast.ui.garment.STRIP_SURFACE_DARK_ARGB
import app.clothescast.ui.garment.STRIP_SURFACE_LIGHT_ARGB
import app.clothescast.ui.garment.conditionsCells
import app.clothescast.ui.garment.conditionsStripDescription
import app.clothescast.ui.garment.outfitCardInfoLines
import app.clothescast.ui.garment.renderConditionsStripBitmap
import kotlin.math.roundToInt

/**
 * A glanceable home-screen widget showing the day's conditions as a horizontal
 * strip: a feels-like thermometer and chance-of-rain droplet, plus wind and UV
 * cells when those are high enough to be worth acting on. It's the same
 * temperature / rain visual the outfit card (Cast / Home Assistant) draws at the
 * bottom, lifted onto the home screen and extended.
 *
 * Like [OutfitWidget] it reads the shared [app.clothescast.data.InsightCache]
 * and rasterizes pure-Canvas glyphs to a bitmap (via [renderConditionsStripBitmap])
 * shown through [ImageProvider]; refreshes are pushed by
 * [updateAllClothesCastWidgets] after each cache write, no per-widget polling.
 *
 * Wind tints by the Beaufort scale, UV by the WHO scale; both appear only above
 * their "notable" threshold. The strip renderer takes a list of discrete cells,
 * so further indicators (e.g. a current-temp marker) are additive.
 */
class ConditionsWidget : GlanceAppWidget() {

    private companion object {
        const val TAG = "ConditionsWidget"
        const val PREVIEW_WIDTH_DP = 280
        const val PREVIEW_HEIGHT_DP = 80
    }

    override val sizeMode: SizeMode = SizeMode.Exact

    override val previewSizeMode: PreviewSizeMode =
        SizeMode.Responsive(setOf(DpSize(PREVIEW_WIDTH_DP.dp, PREVIEW_HEIGHT_DP.dp)))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        // Shared loader: reads the THIS_PERIOD snapshot + prefs and derives
        // against the current prefs (so a unit / theme change reflects without
        // the cache moving), and returns null when the cached window has wholly
        // elapsed — so a day-stale snapshot shows the empty state and self-heals
        // rather than surfacing yesterday's range. NEXT_PERIOD is deliberately
        // not consulted: it's a pre-render of the upcoming window.
        provideLiveContent(context, { loadConditionsWidgetData(context) }) { data ->
            GlanceTheme {
                ConditionsWidgetContent(data.info, data.darkTheme)
            }
        }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val data = loadConditionsPreviewData(context)
        provideContent {
            GlanceTheme {
                ConditionsWidgetContent(data.info, data.darkTheme)
            }
        }
    }

    /** What the strip draws: its lines (null → empty state) and the in-app theme. */
    private data class ConditionsWidgetData(val info: OutfitCardInfoLines?, val darkTheme: Boolean)

    private suspend fun loadConditionsWidgetData(context: Context): ConditionsWidgetData {
        val loaded = loadCurrentInsight(context)
        return buildConditionsWidgetData(context, loaded?.first, loaded?.second)
    }

    private suspend fun loadConditionsPreviewData(context: Context): ConditionsWidgetData {
        val (insight, prefs) = loadPreviewInsight(context)
        return buildConditionsWidgetData(context, insight, prefs)
    }

    private suspend fun buildConditionsWidgetData(
        context: Context,
        insight: app.clothescast.core.domain.model.Insight?,
        prefs: app.clothescast.core.domain.model.UserPreferences?,
    ): ConditionsWidgetData {
        // Compute the strip's labels / fill fractions here (off the composition)
        // so the temperature + peak-rain math runs on this dispatcher, reusing
        // the exact helper the outfit card uses.
        val info = if (insight != null && prefs != null) {
            runCatching {
                val formatter = InsightFormatter.forRegion(context, prefs.region)
                outfitCardInfoLines(
                    context = context,
                    formatter = formatter,
                    hourly = insight.hourly,
                    temperatureUnit = prefs.temperatureUnit,
                    windSpeedUnit = prefs.windSpeedUnit,
                ).withAlerts(insightAlerts(context, prefs, insight))
            }.onFailure {
                // A formatter / strip-math failure blanks the widget to its
                // empty state; without a log that's indistinguishable from
                // "no data yet" when chasing a blank-widget report.
                DiagLog.w(TAG, it, "Conditions strip computation failed; showing empty state")
            }.getOrNull()
        } else {
            null
        }
        val darkTheme = prefs?.let { resolveDarkTheme(context, it.themeMode) } ?: false
        return ConditionsWidgetData(info, darkTheme)
    }
}

@Composable
private fun ConditionsWidgetContent(info: OutfitCardInfoLines?, darkTheme: Boolean) {
    val context = LocalContext.current
    val size = LocalSize.current
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            // Background tracks the same darkTheme as the strip's glyph/text
            // colours, not GlanceTheme.colors.widgetBackground — the latter
            // follows the device night mode, so a user who forces the app to
            // the opposite theme would otherwise get e.g. light-on-light text.
            .background(if (darkTheme) STRIP_DARK_SURFACE else STRIP_LIGHT_SURFACE)
            .cornerRadius(16.dp)
            .clickable(actionStartActivity(launchAppIntent(context)))
            .padding(STRIP_PADDING),
        contentAlignment = Alignment.Center,
    ) {
        // A blank tempLine means no hourly forecast cached yet — show the
        // shared empty-state copy rather than an empty strip.
        if (info == null || info.tempLine.isBlank()) {
            Text(
                text = context.getString(R.string.feels_like_widget_empty_title),
                style = TextStyle(
                    color = ColorProvider(if (darkTheme) STRIP_DARK_TEXT else STRIP_LIGHT_TEXT),
                    fontWeight = FontWeight.Medium,
                ),
            )
        } else {
            // Size the bitmap to the padded drawable area (not the full cell)
            // so ContentScale.Fit doesn't shrink it to fit the larger,
            // wrong-aspect cell and leave the labels needlessly small.
            val density = Density(context)
            val contentWidth = (size.width - STRIP_PADDING * 2).coerceAtLeast(1.dp)
            val contentHeight = (size.height - STRIP_PADDING * 2).coerceAtLeast(1.dp)
            val rawWidthPx = with(density) { contentWidth.toPx() }.toInt().coerceAtLeast(1)
            val rawHeightPx = with(density) { contentHeight.toPx() }.toInt().coerceAtLeast(1)
            // Clamp the render height so a tall cell can't balloon the strip; the
            // Image below centers the short bitmap vertically under Fit.
            val (widthPx, heightPx) = conditionsStripRenderSize(rawWidthPx, rawHeightPx)
            Image(
                provider = ImageProvider(
                    renderConditionsStripBitmap(
                        context = context,
                        cells = conditionsCells(info),
                        widthPx = widthPx,
                        heightPx = heightPx,
                        darkTheme = darkTheme,
                    ),
                ),
                contentDescription = conditionsStripDescription(context, info),
                contentScale = ContentScale.Fit,
                modifier = GlanceModifier.fillMaxSize(),
            )
        }
    }
}

private val STRIP_PADDING = 8.dp

// The conditions strip is a wide, short band — its on-screen twin is a fixed
// 36dp-tall row (TodayScreen.ConditionsStrip), and the widget defaults to a 3x1
// cell. A launcher can hand it a far taller cell, most visibly a lock-screen
// host that gives it a large near-square card; rendering the strip at the cell's
// own aspect then blows the thermometer and label up to fill the height. Clamp
// the render height so the bitmap never falls below [MIN_STRIP_ASPECT] wide:tall,
// so ContentScale.Fit centers a proportioned strip in a tall cell instead of
// ballooning it. A cell already wider than that (the 3x1 default is ~4.5:1) is
// left untouched.
internal fun conditionsStripRenderSize(widthPx: Int, heightPx: Int): Pair<Int, Int> {
    val w = widthPx.coerceAtLeast(1)
    val maxHeight = (w / MIN_STRIP_ASPECT).roundToInt().coerceAtLeast(1)
    return w to heightPx.coerceIn(1, maxHeight)
}

private const val MIN_STRIP_ASPECT = 3f

// Surface + text colours for the strip, keyed off the resolved app theme so the
// widget honours the in-app ThemeMode rather than the device night mode. The
// surfaces are shared with the render layer (and snapshot tests) so they can't
// drift; the red/blue glyph fills read on both.
private val STRIP_LIGHT_SURFACE = Color(STRIP_SURFACE_LIGHT_ARGB)
private val STRIP_DARK_SURFACE = Color(STRIP_SURFACE_DARK_ARGB)
private val STRIP_LIGHT_TEXT = Color(0xFF1A1A1A)
private val STRIP_DARK_TEXT = Color(0xFFECECEC)

