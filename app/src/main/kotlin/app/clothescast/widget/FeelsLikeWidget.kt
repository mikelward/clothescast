package app.clothescast.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Bundle
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import android.util.DisplayMetrics
import android.util.SizeF
import androidx.core.net.toUri
import androidx.core.os.BundleCompat
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LocalAppWidgetOptions
import androidx.glance.appwidget.PreviewSizeMode
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import app.clothescast.ClothesCastApplication
import app.clothescast.MainActivity
import app.clothescast.R
import app.clothescast.core.domain.model.DailyForecast
import app.clothescast.core.domain.model.HourlyForecast
import app.clothescast.core.domain.model.Insight
import app.clothescast.core.domain.model.ThemeMode
import app.clothescast.core.domain.model.UserPreferences
import app.clothescast.diag.DiagLog
import app.clothescast.ui.theme.ClothesCastTheme
import app.clothescast.ui.today.PAGE_WEEK
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Home-screen widgets exposing the Today screen's feels-like chart. Two flavours
 * the user can place independently:
 *
 *  - [FeelsLikeWidget] — the current 12-hour period's hourly feels-like line,
 *    matching pager page 0 (Today / Tonight). Tapping opens the app there.
 *  - [SevenDayFeelsLikeWidget] — the next-7-days feels-like line, matching pager
 *    page 2. Tapping opens the app on the 7-day page.
 *
 * Glance can't host the Compose/Vico chart (it emits RemoteViews), so each
 * widget rasterises the **real** [WidgetForecastChart] — the in-app
 * `ForecastChart` with the legend dropped — to a bitmap via
 * [renderComposableToBitmap] and shows it as an [Image]. Rendering the real
 * composable (rather than a hand-drawn lookalike) keeps the widget's colours,
 * fonts, tick spacing and line shape identical to the screen. The bitmap is
 * themed with the user's palette + dark-mode pref so it matches the app exactly.
 *
 * Both read the same [app.clothescast.data.InsightCache] the Today screen does.
 * Refreshes are pushed by [updateAllClothesCastWidgets] after each cache write /
 * settings change; there's no per-widget polling.
 */
class FeelsLikeWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Exact

    override val previewSizeMode: PreviewSizeMode =
        SizeMode.Responsive(setOf(DpSize(CHART_PREVIEW_WIDTH_DP.dp, CHART_PREVIEW_HEIGHT_DP.dp)))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideLiveContent(context, { buildCharts(context, id, weekly = false) }) { charts ->
            GlanceTheme {
                ChartWidgetContent(charts = charts, page = THIS_PERIOD_PAGE, labelRes = R.string.feels_like_widget_label)
            }
        }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val charts = buildPreviewCharts(context, weekly = false)
        provideContent {
            GlanceTheme {
                ChartWidgetContent(charts = charts, page = THIS_PERIOD_PAGE, labelRes = R.string.feels_like_widget_label)
            }
        }
    }
}

class SevenDayFeelsLikeWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Exact

    override val previewSizeMode: PreviewSizeMode =
        SizeMode.Responsive(setOf(DpSize(CHART_PREVIEW_WIDTH_DP.dp, CHART_PREVIEW_HEIGHT_DP.dp)))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideLiveContent(context, { buildCharts(context, id, weekly = true) }) { charts ->
            GlanceTheme {
                ChartWidgetContent(charts = charts, page = WEEK_PAGE, labelRes = R.string.feels_like_week_widget_label)
            }
        }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val charts = buildPreviewCharts(context, weekly = true)
        provideContent {
            GlanceTheme {
                ChartWidgetContent(charts = charts, page = WEEK_PAGE, labelRes = R.string.feels_like_week_widget_label)
            }
        }
    }
}

/** Default 4x3 widget-picker preview dimensions in dp for the chart widgets. */
internal const val CHART_PREVIEW_WIDTH_DP = 320f
internal const val CHART_PREVIEW_HEIGHT_DP = 180f

/** Pager pages the tap intents deep-link to — page 0 is the current period, [PAGE_WEEK] the 7-day deck. */
internal const val THIS_PERIOD_PAGE = 0
private const val WEEK_PAGE = PAGE_WEEK

// Fallback render size for the off-screen chart bitmap (3:1, mid-range). Used
// only when the launcher hasn't reported the widget's cell size yet (e.g. the
// picker preview); once it has, [renderForCells] renders at each cell's own
// shape so the chart fills the space the user gave it.
private const val RENDER_WIDTH_PX = 720
private const val RENDER_HEIGHT_PX = 240

// Bounds on the derived bitmap dimensions: small enough that a sliver-sized cell
// still renders something legible, capped so a stretched-out widget can't ask
// for a multi-megapixel bitmap on each refresh.
private const val MIN_RENDER_PX = 240
private const val MAX_RENDER_PX = 1600

// Upper bound on how long the off-screen compose+settle may take before we give
// up and show the empty state. Generous — a widget refresh is infrequent — but
// bounded so a composable that never settles can't wedge the worker.
internal const val RENDER_TIMEOUT_MS = 4000L

/**
 * Shared Glance shell for the chart widgets (feels-like and chance of rain):
 * the rasterised chart in [charts] rendered for the cell being composed (the
 * widgets use SizeMode.Exact, so this runs once per cell size), or the "no
 * forecast yet" empty state when there's none. Tapping opens Today on [page].
 *
 * The shell paints a background only for the empty state. With a chart, the
 * bitmap's own card is the widget's surface: it's themed from the in-app
 * theme setting, while GlanceTheme follows the system, so a shell background
 * behind it showed as a mismatched border (a light frame round a dark chart)
 * whenever the two disagreed.
 */
@Composable
internal fun ChartWidgetContent(charts: WidgetCharts, page: Int, @StringRes labelRes: Int) {
    val context = LocalContext.current
    val size = LocalSize.current
    val widthDp = size.width.value
    val heightDp = size.height.value
    val rendered = charts.rendered
    val closest = rendered.getOrNull(closestSizeIndex(rendered.map { it.widthDp to it.heightDp }, widthDp, heightDp))
    val options = LocalAppWidgetOptions.current
    val cells = remember(options) { cellSizesFromOptions(options).first }
    // A resize while Glance keeps this session open recomposes for the new
    // size without calling provideGlance again, so the bitmaps rendered there
    // can be for a size the widget no longer has: fitted into the new cell,
    // the chart came out letterboxed and with shrunken text. Render one for
    // the cell being composed, showing the nearest until it's ready. Only for
    // the sizes the up-front renders would cover ([distinctCellSizes] caps
    // them): Glance composes every listed size at once, each holding its own
    // bitmap, so a launcher listing many sizes can't make every one carry a
    // new bitmap in the update.
    val bitmapState = produceState(closest?.bitmap, charts, widthDp, heightDp) {
        value = closest?.bitmap
        if (closest != null && !closest.fits(widthDp, heightDp) && isUsableCell(cells, widthDp, heightDp)) {
            DiagLog.i(
                TAG,
                "Widget: chart cell resized to %.0fx%.0f dp; rendering for it",
                widthDp,
                heightDp,
            )
            charts.renderResized(widthDp, heightDp)?.let { value = it }
        }
    }
    val bitmap = bitmapState.value
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .let { if (bitmap == null) it.background(GlanceTheme.colors.widgetBackground) else it }
            .cornerRadius(16.dp)
            .clickable(actionStartActivity(chartTapIntent(context, page))),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap == null) {
            EmptyContent()
        } else {
            Image(
                provider = ImageProvider(bitmap),
                contentDescription = context.getString(labelRes),
                contentScale = ContentScale.Fit,
                modifier = GlanceModifier.fillMaxSize().padding(4.dp),
            )
        }
    }
}

@Composable
private fun EmptyContent() {
    val context = LocalContext.current
    Column(
        modifier = GlanceModifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = context.getString(R.string.feels_like_widget_empty_title),
            style = TextStyle(color = GlanceTheme.colors.onSurface, fontWeight = FontWeight.Medium),
        )
        Spacer(modifier = GlanceModifier.height(2.dp))
        Text(
            text = context.getString(R.string.widget_empty_subtitle),
            style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant),
        )
    }
}

// ACTION_VIEW + the Today deep link (optionally carrying ?page=) mirrors
// MainActivity.todayTapIntent, which already lands notification taps on Today
// reliably. The explicit component + action + data tuple keeps the Glance
// trampoline happy (see OutfitWidget.launchAppIntent for the failure mode an
// under-specified intent hit). NEW_TASK is required because the widget launches
// from a non-activity context.
private fun chartTapIntent(context: Context, page: Int): Intent =
    Intent(Intent.ACTION_VIEW, MainActivity.todayPageUri(page).toUri(), context, MainActivity::class.java)
        .apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
        }

// Loads the cached insight, derives the chart inputs, and rasterises the real
// WidgetForecastChart off-screen, once per cell size. Returns empty (→ empty
// state) when there's no cached forecast yet or every render fails / times
// out, so a flaky render degrades to "tap to open" rather than crashing the
// launcher.
private suspend fun buildCharts(context: Context, id: GlanceId, weekly: Boolean): WidgetCharts {
    val (insight, prefs) = loadCurrentInsight(context) ?: return WidgetCharts.EMPTY
    val render = feelsLikeChartRenderer(context, insight, prefs, weekly) ?: return WidgetCharts.EMPTY
    return renderForCells(context, id, render)
}

private suspend fun buildPreviewCharts(context: Context, weekly: Boolean): WidgetCharts {
    val (insight, prefs) = loadPreviewInsight(context)
    val render = feelsLikeChartRenderer(context, insight, prefs, weekly) ?: return WidgetCharts.EMPTY
    return renderForPreview(context, render)
}

private fun feelsLikeChartRenderer(
    context: Context,
    insight: Insight,
    prefs: UserPreferences,
    weekly: Boolean,
): (suspend (widthPx: Int, heightPx: Int, densityDpi: Int) -> Bitmap?)? {
    val hourly: List<HourlyForecast>
    val days: List<DailyForecast>?
    val startDate: LocalDate
    if (weekly) {
        // The forecast now carries 14 days (days 2-14 in upcomingDays) to feed
        // the Today screen's second week page; the widget's weekly chart stays a
        // 7-day view, so cap to today + the next six days.
        val weekDays = listOfNotNull(insight.currentDay) + insight.upcomingDays.take(6)
        if (weekDays.size < 2) return null
        val flat = weekDays.flatMap { it.hourly }
        if (flat.size < 2) return null
        hourly = flat
        days = weekDays
        startDate = weekDays.first().date
    } else {
        if (insight.hourly.size < 2) return null
        hourly = insight.hourly
        days = null
        startDate = insight.forDate
    }

    val zone = insight.forecastZone ?: ZoneId.systemDefault()
    val now = LocalDateTime.now(zone)
    val darkTheme = resolveDarkTheme(context, prefs.themeMode)
    val palette = prefs.colorPalette

    return { widthPx, heightPx, densityDpi ->
        val bitmap = withTimeoutOrNull(RENDER_TIMEOUT_MS) {
            renderComposableToBitmap(context, widthPx, heightPx, densityDpi) {
                ClothesCastTheme(darkTheme = darkTheme, colorPalette = palette) {
                    WidgetForecastChart(
                        hourly = hourly,
                        days = days,
                        temperatureUnit = prefs.temperatureUnit,
                        timeFormat = prefs.timeFormat,
                        startDate = startDate,
                        now = now,
                        // Fill the bitmap we sized to the cell, so the chart scales
                        // with the available space rather than wrapping a fixed height.
                        fillHeight = true,
                    )
                }
            }
        }
        if (bitmap == null) {
            DiagLog.w(
                TAG,
                "Chart bitmap null for %s widget (%s hourly pts) — render failed/blank/timeout; showing empty state",
                if (weekly) "7-day" else "period",
                hourly.size,
            )
        }
        bitmap
    }
}

/** A chart bitmap rendered for one cell size the launcher reported, in dp. */
internal class SizedChart(val widthDp: Float, val heightDp: Float, val bitmap: Bitmap) {
    /** Whether this was rendered for a [widthDp] x [heightDp] cell, to the whole dp. */
    fun fits(widthDp: Float, heightDp: Float): Boolean = renderedFor(this.widthDp, this.heightDp, widthDp, heightDp)
}

/** Whether a [widthDp] x [heightDp] composition is one of the usable [cells]. */
internal fun isUsableCell(cells: List<Pair<Float, Float>>, widthDp: Float, heightDp: Float): Boolean =
    cells.any { (w, h) -> renderedFor(w, h, widthDp, heightDp) }

/** Whether a bitmap rendered for [renderedWidthDp] x [renderedHeightDp] is the one for a [widthDp] x [heightDp] cell. */
internal fun renderedFor(renderedWidthDp: Float, renderedHeightDp: Float, widthDp: Float, heightDp: Float): Boolean =
    abs(renderedWidthDp - widthDp) < SIZE_MATCH_DP && abs(renderedHeightDp - heightDp) < SIZE_MATCH_DP

private const val SIZE_MATCH_DP = 1f

/**
 * The chart bitmaps a widget renders up front, one per cell size the launcher
 * reported, and [renderCell] to render one for a cell size reported later.
 * [renderCell] is null when there's nothing to draw (no cached forecast).
 */
internal class WidgetCharts(
    val rendered: List<SizedChart>,
    renderCell: (suspend (widthDp: Float, heightDp: Float) -> Bitmap?)?,
) {
    private val resized = renderCell?.let { ResizeRenders(MAX_CELL_SIZES, it) }

    /**
     * A bitmap for a cell size reported after [rendered], or null to keep
     * showing the nearest. See [ResizeRenders].
     */
    suspend fun renderResized(widthDp: Float, heightDp: Float): Bitmap? = resized?.get(widthDp, heightDp)

    companion object {
        val EMPTY = WidgetCharts(emptyList(), null)
    }
}

/**
 * Renders for cell sizes reported after a widget's up-front list. Glance
 * composes every listed size at once and a drag passes through many, so
 * renders run one at a time (one off-screen display and bitmap in flight, not
 * one per size), and the last [capacity] finished ones are kept by whole-dp
 * size, so a size seen again in the session is reused, not rendered again. A
 * render canceled because its size was superseded is simply dropped.
 */
internal class ResizeRenders<T : Any>(
    private val capacity: Int,
    private val render: suspend (widthDp: Float, heightDp: Float) -> T?,
) {
    private val lock = Mutex()
    private val recent = object : LinkedHashMap<Pair<Int, Int>, T>(capacity, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<Int, Int>, T>): Boolean = size > capacity
    }

    suspend fun get(widthDp: Float, heightDp: Float): T? = lock.withLock {
        val key = widthDp.roundToInt() to heightDp.roundToInt()
        recent[key] ?: render(widthDp, heightDp)?.also { recent[key] = it }
    }
}

// The cell sizes the widget can be shown at, in dp. On API 31+ (our minSdk) the
// launcher lists the real sizes in OPTION_APPWIDGET_SIZES — usually one per
// orientation — and Glance's SizeMode.Exact composes once for each of them, so
// rendering a bitmap per listed size lets the shown image match its cell
// exactly. The older MIN/MAX width/height pair is only a range, and reading the
// "portrait" corner of it guessed wrong on some launchers: a tablet reported a
// 356x55 dp cell for a much taller widget, so the chart was drawn short and
// letterboxed. That pair is now just the fallback for a launcher that lists no
// sizes, rendered for both orientations. Empty when nothing is reported yet
// (e.g. the picker preview).
internal fun chartCellSizesDp(context: Context, id: GlanceId): List<Pair<Float, Float>> {
    val options = runCatching {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        AppWidgetManager.getInstance(context).getAppWidgetOptions(appWidgetId)
    }.onFailure { DiagLog.w(TAG, it, "Widget: reading cell size failed; using default aspect") }
        .getOrNull() ?: return emptyList()
    val (usable, listed) = cellSizesFromOptions(options)
    DiagLog.i(
        TAG,
        "Widget: chart cells %s dp (%s)",
        usable.joinToString { "%.0fx%.0f".format(java.util.Locale.ROOT, it.first, it.second) },
        if (listed) "listed" else "min/max fallback",
    )
    return usable
}

/**
 * The usable cell sizes in [options] (see [chartCellSizesDp]), and whether the
 * launcher listed them rather than leaving them to the MIN/MAX fallback.
 */
internal fun cellSizesFromOptions(options: Bundle): Pair<List<Pair<Float, Float>>, Boolean> {
    val listed = BundleCompat.getParcelableArrayList(options, AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)
        .orEmpty()
        .map { it.width to it.height }
    val sizes = listed.ifEmpty {
        // Without a listed size, Glance's Exact mode composes for both
        // orientations' estimates from the MIN/MAX pair — portrait is
        // MIN width x MAX height, landscape MAX width x MIN height — so render
        // both, letting each composition find its own shape.
        val minW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).toFloat()
        val maxW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH).toFloat()
        val minH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT).toFloat()
        val maxH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).toFloat()
        listOf(minW to maxH, maxW to minH)
    }
    return distinctCellSizes(sizes) to listed.isNotEmpty()
}

// Drops non-positive and duplicate sizes (to the whole dp), and caps the count
// so a launcher listing many sizes can't multiply the render work and the
// bitmap memory every RemoteViews update carries.
internal fun distinctCellSizes(sizes: List<Pair<Float, Float>>): List<Pair<Float, Float>> =
    sizes.filter { it.first > 0f && it.second > 0f }
        .distinctBy { it.first.roundToInt() to it.second.roundToInt() }
        .take(MAX_CELL_SIZES)

private const val MAX_CELL_SIZES = 4

/**
 * Renders [render] once per cell size the widget can show at, each bitmap at
 * that cell's own shape, so the chart fills whichever cell is on screen. Falls
 * back to one mid-range 3:1 bitmap when no size is reported yet. Sizes whose
 * render fails are dropped; an empty result means the empty state.
 *
 * [render] gets the bitmap size and the density to lay out at. When
 * [scaleRenderSize] grows or shrinks a bitmap away from the cell's own pixels
 * (a short cell is raised to the minimum render height), the density scales
 * by the same factor, so the content still lays out at the cell's dp size
 * (down to a minimum layout height, see [renderDensityDpi]).
 * Rendering the bigger bitmap at the device density instead laid the chart out
 * on a larger dp canvas, and its text and padding came out shrunk once the
 * image was fitted back to the cell, by an amount that depended on the cell's
 * height, so two widgets side by side looked different sizes.
 */
internal suspend fun renderForCells(
    context: Context,
    id: GlanceId,
    render: suspend (widthPx: Int, heightPx: Int, densityDpi: Int) -> Bitmap?,
): WidgetCharts {
    val cells = chartCellSizesDp(context, id)
    val metrics = context.resources.displayMetrics
    val renderCell: suspend (Float, Float) -> Bitmap? = { widthDp, heightDp ->
        val (widthPx, heightPx) = scaleRenderSize(
            (widthDp * metrics.density).roundToInt(),
            (heightDp * metrics.density).roundToInt(),
        )
        render(
            widthPx,
            heightPx,
            renderDensityDpi(widthPx, heightPx, widthDp, context.resources.configuration.fontScale),
        )
    }
    val rendered = if (cells.isEmpty()) {
        listOfNotNull(
            render(RENDER_WIDTH_PX, RENDER_HEIGHT_PX, metrics.densityDpi)?.let {
                SizedChart(RENDER_WIDTH_PX / metrics.density, RENDER_HEIGHT_PX / metrics.density, it)
            },
        )
    } else {
        cells.mapNotNull { (widthDp, heightDp) -> renderCell(widthDp, heightDp)?.let { SizedChart(widthDp, heightDp, it) } }
    }
    // Every render failed: the empty state, not a later retry per resize.
    return if (rendered.isEmpty()) WidgetCharts.EMPTY else WidgetCharts(rendered, renderCell)
}

/**
 * Renders a single chart bitmap for Android 15+ widget-picker previews, where
 * there is no placed [GlanceId] or launcher-reported cell list yet. Uses the
 * same density scaling as [renderForCells] so text and padding match a real
 * 4x3 widget.
 */
internal suspend fun renderForPreview(
    context: Context,
    render: suspend (widthPx: Int, heightPx: Int, densityDpi: Int) -> Bitmap?,
): WidgetCharts {
    val metrics = context.resources.displayMetrics
    val (widthPx, heightPx) = scaleRenderSize(
        (CHART_PREVIEW_WIDTH_DP * metrics.density).roundToInt(),
        (CHART_PREVIEW_HEIGHT_DP * metrics.density).roundToInt(),
    )
    val densityDpi = renderDensityDpi(
        widthPx = widthPx,
        heightPx = heightPx,
        widthDp = CHART_PREVIEW_WIDTH_DP,
        fontScale = context.resources.configuration.fontScale,
    )
    val bitmap = render(widthPx, heightPx, densityDpi) ?: return WidgetCharts.EMPTY
    return WidgetCharts(
        rendered = listOf(SizedChart(CHART_PREVIEW_WIDTH_DP, CHART_PREVIEW_HEIGHT_DP, bitmap)),
        renderCell = null,
    )
}

/**
 * The density that lays [widthDp] of content across [widthPx] pixels, so a
 * bitmap scaled away from the cell's own pixels keeps the cell's dp layout.
 * [scaleRenderSize] scales both sides by one factor, so the width alone fixes it.
 *
 * Capped so the layout is never shorter than [minLayoutHeightDp] for the
 * user's [fontScale]: a truly short cell laid out at its own height would leave
 * the chart no room under the cards' fixed chrome. Below that the content
 * shrinks with the cell instead, which is the most a cell that short can show.
 */
internal fun renderDensityDpi(widthPx: Int, heightPx: Int, widthDp: Float, fontScale: Float = 1f): Int {
    val cellDpi = widthPx * DisplayMetrics.DENSITY_DEFAULT / widthDp
    val minHeightDpi = heightPx * DisplayMetrics.DENSITY_DEFAULT / minLayoutHeightDp(fontScale)
    return minOf(cellDpi, minHeightDpi).roundToInt().coerceAtLeast(1)
}

/**
 * The shortest layout that still leaves the chart usable: the cards' fixed
 * padding and spacing, a subtitle at its widget maximum of two lines (which
 * grow with the font scale), and a minimum plot.
 */
internal fun minLayoutHeightDp(fontScale: Float): Float =
    CARD_CHROME_DP + WIDGET_SUBTITLE_LINES * SUBTITLE_LINE_DP * fontScale.coerceAtLeast(1f) + MIN_PLOT_DP

// 12 dp padding top and bottom plus the 8 dp gap above the chart.
private const val CARD_CHROME_DP = 32f
// The widget caps the subtitle at two lines of bodyMedium (20 sp line height).
private const val WIDGET_SUBTITLE_LINES = 2
private const val SUBTITLE_LINE_DP = 20f
private const val MIN_PLOT_DP = 68f

/**
 * The index of the size in [sizes] closest to the cell Glance is composing for
 * ([widthDp] x [heightDp]): an exact match when the launcher's listed size is
 * the one shown, otherwise the nearest, so a launcher that reports slightly
 * different numbers still gets the right orientation's bitmap.
 */
internal fun closestSizeIndex(sizes: List<Pair<Float, Float>>, widthDp: Float, heightDp: Float): Int =
    sizes.indices.minByOrNull { i ->
        val (w, h) = sizes[i]
        abs(w - widthDp) + abs(h - heightDp)
    } ?: -1

/**
 * Keeps a [widthPx]×[heightPx] bitmap within [MIN_RENDER_PX]..[MAX_RENDER_PX]
 * on each side where possible, preserving its aspect: scaled down when the
 * longer side is over the cap, up when the shorter is under the floor (the cap
 * wins for an extreme aspect, so the bitmap never exceeds it).
 */
internal fun scaleRenderSize(widthPx: Int, heightPx: Int): Pair<Int, Int> {
    val longer = maxOf(widthPx, heightPx)
    val shorter = minOf(widthPx, heightPx)
    val scale = when {
        longer > MAX_RENDER_PX -> MAX_RENDER_PX.toFloat() / longer
        shorter < MIN_RENDER_PX -> minOf(MIN_RENDER_PX.toFloat() / shorter, MAX_RENDER_PX.toFloat() / longer)
        else -> 1f
    }
    return (widthPx * scale).roundToInt().coerceAtLeast(1) to (heightPx * scale).roundToInt().coerceAtLeast(1)
}

// Mirrors MainActivity's theme resolution so the widget's dark mode tracks the
// in-app ThemeMode preference rather than only the system setting.
internal fun resolveDarkTheme(context: Context, themeMode: ThemeMode): Boolean = when (themeMode) {
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
    ThemeMode.SYSTEM -> (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES
}

/**
 * One kind of ClothesCast widget: its manifest [receiver] and a fresh instance
 * of the [GlanceAppWidget] that draws it. [label] names it in the log.
 */
internal class ClothesCastWidgetKind(
    val label: String,
    val receiver: Class<out GlanceAppWidgetReceiver>,
    val widget: () -> GlanceAppWidget,
)

/** Every ClothesCast widget kind, each paired with the widget its receiver hosts. */
internal val CLOTHESCAST_WIDGET_KINDS: List<ClothesCastWidgetKind> = listOf(
    ClothesCastWidgetKind("Outfit", OutfitWidgetReceiver::class.java) { OutfitWidget() },
    ClothesCastWidgetKind("Feels-like", FeelsLikeWidgetReceiver::class.java) { FeelsLikeWidget() },
    ClothesCastWidgetKind("7-day feels-like", SevenDayFeelsLikeWidgetReceiver::class.java) { SevenDayFeelsLikeWidget() },
    ClothesCastWidgetKind("Chance of rain", ChanceOfRainWidgetReceiver::class.java) { ChanceOfRainWidget() },
    ClothesCastWidgetKind("Conditions", ConditionsWidgetReceiver::class.java) { ConditionsWidget() },
)

/**
 * The app widget IDs placed for [kind], asked of the platform by the kind's
 * receiver component — whose name the manifest pins, so it is the same in
 * every build.
 *
 * Not Glance's `updateAll` / `getGlanceIds`: those find a widget's IDs through
 * a saved receiver -> widget-class-name map, written by an earlier run. R8
 * renames the widget classes in a release build, and a build that shuffles
 * those names leaves the saved map pointing a receiver at whichever class now
 * has its old name. After one such update `OutfitWidget().updateAll()` drew
 * the outfit into the feels-like and chance-of-rain widgets, and their own
 * widgets no longer found their IDs at all.
 */
internal fun placedWidgetIds(context: Context, kind: ClothesCastWidgetKind): IntArray =
    AppWidgetManager.getInstance(context)?.getAppWidgetIds(ComponentName(context, kind.receiver)) ?: IntArray(0)

/**
 * Pushes a fresh render to every placed ClothesCast widget. Called after each
 * cache write (the worker) and after settings changes that affect what the
 * widgets show (temperature unit / time format / theme on the charts, outfit on
 * [OutfitWidget]). Each widget kind is updated from its own receiver's IDs
 * (see [placedWidgetIds]). Each update is guarded independently so one widget
 * type failing to bind doesn't starve the others — but cancellation rethrows
 * so a cancelled caller unwinds instead of marching through the remaining
 * widgets.
 */
internal suspend fun updateAllClothesCastWidgets(context: Context) {
    val glanceManager = GlanceAppWidgetManager(context)
    for (kind in CLOTHESCAST_WIDGET_KINDS) {
        runCatching {
            val ids = placedWidgetIds(context, kind)
            if (ids.isEmpty()) return@runCatching
            val widget = kind.widget()
            ids.forEach { id -> widget.update(context, glanceManager.getGlanceIdBy(id)) }
        }.onFailure {
            if (it is CancellationException) throw it
            DiagLog.w(TAG, it, "%s widget update failed.", kind.label)
        }
    }
    // Keep Android 15+ widget-picker previews current even when no widgets are
    // placed on the home screen yet (deduped + rate-limit backed off inside).
    // Launch asynchronously on applicationScope rather than awaiting inline:
    // rendering off-screen chart previews + platform setWidgetPreviews() IPCs
    // takes several seconds (and can contend on the coordinator's mutex with
    // startup publishing), which must never block FetchAndNotifyWorker's
    // delivery / UI refresh spinner or WidgetRefreshReceiver's broadcast window.
    val app = context.applicationContext as? ClothesCastApplication
    if (app != null) {
        app.applicationScope.launch {
            runCatching {
                publishWidgetPreviewsIfNeeded(app)
            }.onFailure {
                if (it is CancellationException) throw it
                DiagLog.w(TAG, it, "Widget picker preview publish failed.")
            }
        }
    }
}

private const val TAG = "Widget"
