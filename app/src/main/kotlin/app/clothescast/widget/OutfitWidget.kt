package app.clothescast.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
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
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import app.clothescast.MainActivity
import app.clothescast.R
import app.clothescast.core.domain.model.ForecastPeriod
import app.clothescast.core.domain.model.Insight
import app.clothescast.core.domain.model.OutfitSuggestion
import app.clothescast.ui.garment.bottomDrawable
import app.clothescast.ui.garment.outfitBottomDefaults
import app.clothescast.ui.garment.outfitGarmentCaption
import app.clothescast.ui.garment.outfitGarmentCaptionLineCount
import app.clothescast.ui.garment.renderOutfitBitmap
import app.clothescast.ui.garment.renderCarriedFigureBitmap
import app.clothescast.ui.garment.renderHeadFigureBitmap
import app.clothescast.ui.garment.renderTopWithHandsBitmap

/**
 * A glanceable home-screen widget showing the current period's outfit — top icon,
 * bottom icon, and the period label ("Today" / "Tonight"). Tapping the widget
 * opens the app.
 *
 * The widget reads the same [app.clothescast.data.InsightCache] the Today screen
 * does, so it stays in lockstep with whatever the app last computed. Refreshes
 * are pushed by [app.clothescast.work.FetchAndNotifyWorker] after each cache
 * write via updateAllClothesCastWidgets(context); there's no per-widget polling.
 *
 * Sizing is adaptive ([SizeMode.Exact] — minSdk 31 makes that safe): icon and
 * text sizes scale with the widget's shortest side so a stretched widget looks
 * deliberately bigger rather than centred-with-whitespace, and once the widget
 * is wide enough to fit two columns it splits into the current period plus the
 * next one ("Today + Tonight" on a morning insight, "Tonight + Tomorrow" on an
 * evening one) — same convention as the Today screen's OutfitPreviewRow.
 */
class OutfitWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Exact

    override val previewSizeMode: PreviewSizeMode =
        SizeMode.Responsive(setOf(DpSize(OUTFIT_PREVIEW_SIZE_DP.dp, OUTFIT_PREVIEW_SIZE_DP.dp)))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        // Shared loader: reads the THIS_PERIOD snapshot + prefs and derives the
        // insight against the current prefs — so a settings change picked up by
        // an updateAll() reflects the new outfit / mention mode without the cache
        // itself having moved — and returns null when the cached window has
        // wholly elapsed, so a day-stale snapshot shows the empty state and
        // self-heals rather than surfacing the wrong outfit. THIS_PERIOD
        // specifically (not "freshest of either slot"): NEXT_PERIOD is a
        // pre-render of the upcoming window and would surface "Tonight" while
        // the user is still in the daytime window the morning worker delivered.
        provideLiveContent(context, { loadOutfitWidgetData(context) }) { data ->
            GlanceTheme {
                OutfitWidgetContent(
                    data.insight,
                    data.topColors,
                    data.bottomColors,
                    data.handsColors,
                    data.carriedColors,
                    data.outerColors,
                    data.headColors,
                )
            }
        }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val data = loadOutfitPreviewData(context)
        provideContent {
            GlanceTheme {
                OutfitWidgetContent(
                    data.insight,
                    data.topColors,
                    data.bottomColors,
                    data.handsColors,
                    data.carriedColors,
                    data.outerColors,
                    data.headColors,
                )
            }
        }
    }
}

private const val OUTFIT_PREVIEW_SIZE_DP = 180

/** What [OutfitWidget] draws: the current insight (null → empty state) and the colour overrides. */
private data class OutfitWidgetData(
    val insight: Insight?,
    val topColors: Map<OutfitSuggestion.Top, Long>,
    val bottomColors: Map<OutfitSuggestion.Bottom, Long>,
    val handsColors: Map<OutfitSuggestion.Hands, Long>,
    val carriedColors: Map<OutfitSuggestion.Carried, Long>,
    val outerColors: Map<OutfitSuggestion.Outer, Long>,
    val headColors: Map<OutfitSuggestion.Head, Long>,
)

private suspend fun loadOutfitWidgetData(context: Context): OutfitWidgetData {
    val loaded = loadCurrentInsight(context)
    val prefs = loaded?.second
    // Per-garment colour overrides — empty when the user hasn't customised.
    // Pulled here (not inside the Composable) so the bitmap rasterizer can
    // run on this dispatcher rather than during composition.
    return OutfitWidgetData(
        insight = loaded?.first,
        topColors = prefs?.outfitTopColors ?: emptyMap(),
        bottomColors = prefs?.outfitBottomColors ?: emptyMap(),
        handsColors = prefs?.outfitHandsColors ?: emptyMap(),
        carriedColors = prefs?.outfitCarriedColors ?: emptyMap(),
        outerColors = prefs?.outfitOuterColors ?: emptyMap(),
        headColors = prefs?.outfitHeadColors ?: emptyMap(),
    )
}

private suspend fun loadOutfitPreviewData(context: Context): OutfitWidgetData {
    val (insight, prefs) = loadPreviewInsight(context)
    return OutfitWidgetData(
        insight = insight,
        topColors = prefs.outfitTopColors,
        bottomColors = prefs.outfitBottomColors,
        handsColors = prefs.outfitHandsColors,
        carriedColors = prefs.outfitCarriedColors,
        outerColors = prefs.outfitOuterColors,
        headColors = prefs.outfitHeadColors,
    )
}

// Threshold at which we split into two columns: each column needs roughly the
// width of a default-sized single-column widget (~120dp), so a 240dp+ widget is
// the minimum that doesn't cramp either side. We additionally gate on
// landscape-or-square orientation — a portrait cell wide enough to clear this
// bar still ends up with 1:2 tall+narrow columns once halved, which renders
// the icons floating in horizontal whitespace; in that shape the single-column
// layout fills the cell better and reads as "one outfit" to match the visual.
private val SIDE_BY_SIDE_MIN_WIDTH = 240.dp

// Upper bound on the per-icon bitmap dimension we rasterize for ImageProvider.
// Two ARGB bitmaps at this size cost ~2 MB total (512 * 512 * 4 bytes * 2),
// which sits comfortably under the RemoteViews-update bitmap budget (roughly
// screen-size-in-bytes * 1.5) even on the smallest screens we support.
// At 3x density this covers icons up to ~170dp, which is past anything a
// launcher will sensibly stretch to; beyond that the Image scales the bitmap
// up rather than allocating a bigger one.
private const val MAX_ICON_BITMAP_PX = 512


// Glance 1.1.x's actionStartActivity<MainActivity>() crashed in the wild with
// "List adapter activity trampoline invoked without specifying target intent"
// — the launcher dispatches the trampoline activity with empty extras, so the
// wrapped target Intent is missing. Constructing the Intent ourselves with
// ACTION_MAIN + a unique data URI gives the framework a fully-specified
// component / action / data tuple to key the PendingIntent on, which makes
// the trampoline more resilient to launcher-side state stripping.
internal fun launchAppIntent(context: Context): Intent =
    Intent(Intent.ACTION_MAIN)
        .setClass(context, MainActivity::class.java)
        .addCategory(Intent.CATEGORY_LAUNCHER)
        .setData("clothescast://widget/open".toUri())
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

@Composable
private fun OutfitWidgetContent(
    insight: Insight?,
    topColors: Map<OutfitSuggestion.Top, Long>,
    bottomColors: Map<OutfitSuggestion.Bottom, Long>,
    handsColors: Map<OutfitSuggestion.Hands, Long>,
    carriedColors: Map<OutfitSuggestion.Carried, Long>,
    outerColors: Map<OutfitSuggestion.Outer, Long>,
    headColors: Map<OutfitSuggestion.Head, Long>,
) {
    val size = LocalSize.current
    val context = LocalContext.current
    val outfit = insight?.outfit
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(GlanceTheme.colors.widgetBackground)
            .cornerRadius(16.dp)
            .clickable(actionStartActivity(launchAppIntent(context)))
            .padding(2.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (insight == null || outfit == null) {
            EmptyContent(size)
        } else if (
            size.width >= SIDE_BY_SIDE_MIN_WIDTH &&
            size.width >= size.height &&
            insight.nextOutfit != null
        ) {
            SideBySideContent(insight, size, topColors, bottomColors, handsColors, carriedColors, outerColors, headColors)
        } else {
            SingleColumnContent(
                label = context.getString(periodLabelRes(insight)),
                outfit = outfit,
                size = size,
                topColors = topColors,
                bottomColors = bottomColors,
                handsColors = handsColors,
                carriedColors = carriedColors,
                outerColors = outerColors,
                headColors = headColors,
            )
        }
    }
}

@Composable
private fun SingleColumnContent(
    label: String,
    outfit: OutfitSuggestion,
    size: DpSize,
    topColors: Map<OutfitSuggestion.Top, Long>,
    bottomColors: Map<OutfitSuggestion.Bottom, Long>,
    handsColors: Map<OutfitSuggestion.Hands, Long>,
    carriedColors: Map<OutfitSuggestion.Carried, Long>,
    outerColors: Map<OutfitSuggestion.Outer, Long>,
    headColors: Map<OutfitSuggestion.Head, Long>,
) {
    val context = LocalContext.current
    // Name every piece the icon shows — the rain-jacket shell and the gloves /
    // umbrella accessories included — so the caption matches the figure. One
    // flowing "· "-joined run (identical to the Today card's caption) that
    // soft-wraps within the cell, rather than a forced worn/accessory break.
    val caption = outfitGarmentCaption(
        context = context,
        outfit = outfit,
        topLabel = context.getString(topLabelRes(outfit.top)),
        bottomLabel = context.getString(bottomLabelRes(outfit.bottom)),
    )
    // Reserve (and cap at) however many lines the run actually wraps to in this
    // column — 2 in a single-column cell, 3 once a side-by-side column halves
    // the width — so the final accessory is never clipped. More lines mean
    // smaller icons to make room; a one-line caption keeps full-size icons.
    val captionLines = outfitGarmentCaptionLineCount(
        caption = caption,
        availableWidthDp = size.width.value,
        fontSizeSp = scaledSubtitleSp(size).value,
    )
    val iconSize = scaledIconSize(size, subtitleLines = captionLines)
    // Layout size is unbounded (the Image's Glance modifier holds whatever
    // iconSize the launcher's cell justifies) but the rasterized bitmap is
    // capped at MAX_ICON_BITMAP_PX so two ARGB icons can't blow the
    // AppWidget/RemoteViews bitmap budget on high-density tablets/foldables
    // — past the cap, Image upscales the bounded bitmap to fill the box,
    // which is fine for the vector-derived outfit glyphs.
    val iconPx = with(Density(context)) { iconSize.toPx() }
        .toInt()
        .coerceIn(1, MAX_ICON_BITMAP_PX)
    Column(
        modifier = GlanceModifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text = label, style = scaledLabelStyle(size))
        // Label pinned to the top, caption pinned to the bottom, and the figure
        // centred in the weighted space between them. Centring the whole
        // label+figure+caption group instead (the old layout) split any leftover
        // height into equal bands above the label *and below the caption* — and
        // because the figure reserves caption room at a looser line height than
        // the text actually paints, the multi-line (umbrella) column always had
        // a little slack to spare, which showed as a dead band under its wrapped
        // second line. Pinning the caption keeps that slack as symmetric padding
        // around the figure, so the text sits snug at the bottom regardless of
        // how many lines it wraps to.
        Box(
            modifier = GlanceModifier.defaultWeight().fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            // Top-over-bottom vertical stack matches the Today screen's
            // OutfitPreviewCard so the home-screen glance reads the same way as
            // the in-app card the user already knows. The optional umbrella is a
            // full-figure overlay (held at the hip, hanging past the legs), so it's
            // laid over the whole top+bottom stack in a Box rather than on one icon.
            Box {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(
                        provider = ImageProvider(
                            // The top bitmap carries the optional gloves overlay; the
                            // gloves vector sits at the body's sides at matching scale.
                            renderTopWithHandsBitmap(
                                context = context,
                                top = outfit.top,
                                hands = outfit.hands,
                                sizePx = iconPx,
                                topFillArgb = topColors[outfit.top],
                                handsFillArgb = outfit.hands?.let { handsColors[it] },
                                outer = outfit.outer,
                                outerFillArgb = outfit.outer?.let { outerColors[it] },
                            ),
                        ),
                        contentDescription = outfitContentDescription(context, outfit),
                        modifier = GlanceModifier.size(iconSize),
                    )
                    Image(
                        provider = ImageProvider(
                            renderOutfitBitmap(
                                context = context,
                                drawableRes = bottomDrawable(outfit.bottom),
                                defaults = outfitBottomDefaults.getValue(outfit.bottom),
                                customFillArgb = bottomColors[outfit.bottom],
                                sizePx = iconPx,
                            ),
                        ),
                        contentDescription = context.getString(bottomLabelRes(outfit.bottom)),
                        modifier = GlanceModifier.size(iconSize),
                    )
                }
                outfit.carried?.let { carried ->
                    Image(
                        provider = ImageProvider(
                            renderCarriedFigureBitmap(
                                context = context,
                                carried = carried,
                                widthPx = iconPx,
                                heightPx = iconPx * 2,
                                customFillArgb = carriedColors[carried],
                            ),
                        ),
                        contentDescription = context.getString(R.string.garment_umbrella),
                        modifier = GlanceModifier.width(iconSize).height(iconSize * 2),
                    )
                }
                // The beanie hangs from the free left hand: the same full-figure
                // overlay shape as the umbrella, on the other side of the body.
                outfit.head?.let { head ->
                    Image(
                        provider = ImageProvider(
                            renderHeadFigureBitmap(
                                context = context,
                                head = head,
                                widthPx = iconPx,
                                heightPx = iconPx * 2,
                                customFillArgb = headColors[head],
                            ),
                        ),
                        contentDescription = context.getString(R.string.garment_beanie),
                        modifier = GlanceModifier.width(iconSize).height(iconSize * 2),
                    )
                }
            }
        }
        Text(
            text = caption,
            style = scaledSubtitleStyle(size),
            maxLines = captionLines,
            // Bound the width so each line centres within the cell.
            modifier = GlanceModifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun SideBySideContent(
    insight: Insight,
    size: DpSize,
    topColors: Map<OutfitSuggestion.Top, Long>,
    bottomColors: Map<OutfitSuggestion.Bottom, Long>,
    handsColors: Map<OutfitSuggestion.Hands, Long>,
    carriedColors: Map<OutfitSuggestion.Carried, Long>,
    outerColors: Map<OutfitSuggestion.Outer, Long>,
    headColors: Map<OutfitSuggestion.Head, Long>,
) {
    val context = LocalContext.current
    val primaryOutfit = insight.outfit ?: return
    val nextOutfit = insight.nextOutfit ?: return
    val (primaryLabelRes, nextLabelRes) = sideBySideLabelRes(insight)
    // Each column gets roughly half the available width; drive the per-column
    // scale off that half-width so icons / text don't try to grow into space
    // they don't actually have.
    val columnSize = DpSize(size.width / 2, size.height)
    Row(
        modifier = GlanceModifier.fillMaxSize(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = GlanceModifier.defaultWeight().fillMaxHeight(),
            contentAlignment = Alignment.Center,
        ) {
            SingleColumnContent(
                label = context.getString(primaryLabelRes),
                outfit = primaryOutfit,
                size = columnSize,
                topColors = topColors,
                bottomColors = bottomColors,
                handsColors = handsColors,
                carriedColors = carriedColors,
                outerColors = outerColors,
                headColors = headColors,
            )
        }
        Box(
            modifier = GlanceModifier.defaultWeight().fillMaxHeight(),
            contentAlignment = Alignment.Center,
        ) {
            SingleColumnContent(
                label = context.getString(nextLabelRes),
                outfit = nextOutfit,
                size = columnSize,
                topColors = topColors,
                bottomColors = bottomColors,
                handsColors = handsColors,
                carriedColors = carriedColors,
                outerColors = outerColors,
                headColors = headColors,
            )
        }
    }
}

@Composable
private fun EmptyContent(size: DpSize) {
    val context = LocalContext.current
    Column(
        modifier = GlanceModifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = context.getString(R.string.widget_empty_title),
            style = scaledLabelStyle(size),
        )
        Spacer(modifier = GlanceModifier.height(2.dp))
        Text(
            text = context.getString(R.string.widget_empty_subtitle),
            style = scaledSubtitleStyle(size),
        )
    }
}

// Icons are square and stacked in pairs inside the column, so the natural
// upper bounds are (column width) on the horizontal axis and (column height
// minus label + subtitle + spacers, divided in two) on the vertical. Side-
// by-side mode hands each column width/2 × full height, which is roughly
// 1:2 tall+narrow even when the widget as a whole is square — so a single
// shortest-dimension factor would lock the icons to the narrow side and
// leave the vertical room as visual padding. The two-budget min keeps the
// horizontal cap honest at modest cell sizes and lets icons grow into the
// column when the launcher stretches the cell.
//
// Text scaling stays anchored to the shortest dimension because labels want
// to remain proportionate to the smaller of the two axes — readable in a
// compact cell, not stadium-sized in a tall-and-narrow column.
private fun scaledIconSize(size: DpSize, subtitleLines: Int = 1): Dp {
    val short = minOf(size.width.value, size.height.value)
    val labelSp = (short * 0.0875f).coerceAtLeast(13f)
    val subtitleSp = (short * 0.0688f).coerceAtLeast(10f)
    // We reserve room for exactly the lines the caption renders ([subtitleLines]
    // from outfitGarmentCaptionLineCount, now tuned to track real wrapping) plus
    // the label, and hand the rest to the figure. The 1.45× multiplier covers a
    // Glance TextView's rendered line height (the legacy includeFontPadding adds
    // ~0.16× on top of the ~1.2× font metric, ~1.36× — 1.45× keeps a margin),
    // and the +8 constant covers the outer Box padding (2dp × 2) plus a few dp.
    //
    // The figure sits in a weighted Box between a top-pinned label and a
    // bottom-pinned caption (see SingleColumnContent), so this reservation just
    // needs to stay *at or above* the label + caption's real painted height: the
    // figure fills the weighted middle and any over-reservation lands as
    // symmetric padding around it, never as a gap below the caption. Keeping the
    // 1.45× margin over the ~1.36× real line height also means the last caption
    // line never clips. The label is always one line.
    val reservedVertical = (labelSp + subtitleSp * subtitleLines) * 1.45f + 8f
    val verticalBudget = (size.height.value - reservedVertical).coerceAtLeast(0f) / 2f
    // Near-edge-to-edge horizontal cap: the figure (a top stacked over a
    // narrower bottom) never visually fills its square footprint, so leaving
    // only a 2.5% margin each side lets the column-bound case grow without the
    // art actually touching the cell edge.
    val horizontalBudget = size.width.value * 0.95f
    return minOf(verticalBudget, horizontalBudget).coerceAtLeast(36f).dp
}

@Composable
private fun scaledLabelStyle(size: DpSize): TextStyle = TextStyle(
    // Match the Today card's period label (titleSmall, onSurfaceVariant) — a
    // muted grey rather than full-strength onSurface.
    color = GlanceTheme.colors.onSurfaceVariant,
    fontWeight = FontWeight.Medium,
    fontSize = scaledLabelSp(size),
)

@Composable
private fun scaledSubtitleStyle(size: DpSize): TextStyle = TextStyle(
    color = GlanceTheme.colors.onSurfaceVariant,
    fontSize = scaledSubtitleSp(size),
    // Centre each line so a wrapped two-line garment caption stays balanced
    // under the figure.
    textAlign = TextAlign.Center,
)

private fun scaledLabelSp(size: DpSize): TextUnit {
    val short = minOf(size.width.value, size.height.value)
    return (short * 0.0875f).coerceAtLeast(13f).sp
}

private fun scaledSubtitleSp(size: DpSize): TextUnit {
    val short = minOf(size.width.value, size.height.value)
    return (short * 0.0688f).coerceAtLeast(10f).sp
}

private fun periodLabelRes(insight: Insight): Int =
    when (insight.period) {
        ForecastPeriod.TODAY -> R.string.today_outfit_label_today
        ForecastPeriod.TONIGHT ->
            if (insight.summary.overnight) R.string.today_outfit_label_overnight
            else R.string.today_outfit_label_tonight
    }

// Mirrors `outfitLabels` in TodayScreen.OutfitPreviewRow: the "next" period
// after TODAY is TONIGHT, after TONIGHT it's TOMORROW — except the ongoing
// overnight, which leads into TODAY.
private fun sideBySideLabelRes(insight: Insight): Pair<Int, Int> =
    when (insight.period) {
        ForecastPeriod.TODAY ->
            R.string.today_outfit_label_today to R.string.today_outfit_label_tonight
        ForecastPeriod.TONIGHT ->
            if (insight.summary.overnight) {
                R.string.today_outfit_label_overnight to R.string.today_outfit_label_today
            } else {
                R.string.today_outfit_label_tonight to R.string.today_outfit_label_tomorrow
            }
    }

// Top-icon accessible label, appending the carried / extremity gear the
// composited overlay shows so a screen reader names the whole glance ("Coat,
// umbrella, gloves") rather than just the top.
private fun outfitContentDescription(context: Context, outfit: OutfitSuggestion): String =
    buildList {
        add(context.getString(topLabelRes(outfit.top)))
        if (outfit.outer != null) add(context.getString(R.string.garment_rain_jacket))
        if (outfit.carried != null) add(context.getString(R.string.garment_umbrella))
        if (outfit.hands != null) add(context.getString(R.string.garment_gloves))
        if (outfit.head != null) add(context.getString(R.string.garment_beanie))
    }.joinToString(", ")

private fun topLabelRes(top: OutfitSuggestion.Top): Int = when (top) {
    OutfitSuggestion.Top.TSHIRT -> R.string.today_outfit_top_tshirt
    OutfitSuggestion.Top.POLO -> R.string.today_outfit_top_polo
    OutfitSuggestion.Top.SWEATER -> R.string.today_outfit_top_sweater
    OutfitSuggestion.Top.THIN_JACKET -> R.string.today_outfit_top_thin_jacket
    OutfitSuggestion.Top.THICK_JACKET -> R.string.today_outfit_top_thick_jacket
    OutfitSuggestion.Top.THICK_COAT -> R.string.today_outfit_top_thick_coat
    OutfitSuggestion.Top.PUFFER_JACKET -> R.string.today_outfit_top_puffer_jacket
}

private fun bottomLabelRes(bottom: OutfitSuggestion.Bottom): Int = when (bottom) {
    OutfitSuggestion.Bottom.SHORTS -> R.string.today_outfit_bottom_shorts
    OutfitSuggestion.Bottom.SHORT_SKIRT -> R.string.today_outfit_bottom_short_skirt
    OutfitSuggestion.Bottom.LONG_SKIRT -> R.string.today_outfit_bottom_long_skirt
    OutfitSuggestion.Bottom.JEANS -> R.string.today_outfit_bottom_jeans
    OutfitSuggestion.Bottom.LONG_PANTS -> R.string.today_outfit_bottom_long_pants
}
