package app.clothescast.insight

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import app.clothescast.R
import app.clothescast.alerts.alertTitle
import app.clothescast.core.domain.model.BandClause
import app.clothescast.core.domain.model.AccessoriesFormat
import app.clothescast.core.domain.model.PrecipTimeFormat
import app.clothescast.core.domain.model.BottomsFormat
import app.clothescast.core.domain.model.ClothesClause
import app.clothescast.core.domain.model.ClothesFormat
import app.clothescast.core.domain.model.DeltaClause
import app.clothescast.core.domain.model.EveningEventExtrasClause
import app.clothescast.core.domain.model.ForecastPeriod
import app.clothescast.core.domain.model.Garment
import app.clothescast.core.domain.model.InsightSummary
import app.clothescast.core.domain.model.PreambleVisibility
import app.clothescast.core.domain.model.PrecipClause
import app.clothescast.core.domain.model.PrecipLikelihood
import app.clothescast.core.domain.model.PrecipSpell
import app.clothescast.core.domain.model.RangeFormat
import app.clothescast.core.domain.model.Region
import app.clothescast.core.domain.model.TemperatureBand
import app.clothescast.core.domain.model.TemperatureUnit
import app.clothescast.core.domain.model.WeatherCondition
import app.clothescast.core.domain.model.WeekAheadClause
import app.clothescast.core.domain.model.WeekAheadInsight
import app.clothescast.core.domain.model.toUnit
import app.clothescast.core.domain.model.warrantsRainAccessory
import app.clothescast.core.domain.usecase.RelevantAlert
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The surface a rendered insight is bound for. Drives how the period / wear
 * preambles are treated under [PreambleVisibility.SPEECH_ONLY]:
 *  - [SPEECH] — the spoken (TTS) briefing; keeps the preambles.
 *  - [VISUAL] — every visual/text surface (Today card, notification, cast card,
 *    MQTT, bug report); drops the preambles.
 *  - [SETTINGS_PREVIEW] — the Format-settings preview; shows the dropped
 *    preambles in parentheses ("(Today, it will be) 14° to 20°.") so the user
 *    sees they're spoken but hidden on screen.
 *
 * [ALWAYS] and [NEVER] ignore the surface (present everywhere / nowhere).
 */
enum class InsightSurface { SPEECH, VISUAL, SETTINGS_PREVIEW }

/**
 * Renders a structured [InsightSummary] into the spoken / displayed prose.
 *
 * Strings live in `values[-xx]/strings.xml`; the formatter only composes them.
 * The injected [resources] is expected to have a Configuration whose locale
 * matches [locale] — call sites use [forRegion] (or [forContext]) to obtain a
 * properly localized Resources for the user's [Region] choice.
 *
 * Article picking (English "a sweater" / "an umbrella" / bare "shorts") is
 * locale-specific and dispatched via [ClothesPhraser.forLocale]. Languages
 * without an explicit phraser fall back to a no-article join.
 *
 * Times are rendered as natural language: English uses 12h named forms
 * ("midnight", "2am", "noon", "3pm"); all other locales use 24h templates
 * from `insight_time_hour` / `insight_time_hour_minutes` resources (e.g.
 * "15 Uhr", "15時") so TTS reads them as words rather than digit-colon-digit.
 * Early-morning precip peaks (00:00–04:59) always collapse to "overnight" —
 * the previous "only when no extras pins this hour" carve-out is gone now
 * that extras clauses no longer name a specific time.
 */
class InsightFormatter(
    private val resources: Resources,
    /** The language and regional conventions this formatter renders in. */
    val locale: Locale = Locale.getDefault(),
    private val temperatureUnit: TemperatureUnit = TemperatureUnit.CELSIUS,
    /**
     * How the temperature-range sentence is rendered:
     *  - [RangeFormat.NONE] drops it and folds the "Today" / "Tonight" lead into
     *    the next clause ("Today, wear a sweater.") — the user keeps the prose
     *    free of numbers they can already read off the smart-display thermometer.
     *  - [RangeFormat.DEGREES] (default) renders the numeric range
     *    ("Today, it will be 14° to 20°.").
     *  - [RangeFormat.BANDS] renders band words ("Today, it will be cool to mild.").
     * The [BandClause] always rides along in the summary for the smart-display card.
     */
    private val rangeFormat: RangeFormat = RangeFormat.DEGREES,
    /**
     * How the clothes clause is rendered. [ClothesFormat.ITEMS] (default) names
     * each triggered garment as before; [ClothesFormat.LAYER_COUNT] collapses
     * the firing tops to a perceived-warmth count via [Garment.layerCount] and
     * drops bottoms from the wear clause entirely — "Wear 2 layers." — so the
     * mode reads as a single warmth signal. The bottom suppression happens
     * in [format] by reading only [ClothesClause.tops] in this mode; the
     * domain exposes pre-classified tops / bottoms / accessories views so
     * the formatter doesn't have to re-run [Garment.fromKey] on every item.
     */
    private val clothesFormat: ClothesFormat = ClothesFormat.ITEMS,
    /**
     * Whether bottoms (shorts / pants / skirts / jeans) appear in the wear
     * clause. See [BottomsFormat]. Default [BottomsFormat.IF_GARMENTS]
     * preserves the historical behaviour — bottoms surface in items mode and
     * are suppressed in layer-count mode. [BottomsFormat.ALWAYS] extends the
     * layer-count clause to append bottoms ("Wear 2 layers and shorts.");
     * [BottomsFormat.NEVER] drops them from items mode too.
     */
    private val bottomsFormat: BottomsFormat = BottomsFormat.IF_GARMENTS,
    /**
     * Whether the carried umbrella is spoken in the prose. See
     * [AccessoriesFormat]. Default [AccessoriesFormat.ALWAYS] folds the
     * umbrella into the precip clause and evening extras as before;
     * [AccessoriesFormat.NEVER] drops every spoken mention — rain still
     * surfaces and the outfit-card icon is untouched, so the user sees the
     * umbrella without hearing it. Gates [formatPrecip] and
     * [formatEveningEventExtras] alike so the two clauses can't drift.
     */
    private val accessoriesFormat: AccessoriesFormat = AccessoriesFormat.ALWAYS,
    /**
     * Whether the prose says when precipitation is most likely. See
     * [PrecipTimeFormat]. [PrecipTimeFormat.WINDOW] adds when to the precip
     * clause ("Rain from 2 to 6pm.") and the evening heads-up ("Tonight, rain
     * at 9pm, …"); the default names the condition only.
     */
    private val precipTimeFormat: PrecipTimeFormat = PrecipTimeFormat.NONE,
    /**
     * Where the period preamble ("Today, it will be …") is allowed to survive.
     * See [PreambleVisibility]. Combined with the per-call [InsightSurface] to
     * decide whether the lead is included, omitted, or shown parenthesised.
     * Applies in every locale — all ship `insight_*_no_lead` templates.
     *
     * Defaults to [PreambleVisibility.ALWAYS] — the *renderer's* default is to
     * show the full prose. The app's product default (drop the lead on visual
     * surfaces) lives on `UserPreferences.periodPreamble` and is threaded in
     * explicitly by every production call site; the constructor default only
     * governs previews / tests that construct a formatter directly.
     */
    private val periodPreamble: PreambleVisibility = PreambleVisibility.ALWAYS,
    /**
     * Where the wear preamble ("Wear " + leading article) is allowed to
     * survive. See [PreambleVisibility]. Dropping it turns "Wear a sweater."
     * into "Sweater."; the preview shows "(Wear a) sweater.". Applies in
     * every locale.
     * Defaults to [PreambleVisibility.ALWAYS] (full prose), as above.
     */
    private val wearPreamble: PreambleVisibility = PreambleVisibility.ALWAYS,
) {
    private val phraser: ClothesPhraser = ClothesPhraser.forLocale(resources, locale)

    /**
     * Render [summary] as prose. When [isFutureDay] is true the lead-in names
     * tomorrow — "Tomorrow" for a [ForecastPeriod.TODAY] summary (the evening's
     * next page, or the morning's third), "Tomorrow night" for a TONIGHT one
     * (the evening's third page) — since "Today, …" / "Tonight, …" would be
     * wrong for the next calendar date.
     *
     * When no clause produces any prose (only reachable with [RangeFormat.NONE],
     * where the temperature range is dropped and nothing else fired),
     * [placeholderWhenEmpty] decides what comes back. Display surfaces (Today
     * screen, smart-display / cast card, notification) want a visible
     * "Today, it will be the same as yesterday." line so the card never renders
     * blank; the spoken TTS path passes `false` to stay silent rather than read
     * out a content-free filler line.
     *
     * The period preamble ("Today, it will be …" / "Tonight, it will be …") that
     * fronts the temperature sentence, and the wear preamble ("Wear " + leading
     * article) that fronts the clothes clause, are each gated by the user's
     * [periodPreamble] / [wearPreamble] choice combined with the bound
     * [surface]. Under [PreambleVisibility.SPEECH_ONLY] the spoken ([
     * InsightSurface.SPEECH]) path keeps a preamble, every visual surface drops
     * it, and the Format-settings preview shows it parenthesised ("(Today, it
     * will be) 14° to 20°."). Dropping / parenthesising applies in every locale
     * — each ships its own `insight_*_no_lead` templates.
     *
     * Each of [alerts] (the warnings in force over this insight's window,
     * [app.clothescast.alerts.insightAlerts]) closes the prose with its title
     * as a sentence of its own ("… Amber wind warning."), in this formatter's
     * language; a title two alerts share is said once.
     */
    fun format(
        summary: InsightSummary,
        isFutureDay: Boolean = false,
        placeholderWhenEmpty: Boolean = true,
        surface: InsightSurface = InsightSurface.VISUAL,
        alerts: List<RelevantAlert> = emptyList(),
    ): String {
        val body = formatBody(summary, isFutureDay, placeholderWhenEmpty, surface)
        val warnings = alerts.map { alertTitle(resources, it.alert) }.distinct()
            .map { resources.getString(R.string.insight_alert_sentence, it) }
        return (listOf(body) + warnings).filter { it.isNotBlank() }.joinToString(" ")
    }

    private fun formatBody(
        summary: InsightSummary,
        isFutureDay: Boolean,
        placeholderWhenEmpty: Boolean,
        surface: InsightSurface,
    ): String {
        val wearMode = wearMode(surface)
        return when (leadMode(surface)) {
            LeadMode.INCLUDE ->
                renderInsight(summary, isFutureDay, placeholderWhenEmpty, omitLead = false, wearMode)
            LeadMode.OMIT ->
                renderInsight(summary, isFutureDay, placeholderWhenEmpty, omitLead = true, wearMode)
            // Preview hint: render the body with and without the period lead and
            // wrap the recovered difference in parens — "(Today, it will be) …".
            LeadMode.PAREN -> parenthesizeLead(
                renderInsight(summary, isFutureDay, placeholderWhenEmpty, omitLead = false, wearMode),
                renderInsight(summary, isFutureDay, placeholderWhenEmpty, omitLead = true, wearMode),
            )
        }
    }

    /**
     * Render the insight body for a single lead treatment ([omitLead]) and wear
     * treatment ([wearMode]). [format] calls this once for [LeadMode.INCLUDE] /
     * [LeadMode.OMIT] and twice for [LeadMode.PAREN] (the with- and without-lead
     * forms it then splices). Dropping the lead swaps in each locale's
     * `insight_*_no_lead` templates and re-capitalises the first clause.
     */
    private fun renderInsight(
        summary: InsightSummary,
        isFutureDay: Boolean,
        placeholderWhenEmpty: Boolean,
        omitLead: Boolean,
        wearMode: WearMode,
    ): String {
        // Carried accessories (umbrella) are filtered out of the *wear* clause
        // — "Wear an umbrella" reads wrong — but they're not dropped: the
        // precip clause and the evening extras fold them in from the fired rule
        // ("Rain at 3pm, bring an umbrella."), so rain and the umbrella travel
        // together. See formatPrecip / formatEveningEventExtras.
        //
        // Layer-count mode is a single warmth signal — under
        // [BottomsFormat.IF_GARMENTS] (default) and [BottomsFormat.NEVER] we
        // read [ClothesClause.tops] so bottoms never enter the wear list, and
        // an only-bottom firing emits no wear clause. Under
        // [BottomsFormat.ALWAYS] bottoms ride along — [layerCountPhrase]
        // appends them after the count ("Wear 2 layers and shorts.").
        //
        // In items mode we render all non-accessory items in their original
        // input order so the article-picker ([ClothesPhraser]) sees the same
        // plural-first / singular-first sequence it would have if it filtered
        // the raw [items] itself. [BottomsFormat.NEVER] strips bottoms before
        // the join; [BottomsFormat.ALWAYS] and [BottomsFormat.IF_GARMENTS]
        // both keep them (items mode IS the garments mode).
        val wearItems = when (clothesFormat) {
            ClothesFormat.LAYER_COUNT -> when (bottomsFormat) {
                BottomsFormat.ALWAYS -> summary.clothes?.items.orEmpty().filterNot(::isAccessory)
                BottomsFormat.IF_GARMENTS, BottomsFormat.NEVER -> summary.clothes?.tops.orEmpty()
            }
            ClothesFormat.ITEMS -> {
                val all = summary.clothes?.items.orEmpty().filterNot(::isAccessory)
                when (bottomsFormat) {
                    BottomsFormat.ALWAYS, BottomsFormat.IF_GARMENTS -> all
                    BottomsFormat.NEVER -> all.filter { Garment.fromKey(it)?.slot != Garment.Slot.BOTTOM }
                }
            }
        }
        // Items already in the wear sentence shouldn't be repeated by a
        // extras — a calendar extras that picks "sweater" when the wear
        // sentence already said "Wear a sweater" adds nothing. Dedup on the
        // post-filter list (umbrella isn't surfaced anywhere, so it can't
        // dedup against anything either).
        val mentionedKeys = wearItems.map(::normalizeItemKey).toSet()
        // The content splits into daytime content (band / delta / clothes /
        // precip) and extras clauses. Extras carry their own temporal lead
        // ("Tonight, bring …"), so when we omit the range the day lead is folded
        // only into the first daytime clause — never an extras, which would
        // double the lead ("Today, tonight, …"). See [renderLeadOnly].
        // A BANDS-style delta is the user's Band change-format: today's high band
        // changed vs yesterday. It *replaces* the temperature sentence with an
        // absolute band callout ("Today, it will be hot.") in place of the
        // degree / range sentence — it doesn't trail as its own clause and adds
        // no second "it will be". When today's band is unchanged the renderer
        // emits no delta, so the configured RangeFormat sentence stands instead.
        // A DEGREES-style delta keeps its historical trailing-fragment wording.
        val bandCallout = summary.delta?.takeIf { it.style == DeltaClause.Style.BANDS }?.band
        val numericDelta = summary.delta?.takeIf { it.style == DeltaClause.Style.DEGREES }
        val primaryClauses = buildList {
            when {
                bandCallout != null ->
                    add(formatBandAbsolute(summary.period, bandCallout, isFutureDay, omitLead, summary.overnight))
                else -> when (rangeFormat) {
                    RangeFormat.NONE -> Unit
                    RangeFormat.DEGREES -> add(formatBand(summary.period, summary.band, isFutureDay, omitLead, summary.overnight))
                    RangeFormat.BANDS -> add(formatBandWords(summary.period, summary.band, isFutureDay, omitLead, summary.overnight))
                }
            }
            // When the range is omitted there's no band sentence ahead of the
            // delta, so it leads the temperature content and introduces itself
            // ("Today, it will be 5° warmer than yesterday.") rather than riding
            // as a subject-less fragment ("Today, 5° warmer than yesterday.").
            // [formatDelta] handles the lead-dropped case (where "it will be"
            // collapses into the dropped preamble) per locale.
            numericDelta?.let {
                add(formatDelta(it, leadsTemperature = rangeFormat == RangeFormat.NONE, omitLead = omitLead))
            }
            if (wearItems.isNotEmpty()) formatClothesWear(wearItems, wearMode)?.let(::add)
            // The carried accessory (umbrella) now comes from the user's fired
            // rule — it lands in the recommended items as a Slot.CARRIED garment
            // — via the opt-in umbrella clothes rule. It's folded into
            // the precip clause (not the wear clause) so rain and the umbrella
            // still travel together.
            summary.precip?.let {
                // Sourced from [carriedAccessories], not the (clothes-mention-
                // gated) wear clause, so an opted-in umbrella still surfaces
                // when the wear clause is suppressed (Clothes = Never / unchanged).
                add(formatPrecip(it, summary.carriedAccessories.firstOrNull(), summary.period))
            }
        }
        // The carried accessory the main precip clause already named ("Drizzle,
        // bring an umbrella.") — gated exactly as formatPrecip gates it, so we
        // only treat it as "mentioned" when it actually rendered. The evening
        // extras re-injects the umbrella from its own fired rule; without this
        // it double-names it ("…, bring an umbrella. Tonight, drizzle, bring an
        // umbrella."). Suppressing the second mention drops the extras back to
        // the bare-rain wording so the evening rain still surfaces.
        val precipAccessoryKeys = buildSet {
            summary.precip
                ?.takeIf { accessoriesFormat == AccessoriesFormat.ALWAYS }
                ?.takeIf { it.warrantsRainAccessory() }
                ?.let { summary.carriedAccessories.firstOrNull() }
                ?.let { add(normalizeItemKey(it)) }
        }
        val extrasClauses = buildList {
            summary.calendarExtras?.let { extras ->
                if (isAccessory(extras.item)) return@let
                if (normalizeItemKey(extras.item) in mentionedKeys) return@let
                formatExtras(summary.period, extras.item)?.let(::add)
            }
            summary.eveningEventExtras
                ?.let { formatEveningEventExtras(it, precipAccessoryKeys, summary.precip) }
                ?.let(::add)
        }
        // Whether a leading temperature sentence exists to carry the period
        // lead. The band callout is one (it renders "Today, it will be hot."),
        // so a NONE range with a band callout still uses the normal join — only
        // a NONE range with no band callout falls back to renderLeadOnly, which
        // folds the period lead into whatever clause comes first.
        val hasTemperatureSentence = bandCallout != null || rangeFormat != RangeFormat.NONE
        val body = if (!hasTemperatureSentence) {
            // In NONE mode the band is dropped, so when a numeric delta is
            // present it's the first primary clause. It renders as the
            // self-introducing "it will be …" fragment (insight_delta_*_lead)
            // that the period lead folds into ("Today, it will be 5° warmer …").
            renderLeadOnly(summary.period, isFutureDay, primaryClauses, extrasClauses, omitLead, summary.overnight)
        } else {
            (primaryClauses + extrasClauses).joinToString(" ")
        }
        val rendered = body
        if (rendered.isNotBlank()) return rendered
        // Nothing fired. Display surfaces show a "Today, it will be the same as
        // yesterday." line so the card isn't blank; TTS opts out via
        // placeholderWhenEmpty=false to stay silent.
        if (!placeholderWhenEmpty) return ""
        return resources.getString(unchangedRes(summary.period, isFutureDay, omitLead))
    }

    private fun unchangedRes(period: ForecastPeriod, isFutureDay: Boolean, omitLead: Boolean): Int = when (period) {
        ForecastPeriod.TODAY -> when {
            isFutureDay && omitLead -> R.string.insight_unchanged_tomorrow_no_lead
            isFutureDay -> R.string.insight_unchanged_tomorrow
            omitLead -> R.string.insight_unchanged_today_no_lead
            else -> R.string.insight_unchanged_today
        }
        ForecastPeriod.TONIGHT -> when {
            isFutureDay && omitLead -> R.string.insight_unchanged_tomorrow_night_no_lead
            isFutureDay -> R.string.insight_unchanged_tomorrow_night
            omitLead -> R.string.insight_unchanged_tonight_no_lead
            else -> R.string.insight_unchanged_tonight
        }
    }

    /**
     * Build the body when the temperature range is omitted. The period lead
     * ("Today" / "Tonight" / "Tomorrow") is folded into the first daytime
     * clause, lowercasing its first letter so it reads as a continuation —
     * "Today, wear a sweater. Rain at 3pm." Extras clauses are appended as-is:
     * they already front their own "Tonight, …" lead, so prepending the day
     * lead would double it. When there's no daytime clause the extras stand
     * on their own ("Tonight, bring a jacket."); when nothing survives at all
     * the body is empty — [format] turns that into "Today, it will be the same
     * as yesterday." for display or an empty string for TTS, so we never emit a
     * bare "Today." that tells the user nothing.
     */
    private fun renderLeadOnly(
        period: ForecastPeriod,
        isFutureDay: Boolean,
        primaryClauses: List<String>,
        extrasClauses: List<String>,
        omitLead: Boolean,
        overnight: Boolean,
    ): String {
        if (primaryClauses.isEmpty()) {
            return extrasClauses.joinToString(" ")
        }
        // No lead-in wanted (Today card): drop the period word and just
        // capitalise the first clause so it opens like a sentence — the
        // self-leading delta fragment "it will be 5° warmer …" becomes "It will
        // be 5° warmer …", and an already-capital clause ("Wear a sweater.")
        // is unchanged. Extras keep their own "Tonight, …" lead untouched.
        if (omitLead) {
            val first = capitalize(primaryClauses.first())
            return (listOf(first) + primaryClauses.drop(1) + extrasClauses).joinToString(" ")
        }
        val lead = resources.getString(leadRes(period, isFutureDay, overnight))
        val first = resources.getString(
            R.string.insight_lead_continues,
            lead,
            decapitalize(primaryClauses.first()),
        )
        return (listOf(first) + primaryClauses.drop(1) + extrasClauses).joinToString(" ")
    }

    /** Lowercase only the first character (locale-aware), leaving the rest untouched. */
    private fun decapitalize(text: String): String {
        if (text.isEmpty()) return text
        return text.substring(0, 1).lowercase(locale) + text.substring(1)
    }

    /** Uppercase only the first character (locale-aware), leaving the rest untouched. */
    private fun capitalize(text: String): String {
        if (text.isEmpty()) return text
        return text.substring(0, 1).uppercase(locale) + text.substring(1)
    }

    /** How the period lead is rendered for a clause (see [leadMode]). */
    private enum class LeadMode { INCLUDE, OMIT, PAREN }

    /** How the wear preamble is rendered (see [wearMode]). */
    private enum class WearMode { FULL, BARE, PAREN }

    /**
     * Resolve the period-preamble treatment for [surface] under the user's
     * [periodPreamble]. Every locale ships no-lead templates (the
     * `insight_*_no_lead` strings), so dropping / parenthesising applies
     * across languages.
     */
    private fun leadMode(surface: InsightSurface): LeadMode {
        return when (periodPreamble) {
            PreambleVisibility.ALWAYS -> LeadMode.INCLUDE
            PreambleVisibility.NEVER -> LeadMode.OMIT
            PreambleVisibility.SPEECH_ONLY -> when (surface) {
                InsightSurface.SPEECH -> LeadMode.INCLUDE
                InsightSurface.VISUAL -> LeadMode.OMIT
                InsightSurface.SETTINGS_PREVIEW -> LeadMode.PAREN
            }
        }
    }

    /**
     * Resolve the wear-preamble treatment for [surface] under the user's
     * [wearPreamble]. Dropping "Wear" + the leading article reduces the clause
     * to the (capitalised) garment body via `insight_clothes_bare`, which every
     * locale now ships, so it applies across languages.
     */
    private fun wearMode(surface: InsightSurface): WearMode {
        return when (wearPreamble) {
            PreambleVisibility.ALWAYS -> WearMode.FULL
            PreambleVisibility.NEVER -> WearMode.BARE
            PreambleVisibility.SPEECH_ONLY -> when (surface) {
                InsightSurface.SPEECH -> WearMode.FULL
                InsightSurface.VISUAL -> WearMode.BARE
                InsightSurface.SETTINGS_PREVIEW -> WearMode.PAREN
            }
        }
    }

    /**
     * Wrap the period preamble in parentheses for the Format-settings preview.
     * Given the lead-included ([withLead]) and lead-omitted ([noLead]) renders,
     * the dropped preamble is the prefix [withLead] carries over [noLead]:
     * recover it and show it parenthesised — "(Today, it will be) 14° to 20°.".
     * The no-lead form is lowercased first so it reads as a continuation after
     * the closing paren ("…) cool to mild." not "…) Cool to mild."). Falls back
     * to [withLead] unchanged if the suffix doesn't line up (e.g. a leading
     * clause shifts the strings) — a harmless "lead shown without parens".
     */
    private fun parenthesizeLead(withLead: String, noLead: String): String {
        if (noLead.isBlank()) return withLead
        val tail = decapitalize(noLead)
        if (!withLead.endsWith(tail)) return withLead
        val preamble = withLead.removeSuffix(tail).trimEnd()
        if (preamble.isEmpty()) return withLead
        return "($preamble) $tail"
    }

    // TODO(accessories-catalog): accessories are silenced rather than
    //  rendered. To bring them back, build a domain-side ClothesRule
    //  item-kind classification (garment / accessory) so each item knows
    //  whether it's worn or carried, decide a per-item rule for whether a
    //  precip mention should suppress it (umbrella: yes; sunscreen: no),
    //  and pick a temporally-correct template ("Bring a hat today." vs
    //  "Tonight, bring a hat." vs no-prefix). Until then we ship
    //  temperature-driven clothing only and accept that user-typed
    //  umbrella rules are silent — the precip clause still warns about
    //  rain, which is the main thing.
    private fun isAccessory(item: String): Boolean = Garment.isAccessoryKey(item)

    private fun normalizeItemKey(item: String): String = item.trim().lowercase(Locale.ROOT)

    private fun formatBand(period: ForecastPeriod, band: BandClause, isFutureDay: Boolean, omitLead: Boolean, overnight: Boolean): String {
        val low = band.feelsLikeMinC.toUnit(temperatureUnit).roundToInt()
        val high = band.feelsLikeMaxC.toUnit(temperatureUnit).roundToInt()
        if (omitLead) {
            return if (low == high) {
                resources.getString(R.string.insight_band_single_no_lead, low)
            } else {
                resources.getString(R.string.insight_band_range_no_lead, low, high)
            }
        }
        val lead = resources.getString(leadRes(period, isFutureDay, overnight))
        return if (low == high) {
            resources.getString(R.string.insight_band_single, lead, low)
        } else {
            resources.getString(R.string.insight_band_range, lead, low, high)
        }
    }

    private fun formatBandWords(period: ForecastPeriod, band: BandClause, isFutureDay: Boolean, omitLead: Boolean, overnight: Boolean): String {
        val low = resources.getString(bandRes(band.low))
        val high = resources.getString(bandRes(band.high))
        if (omitLead) {
            // Band words are lowercase ("cool"); capitalise the leading word so
            // the no-lead sentence still opens like a sentence ("Cool to mild.").
            return if (band.low == band.high) {
                resources.getString(R.string.insight_band_words_single_no_lead, capitalize(low))
            } else {
                resources.getString(R.string.insight_band_words_range_no_lead, capitalize(low), high)
            }
        }
        val lead = resources.getString(leadRes(period, isFutureDay, overnight))
        return if (band.low == band.high) {
            resources.getString(R.string.insight_band_words_single, lead, low)
        } else {
            resources.getString(R.string.insight_band_words_range, lead, low, high)
        }
    }

    private fun bandRes(band: TemperatureBand): Int = when (band) {
        TemperatureBand.FREEZING -> R.string.insight_band_freezing
        TemperatureBand.COLD -> R.string.insight_band_cold
        TemperatureBand.COOL -> R.string.insight_band_cool
        TemperatureBand.MILD -> R.string.insight_band_mild
        TemperatureBand.WARM -> R.string.insight_band_warm
        TemperatureBand.HOT -> R.string.insight_band_hot
    }

    private fun formatDelta(delta: DeltaClause, leadsTemperature: Boolean = false, omitLead: Boolean = false): String {
        // DeltaClause.degrees is the absolute Celsius delta. Temperature
        // *differences* convert with the ratio only (no +32 offset), so
        // 5°C of warming surfaces as 9°F to a Fahrenheit user — without
        // this the band sentence would say "46° to 57°" while the delta
        // beside it still said "5° warmer", reading as mixed units.
        val degrees = when (temperatureUnit) {
            TemperatureUnit.CELSIUS -> delta.degrees
            TemperatureUnit.FAHRENHEIT -> (delta.degrees * 9.0 / 5.0).roundToInt()
        }
        val bareTemplate = when (delta.direction) {
            DeltaClause.Direction.WARMER -> R.string.insight_delta_warmer
            DeltaClause.Direction.COOLER -> R.string.insight_delta_cooler
        }
        val bare = resources.getString(bareTemplate, degrees)
        // Trailing a band sentence: a subject-less comparison fragment ("5°
        // warmer than yesterday.") — the preceding sentence already supplied the
        // subject. It opens a new sentence after the band sentence's full stop,
        // so capitalize its first letter. For locales whose fragment starts with
        // the degree number (English, German) this is a no-op; for those that
        // open with a word or particle (Polish "o 5°…" → "O 5°…", Russian "на
        // 5°…" → "На 5°…") it restores sentence case.
        if (!leadsTemperature) return capitalize(bare)
        // Range omitted: the delta leads the temperature content, so it needs a
        // self-introducing subject ("it will be …"), shipped per-locale as
        // insight_delta_*_lead.
        val leadTemplate = when (delta.direction) {
            DeltaClause.Direction.WARMER -> R.string.insight_delta_warmer_lead
            DeltaClause.Direction.COOLER -> R.string.insight_delta_cooler_lead
        }
        val withSubject = resources.getString(leadTemplate, degrees)
        // With the period lead present, [renderLeadOnly] folds it in front of
        // the self-introducing form ("Today, it will be 5° warmer than
        // yesterday."). With the lead dropped, that subject is part of the
        // dropped scaffold and should go too — *if* the locale's _lead form is
        // just the bare fragment with the subject prepended (English "it will
        // be " + "5° warmer than yesterday.", German "es wird " + "5° wärmer als
        // gestern.", and the other SVO locales whose _lead leads with a verb).
        // [renderLeadOnly] then capitalizes the bare fragment. Where the two
        // diverge — locales whose delta is verb-final or otherwise can't expose
        // a leading-subject prefix (the bare form doesn't tail the _lead form) —
        // keep the _lead form on the no-lead surface, since its bare form would
        // re-introduce the period word the no-lead surface exists to hide. This
        // also lets the Speech-only preview parenthesise the whole "(Today, it
        // will be) …" preamble.
        if (omitLead && withSubject.endsWith(bare)) return bare
        return withSubject
    }

    /**
     * Render the Band change-format callout as the temperature sentence: names
     * today's [band] absolutely ("Today, it will be hot.") in place of the
     * degree / range sentence. Reuses the single-band templates the band-words
     * range sentence uses, so the lead handling (the folded "Today, it will
     * be …" vs the no-lead "Hot.") matches the rest of the temperature prose
     * and is localized for free.
     *
     * Only reached when today's high band changed vs yesterday (the renderer
     * omits the [DeltaClause] otherwise); when unchanged the configured
     * RangeFormat sentence stands instead.
     */
    private fun formatBandAbsolute(
        period: ForecastPeriod,
        band: TemperatureBand,
        isFutureDay: Boolean,
        omitLead: Boolean,
        overnight: Boolean,
    ): String {
        val word = resources.getString(bandRes(band))
        if (omitLead) {
            // Band words are lowercase ("hot"); capitalise so the no-lead
            // sentence opens like a sentence ("Hot.").
            return resources.getString(R.string.insight_band_words_single_no_lead, capitalize(word))
        }
        val lead = resources.getString(leadRes(period, isFutureDay, overnight))
        return resources.getString(R.string.insight_band_words_single, lead, word)
    }

    private fun formatClothesWear(items: List<String>, wearMode: WearMode): String? {
        return when (wearMode) {
            WearMode.FULL -> {
                val phrase = wearPhrase(items, leadingArticle = true) ?: return null
                resources.getString(R.string.insight_clothes_wear, phrase)
            }
            // Drop "Wear" + the leading article: "Wear a sweater." → "Sweater."
            // The body opens the sentence, so capitalise its first letter.
            WearMode.BARE -> {
                val phrase = wearPhrase(items, leadingArticle = false) ?: return null
                resources.getString(R.string.insight_clothes_bare, capitalize(phrase))
            }
            // Preview hint: show what's dropped on screen in parens —
            // "(Wear a) sweater." / "(Wear) shorts.". The leading article is
            // exactly the prefix the article-on render adds over the article-off
            // one, recovered by splicing (same idea as [parenthesizeLead]).
            WearMode.PAREN -> {
                val withArticle = wearPhrase(items, leadingArticle = true) ?: return null
                val without = wearPhrase(items, leadingArticle = false) ?: return null
                val full = resources.getString(R.string.insight_clothes_wear, withArticle)
                val tail = resources.getString(R.string.insight_clothes_bare, without)
                if (!full.endsWith(tail)) return full
                "(${full.removeSuffix(tail).trimEnd()}) $tail"
            }
        }
    }

    /**
     * The body of the wear sentence (no "Wear " wrapper, no trailing period):
     * the joined garment list in items mode ("a sweater and jacket" /
     * "sweater and jacket" depending on [leadingArticle]) or the perceived-warmth
     * phrase in layer-count mode ("2 layers", which carries no article).
     * Returns null when nothing renders (e.g. a bottoms-only layer-count firing).
     */
    private fun wearPhrase(items: List<String>, leadingArticle: Boolean): String? {
        val phrase = when (clothesFormat) {
            ClothesFormat.ITEMS -> phraser.joinItems(items, leadingArticle)
            ClothesFormat.LAYER_COUNT -> layerCountPhrase(items) ?: phraser.joinItems(items, leadingArticle)
        }
        return phrase.ifBlank { null }
    }

    /**
     * Render the body of the wear sentence in layer-count mode. Tops collapse
     * to the max [Garment.layerCount] across firing rules (the heaviest tier
     * defines the warmth, layering a sweater under a jacket lands at 3 not 5).
     * Under [BottomsFormat.IF_GARMENTS] / [BottomsFormat.NEVER] bottoms can't
     * reach here ([format] drops them) so the phrase is purely about top
     * warmth ("Wear 2 layers."). Under [BottomsFormat.ALWAYS] bottoms ride
     * along in [items] and are appended after the count via the phraser
     * ("Wear 2 layers and shorts."). Returns `null` when no top is
     * classifiable, letting the caller fall back to the items rendering
     * (free-form user-typed garments don't map to a layer count).
     */
    private fun layerCountPhrase(items: List<String>): String? {
        var topCount = 0
        // Non-top garments (bottoms when they reach here, plus extremity gear
        // like gloves) are named after the count: "Wear 3 layers and gloves."
        // The OUTER rain shell (rain jacket) joins them: it's weather protection,
        // not warmth, so folding it into the count would silently drop it (its
        // layerCount can't raise a warmer top's), losing the instruction for the
        // very users who opted into the rule. Name it in the tail instead —
        // "Wear 2 layers and a rain jacket."
        val tail = mutableListOf<String>()
        for (item in items) {
            val garment = Garment.fromKey(item) ?: return null
            if (garment.slot == Garment.Slot.TOP && garment.layer != Garment.Layer.OUTER) {
                if (garment.layerCount > topCount) topCount = garment.layerCount
            } else {
                tail.add(item)
            }
        }
        if (topCount == 0) return null
        val countPhrase = resources.getQuantityString(R.plurals.insight_clothes_layer_count, topCount, topCount)
        if (tail.isEmpty()) return countPhrase
        // Route the tail through the phraser so it gets localized garment names
        // and the plural-vs-singular article rules, but join the count + tail
        // with the localized "and" template directly — passing "1 layer" into
        // joinItems as a list item makes the English phraser treat it as an
        // article-taking noun and emit "a 1 layer and gloves", the broken
        // output we're avoiding.
        val tailPhrase = phraser.joinItems(tail)
        if (tailPhrase.isBlank()) return countPhrase
        return resources.getString(R.string.insight_clothes_join_two, countPhrase, tailPhrase)
    }

    // The precip clause names the condition (and any carried umbrella) but no
    // longer pins a peak hour: "Rain at 3pm" / "Rain all day" claimed a
    // precision the hourly forecast can't really back, and a bare condition
    // reads cleaner. The peak time still lives on [PrecipClause] for callers
    // that want it (the chart, the Nest-Hub card) — we just don't speak it
    // in the prose.
    private fun formatPrecip(precip: PrecipClause, accessoryKey: String?, period: ForecastPeriod): String {
        val rawType = resources.getString(conditionRes(precip.condition))
        val secondaryLower = precip.secondaryCondition
            ?.let { resources.getString(conditionRes(it)).lowercase(locale) }
        val timePhrase = if (precipTimeFormat == PrecipTimeFormat.WINDOW) {
            precipWindowPhrase(precip.spells, precip.time, precip.hourKnown, precip.wholePeriod, period)
        } else {
            null
        }
        // The accessory is rain-keyed by name ("Rain accessory: Umbrella");
        // gate it on [PrecipClause.warrantsRainAccessory] — RAIN / DRIZZLE /
        // THUNDERSTORM on either the primary or secondary condition — so
        // "Snow, bring an umbrella." stays suppressed while "Snow and rain,
        // bring an umbrella." still carries it.
        val accessoryPhrase = accessoryKey
            ?.takeIf { accessoriesFormat == AccessoriesFormat.ALWAYS }
            ?.takeIf { precip.warrantsRainAccessory() }
            ?.let(phraser::withArticle)

        if (secondaryLower != null &&
            precip.likelihood == PrecipLikelihood.LIKELY &&
            precip.secondaryLikelihood == PrecipLikelihood.POSSIBLE
        ) {
            val lead = if (timePhrase != null) "$rawType $timePhrase" else rawType
            val combined = resources.getString(R.string.insight_precip_with_chance, lead, secondaryLower)
            return if (accessoryPhrase != null) {
                resources.getString(R.string.insight_precip_with_accessory, combined, accessoryPhrase)
            } else {
                resources.getString(R.string.insight_precip, combined)
            }
        }

        val effectiveRawType = if (secondaryLower != null && precip.likelihood == PrecipLikelihood.LIKELY) {
            resources.getString(R.string.insight_precip_and, rawType, secondaryLower)
        } else {
            rawType
        }
        val effectiveChanceType = if (secondaryLower != null && precip.likelihood == PrecipLikelihood.POSSIBLE) {
            resources.getString(R.string.insight_precip_or, rawType.lowercase(locale), secondaryLower)
        } else {
            rawType.lowercase(locale)
        }

        if (timePhrase != null && secondaryLower == null) {
            return formatTimedPrecip(precip.likelihood, effectiveRawType, effectiveChanceType, timePhrase, accessoryPhrase)
        }
        return when (precip.likelihood) {
            PrecipLikelihood.LIKELY -> if (accessoryPhrase != null) {
                resources.getString(R.string.insight_precip_with_accessory, effectiveRawType, accessoryPhrase)
            } else {
                resources.getString(R.string.insight_precip, effectiveRawType)
            }
            // "Chance of Rain" reads odd with the condition title-cased
            // mid-sentence; downcase the noun so the lead "Chance of" sits
            // naturally. Other locales' condition resources may already be
            // lowercase or have grammatical case to handle — this lowering is
            // safe for English ("Rain" → "rain") and a no-op for languages
            // where the condition resource is already in lower form.
            PrecipLikelihood.POSSIBLE -> if (accessoryPhrase != null) {
                resources.getString(
                    R.string.insight_precip_chance_with_accessory,
                    effectiveChanceType,
                    accessoryPhrase,
                )
            } else {
                resources.getString(R.string.insight_precip_chance, effectiveChanceType)
            }
        }
    }

    // The Precipitation time = Peak hour form of [formatPrecip]: the same four
    // templates with a time phrase after the condition ("Rain at 2pm, bring an
    // umbrella."), gated on the accessory exactly as the untimed form is.
    private fun formatTimedPrecip(
        likelihood: PrecipLikelihood,
        rawType: String,
        chanceType: String,
        timePhrase: String,
        accessoryPhrase: String?,
    ): String {
        return when (likelihood) {
            PrecipLikelihood.LIKELY -> if (accessoryPhrase != null) {
                resources.getString(R.string.insight_precip_timed_with_accessory, rawType, timePhrase, accessoryPhrase)
            } else {
                resources.getString(R.string.insight_precip_timed, rawType, timePhrase)
            }
            PrecipLikelihood.POSSIBLE -> if (accessoryPhrase != null) {
                resources.getString(
                    R.string.insight_precip_timed_chance_with_accessory,
                    chanceType,
                    timePhrase,
                    accessoryPhrase,
                )
            } else {
                resources.getString(R.string.insight_precip_timed_chance, chanceType, timePhrase)
            }
        }
    }

    // When precipitation is expected, as a bare phrase, from the likely (≥ 50%)
    // spells: "all day" / "all night" when it covers most of the period;
    // "overnight" when it falls only in the early hours ("at 2am" sounds
    // robotic and the user is asleep); "at 2pm" for one hour, "from 2 to 6pm"
    // for one stretch; two spells joined ("at 2 and 6pm", "from 8 to 10am and
    // at 6pm"); and "on and off from 8am to 6pm" for three or more. With no
    // likely hour, the peak hour ("Chance of rain at 2pm."), unless no hourly
    // entry backed it (null: untimed).
    private fun precipWindowPhrase(
        spells: List<PrecipSpell>,
        peak: LocalTime,
        hourKnown: Boolean,
        wholePeriod: Boolean,
        period: ForecastPeriod,
    ): String? {
        val overnight = resources.getString(R.string.insight_precip_overnight).trim()
        return when {
            wholePeriod -> resources.getString(
                if (period == ForecastPeriod.TONIGHT) R.string.insight_precip_all_night else R.string.insight_precip_all_day,
            )
            spells.isEmpty() -> when {
                !hourKnown -> null
                peak.hour in OVERNIGHT_HOURS -> overnight
                else -> resources.getString(R.string.insight_precip_at_time, spokenTime(peak))
            }
            spells.all { it.isOvernight() } -> overnight
            spells.size == 1 -> spellPhrase(spells.single())
            spells.size == 2 -> {
                val (first, second) = spells
                if (first.isOneHour() && second.isOneHour()) {
                    val (a, b) = spokenTimePair(first.start, second.start)
                    resources.getString(R.string.insight_precip_at_two_times, a, b)
                } else {
                    resources.getString(R.string.insight_precip_and, spellPhrase(first), spellPhrase(second))
                }
            }
            else -> {
                val (a, b) = spokenTimePair(spells.first().start, spells.last().end)
                resources.getString(R.string.insight_precip_on_and_off, a, b)
            }
        }
    }

    private fun spellPhrase(spell: PrecipSpell): String = if (spell.isOneHour()) {
        resources.getString(R.string.insight_precip_at_time, spokenTime(spell.start))
    } else {
        val (a, b) = spokenTimePair(spell.start, spell.end)
        resources.getString(R.string.insight_precip_from_to, a, b)
    }

    private fun PrecipSpell.isOneHour(): Boolean = end == start.plusHours(1)

    // Entirely within the early hours: starts 00:00–04:59 and is over by 5am
    // without wrapping past midnight.
    private fun PrecipSpell.isOvernight(): Boolean =
        start.hour in OVERNIGHT_HOURS && end > start && end <= LocalTime.of(OVERNIGHT_HOURS.last + 1, 0)

    /**
     * Two times for one phrase ("from 2 to 6pm", "at 2 and 6pm"). In English
     * the first drops its am/pm when both share it, as people say it;
     * "midnight" and "noon" stay whole. Other locales speak 24h times, so
     * both render in full.
     */
    private fun spokenTimePair(first: LocalTime, second: LocalTime): Pair<String, String> {
        val named = { t: LocalTime -> t.minute == 0 && (t.hour == 0 || t.hour == 12) }
        if (locale.language != "en" || named(first) || named(second) || (first.hour < 12) != (second.hour < 12)) {
            return spokenTime(first) to spokenTime(second)
        }
        val h12 = ((first.hour + 11) % 12) + 1
        val bare = if (first.minute == 0) h12.toString() else String.format(Locale.ROOT, "%d:%02d", h12, first.minute)
        return bare to spokenTime(second)
    }

    /**
     * Single-item extras / clothes-carry sentence. Period-aware: on TODAY the
     * sentence introduces the evening with "Tonight, bring …"; on TONIGHT the
     * band lead already established the night context, so we use the short
     * "Bring …" template to avoid a redundant second "Tonight" intro.
     */
    private fun formatExtras(period: ForecastPeriod, item: String): String? {
        // Short-circuit before article picking: prefixArticle("") emits "a "
        // via the "a %1$s" template, which is non-blank and would slip past a
        // post-rendering isBlank() check.
        if (item.isBlank()) return null
        val renderedItem = phraser.withArticle(item)
        if (renderedItem.isBlank()) return null
        val template = if (period == ForecastPeriod.TONIGHT) {
            R.string.insight_extras_at_night
        } else {
            R.string.insight_extras
        }
        return resources.getString(template, renderedItem)
    }

    private fun formatEveningEventExtras(
        extras: EveningEventExtrasClause,
        alreadyMentionedAccessories: Set<String> = emptySet(),
        daytimePrecip: PrecipClause? = null,
    ): String? {
        val rainTime = extras.rainTime
        // Accessories (umbrella) are silenced from the incoming items list for
        // the same reason they're silenced in the main wear-list: until the
        // accessory catalog lands we only name temperature-driven clothing
        // there. If the user has opted into the umbrella rule and the evening's
        // peak condition warrants one (RAIN / DRIZZLE / THUNDERSTORM — see
        // [warrantsRainAccessory]), we re-inject the chosen accessory below so
        // the existing insight_extras_with_rain template carries it ("…, bring
        // a jacket and an umbrella.") and the bare-rain path is promoted to
        // the item-led template. SNOW peaks (or a null condition on a
        // pre-field cached payload) skip the injection — same gating as
        // formatPrecip — so "Tonight, rain, bring an umbrella."
        // doesn't slip out when the underlying peak is actually snow.
        val filteredItems = extras.items.filterNot(::isAccessory)
        // The carried accessory rides in on the extras's own items (the fired
        // umbrella rule), unless the daytime precip clause already named it —
        // re-naming the same umbrella the morning sentence carried adds nothing
        // ("…, bring an umbrella. Tonight, drizzle, bring an umbrella."). When
        // it's already mentioned the injection drops and the clause falls back
        // to the bare-rain wording ("Tonight, chance of drizzle.") so the
        // evening rain still surfaces without the redundant carry.
        val accessoryKey = extras.items.firstOrNull(::isAccessory)
            ?.takeIf { accessoriesFormat == AccessoriesFormat.ALWAYS }
            ?.takeIf { rainTime != null && extras.warrantsRainAccessory() }
            ?.takeIf { normalizeItemKey(it) !in alreadyMentionedAccessories }
        val items = if (accessoryKey != null) filteredItems + accessoryKey else filteredItems
        val renderedItems = if (items.isEmpty()) "" else phraser.joinItems(items)
        // The condition noun the evening clause names — the same conditionRes()
        // label the main precip clause uses, so a stormy or snowy evening reads
        // "Tonight, thunderstorm at 9pm, …" / "Tonight, snow at 9pm, …" rather
        // than mislabelling every wet evening as "rain". Lowercased to match the
        // mid-sentence casing the main chance clause already applies (the
        // condition resources are Title Case for the sentence-leading main
        // clause). precipCondition is null on cached payloads written before the
        // field existed — fall back to RAIN so they keep their prior wording
        // rather than guessing a different noun.
        val primaryNoun =
            resources.getString(conditionRes(extras.precipCondition ?: WeatherCondition.RAIN))
                .lowercase(locale)
        val secondaryNoun = extras.secondaryPrecipCondition
            ?.let { resources.getString(conditionRes(it)).lowercase(locale) }
        val conditionNoun = when {
            secondaryNoun == null -> primaryNoun
            extras.likelihood == PrecipLikelihood.LIKELY &&
                extras.secondaryPrecipLikelihood == PrecipLikelihood.POSSIBLE ->
                resources.getString(R.string.insight_precip_with_chance, primaryNoun, secondaryNoun)
            extras.likelihood == PrecipLikelihood.POSSIBLE ->
                resources.getString(R.string.insight_precip_or, primaryNoun, secondaryNoun)
            else ->
                resources.getString(R.string.insight_precip_and, primaryNoun, secondaryNoun)
        }
        if (renderedItems.isBlank()) {
            // No items left to name. If there's a rain time, the clause
            // collapses to the bare-rain prose (the only signal left);
            // otherwise the whole extras is empty and we drop it.
            if (rainTime == null) return null
            // Drop the bare evening rain echo when the daytime precip clause
            // already named the same condition(s) at least as confidently — the
            // listener would otherwise hear "rain" twice with no new clothes
            // vocabulary between them ("Rain. Tonight, rain."). A different
            // evening condition (snow day + evening rain), an added secondary
            // hazard (evening thunderstorm), or an escalation from a hedged
            // daytime "chance of rain" to a confident evening "rain" still
            // surfaces, and an item-led evening clause adds vocabulary so it
            // never reaches this branch.
            val daySecondaryLikelihood = daytimePrecip?.secondaryLikelihood
            val eveningSecondaryLikelihood = extras.secondaryPrecipLikelihood
            val secondaryAtLeastAsConfident =
                daytimePrecip?.secondaryCondition == null ||
                    (
                        daySecondaryLikelihood != null &&
                            eveningSecondaryLikelihood != null &&
                            daySecondaryLikelihood <= eveningSecondaryLikelihood
                        )
            if (daytimePrecip != null &&
                daytimePrecip.condition == (extras.precipCondition ?: WeatherCondition.RAIN) &&
                daytimePrecip.secondaryCondition == extras.secondaryPrecipCondition &&
                daytimePrecip.likelihood <= extras.likelihood &&
                secondaryAtLeastAsConfident
            ) {
                return null
            }
            val template = when (extras.likelihood) {
                PrecipLikelihood.LIKELY -> R.string.insight_evening_rain
                PrecipLikelihood.POSSIBLE -> R.string.insight_evening_rain_chance
            }
            return resources.getString(template, eveningRainQualifier(extras), conditionNoun)
        }
        // No rain — bare item-led sentence. Always uses the TODAY-context
        // "Tonight, bring …" template because the evening extras only fires
        // on TODAY (the TONIGHT pass uses calendarExtras for event-anchored
        // extras).
        rainTime ?: return resources.getString(R.string.insight_extras, renderedItems)
        // Hedge the item-led wording when only one model spotted the rain,
        // matching the bare-rain path's chance-of-rain template.
        val template = when (extras.likelihood) {
            PrecipLikelihood.LIKELY -> R.string.insight_extras_with_rain
            PrecipLikelihood.POSSIBLE -> R.string.insight_extras_with_rain_chance
        }
        return resources.getString(template, renderedItems, eveningRainQualifier(extras), conditionNoun)
    }

    // Timing qualifier for the evening extras's rain mention: post-midnight
    // peaks (00:00–04:59) read " overnight" — the one case the clause's
    // "Tonight," lead doesn't cover — and everything else gets no qualifier
    // at all, because repeating "tonight" mid-sentence stuttered ("Tonight,
    // drizzle tonight, bring an umbrella."). The separator lives
    // in the resource rather than the template (the templates butt the
    // qualifier slot up against the condition noun so the empty case leaves no
    // stray gap), and each locale picks its own side for it: " overnight"
    // after the noun, "밤새 " before it, none in ja / zh / th.
    //
    // With Precipitation time on, the evening rain gets its window too
    // ("Tonight, rain from 7 to 9pm, …", see [precipWindowPhrase]), separated
    // the same way the locale separates "overnight".
    private fun eveningRainQualifier(extras: EveningEventExtrasClause): String {
        val time = extras.rainTime ?: return ""
        if (extras.secondaryPrecipCondition != null) return ""
        val overnight = resources.getString(R.string.insight_precip_overnight)
        if (precipTimeFormat != PrecipTimeFormat.WINDOW) {
            return if (time.hour in OVERNIGHT_HOURS) overnight else ""
        }
        val phrase = precipWindowPhrase(
            extras.rainSpells, time, extras.rainHourKnown, extras.rainWholePeriod, ForecastPeriod.TONIGHT,
        ) ?: return ""
        if (phrase == overnight.trim()) return overnight
        return when {
            overnight.startsWith(" ") -> " $phrase"
            overnight.endsWith(" ") -> "$phrase "
            else -> phrase
        }
    }

    private fun leadRes(period: ForecastPeriod, isFutureDay: Boolean, overnight: Boolean): Int = when (period) {
        ForecastPeriod.TODAY -> if (isFutureDay) R.string.insight_lead_tomorrow else R.string.insight_lead_today
        // The ongoing overnight leads with "Overnight", not "Tonight", so the
        // spoken / written prose matches the "Overnight" page + outfit labels.
        ForecastPeriod.TONIGHT -> when {
            overnight -> R.string.insight_lead_overnight
            isFutureDay -> R.string.insight_lead_tomorrow_night
            else -> R.string.insight_lead_tonight
        }
    }

    private fun conditionRes(condition: WeatherCondition): Int = when (condition) {
        WeatherCondition.CLEAR -> R.string.insight_condition_clear
        WeatherCondition.PARTLY_CLOUDY -> R.string.insight_condition_partly_cloudy
        WeatherCondition.CLOUDY -> R.string.insight_condition_cloudy
        WeatherCondition.FOG -> R.string.insight_condition_fog
        WeatherCondition.DRIZZLE -> R.string.insight_condition_drizzle
        WeatherCondition.RAIN -> R.string.insight_condition_rain
        WeatherCondition.SNOW -> R.string.insight_condition_snow
        WeatherCondition.THUNDERSTORM -> R.string.insight_condition_thunderstorm
        WeatherCondition.UNKNOWN -> R.string.insight_condition_unknown
    }

    /**
     * Render a [WeekAheadInsight] as the single-line headline shown above
     * the 7-day chart deck. Each clause that fires ([WeekAheadInsight.rain],
     * [WeekAheadInsight.firstWarmer], [WeekAheadInsight.firstCooler],
     * [WeekAheadInsight.persistence]) contributes one phrase; the phrases
     * join chronologically by their date (persistence sorts first since it
     * covers the whole window) so a noisy week reads "Warmer tomorrow,
     * cooler Sunday." or "Hot all week, rain Friday." instead of collapsing
     * to one.
     *
     * The day reference inside each phrase resolves to "tomorrow" when the
     * clause carries `isTomorrow = true`; otherwise it renders the long
     * day-of-week name in the user's locale ("Thursday", "Donnerstag" via
     * the resource template). Persistence phrases carry no date.
     */
    fun formatWeekAhead(insight: WeekAheadInsight): String {
        // (sortKey, phrase). Persistence has no date and sorts first; the
        // remaining clauses sort by date. Phrases are stripped of their
        // trailing full stop so we can join with the locale separator and
        // append a single final one — every today_week_ahead_* template ends
        // in a literal "." or, in CJK locales, the ideographic "。"; the
        // final terminator re-applies whichever the templates used, so a
        // Japanese headline doesn't end in a stray ASCII period (or keep
        // mid-sentence 。 the join was supposed to strip).
        val clauses = mutableListOf<Pair<LocalDate?, String>>()
        insight.persistence?.let { clauses += null to renderClause(it) }
        insight.firstWarmer?.let { clauses += clauseDate(it) to renderClause(it) }
        insight.firstCooler?.let { clauses += clauseDate(it) to renderClause(it) }
        insight.rain?.let { clauses += clauseDate(it) to renderClause(it) }
        val rawPhrases = clauses
            .sortedWith(compareBy(nullsFirst()) { it.first })
            .map { it.second }
        val terminator = if (rawPhrases.any { it.endsWith("。") }) "。" else "."
        val sorted = rawPhrases.map { it.trimEnd('.', '。') }
        // Lowercase the first letter of each non-leading clause so the joined
        // sentence reads naturally ("…, cooler Sunday." rather than "…,
        // Cooler Sunday."). Templates are authored with a sentence-leading
        // capital so the solo case still reads correctly. Locale-naïve for
        // non-English translations that capitalize nouns mid-sentence
        // (e.g. German "Regen") — translators can split into leading /
        // mid-sentence templates if needed.
        val joined = sorted.mapIndexed { index, phrase ->
            if (index == 0) phrase else phrase.replaceFirstChar { it.lowercase(locale) }
        }
        val separator = resources.getString(R.string.today_week_ahead_separator)
        return joined.joinToString(separator = separator, postfix = terminator)
    }

    private fun renderClause(clause: WeekAheadClause): String = when (clause) {
        is WeekAheadClause.Rain -> resources.getString(
            weekAheadPrecipRes(clause.condition),
            dayReference(clause.date, clause.isTomorrow),
        )
        is WeekAheadClause.Warmer -> resources.getString(
            R.string.today_week_ahead_warmer,
            dayReference(clause.date, clause.isTomorrow),
        )
        is WeekAheadClause.Cooler -> resources.getString(
            R.string.today_week_ahead_cooler,
            dayReference(clause.date, clause.isTomorrow),
        )
        WeekAheadClause.StaysHot -> resources.getString(R.string.today_week_ahead_stays_hot)
        WeekAheadClause.StaysCold -> resources.getString(R.string.today_week_ahead_stays_cold)
    }

    private fun clauseDate(clause: WeekAheadClause): LocalDate? = when (clause) {
        is WeekAheadClause.Rain -> clause.date
        is WeekAheadClause.Cooler -> clause.date
        is WeekAheadClause.Warmer -> clause.date
        WeekAheadClause.StaysHot, WeekAheadClause.StaysCold -> null
    }

    private fun weekAheadPrecipRes(condition: WeatherCondition): Int = when (condition) {
        WeatherCondition.SNOW -> R.string.today_week_ahead_snow_likely
        // RAIN / DRIZZLE / THUNDERSTORM / anything else precipitating reads
        // naturally as "rain" at the weekly headline coarseness. The today /
        // tonight insight covers the fine-grained condition word.
        else -> R.string.today_week_ahead_rain_likely
    }

    private fun dayReference(date: LocalDate, isTomorrow: Boolean): String {
        if (isTomorrow) return resources.getString(R.string.today_week_ahead_day_tomorrow)
        val dayName = date.dayOfWeek.getDisplayName(TextStyle.FULL, locale)
        return resources.getString(R.string.today_week_ahead_day_on_named, dayName)
    }

    /**
     * Public entry point for callers (e.g. the Nest-Hub outfit card) that
     * want a single time rendered the same way the prose renders it —
     * "3pm" in English, "15 Uhr" in German, etc. — without having to build
     * a full [InsightSummary] first.
     */
    fun formatTime(time: LocalTime): String = spokenTime(time)

    /**
     * Just the peak chance-of-rain percentage ("60%") for the compact conditions
     * strip (widget + Cast / Home Assistant card), where the droplet glyph already
     * says "rain" and the time would only crowd the row. The same "${pct}%" value
     * formatting the precipitation chart readout uses.
     */
    fun formatPeakRainShort(percent: Int): String =
        resources.getString(R.string.conditions_rain_pct, percent)

    /**
     * 24h LocalTime → spoken form for TTS and display.
     *
     * English (`en-*`): 12h named forms ("midnight", "2am", "noon", "3:30pm").
     * All other locales: 24h templates driven by `insight_time_hour` /
     * `insight_time_hour_minutes` resource strings so each locale can express
     * its natural spoken form ("%1$d Uhr", "%1$d時", etc.) rather than
     * digit-colon-digit pairs that TTS engines mispronounce.
     */
    private fun spokenTime(time: LocalTime): String {
        val hour = time.hour
        val minute = time.minute
        if (locale.language == "en") {
            if (hour == 0 && minute == 0) return resources.getString(R.string.insight_time_midnight)
            if (hour == 12 && minute == 0) return resources.getString(R.string.insight_time_noon)
            val h12 = ((hour + 11) % 12) + 1
            val template = when {
                hour < 12 && minute == 0 -> R.string.insight_time_am
                hour < 12 -> R.string.insight_time_am_minutes
                minute == 0 -> R.string.insight_time_pm
                else -> R.string.insight_time_pm_minutes
            }
            return if (minute == 0) resources.getString(template, h12)
            else resources.getString(template, h12, minute)
        }
        return if (minute == 0) {
            resources.getString(R.string.insight_time_hour, hour)
        } else {
            resources.getString(R.string.insight_time_hour_minutes, hour, minute)
        }
    }

    companion object {
        // Hours treated as "overnight" when collapsing precip times. 5am is borderline
        // morning rather than night, so the band stops at 4:59.
        private val OVERNIGHT_HOURS = 0..4

        /** Build a formatter that renders prose in [locale] using [context]'s resources. */
        fun forContext(
            context: Context,
            locale: Locale = context.currentResourcesLocale(),
            temperatureUnit: TemperatureUnit = TemperatureUnit.CELSIUS,
            rangeFormat: RangeFormat = RangeFormat.DEGREES,
            clothesFormat: ClothesFormat = ClothesFormat.ITEMS,
            bottomsFormat: BottomsFormat = BottomsFormat.IF_GARMENTS,
            accessoriesFormat: AccessoriesFormat = AccessoriesFormat.ALWAYS,
            precipTimeFormat: PrecipTimeFormat = PrecipTimeFormat.NONE,
            periodPreamble: PreambleVisibility = PreambleVisibility.ALWAYS,
            wearPreamble: PreambleVisibility = PreambleVisibility.ALWAYS,
        ): InsightFormatter =
            InsightFormatter(
                context.localizedResources(locale),
                locale,
                temperatureUnit,
                rangeFormat,
                clothesFormat,
                bottomsFormat,
                accessoriesFormat,
                precipTimeFormat,
                periodPreamble,
                wearPreamble,
            )

        /** Convenience for the common path: render in the user's [Region]-derived locale. */
        fun forRegion(
            context: Context,
            region: Region,
            temperatureUnit: TemperatureUnit = TemperatureUnit.CELSIUS,
            rangeFormat: RangeFormat = RangeFormat.DEGREES,
            clothesFormat: ClothesFormat = ClothesFormat.ITEMS,
            bottomsFormat: BottomsFormat = BottomsFormat.IF_GARMENTS,
            accessoriesFormat: AccessoriesFormat = AccessoriesFormat.ALWAYS,
            precipTimeFormat: PrecipTimeFormat = PrecipTimeFormat.NONE,
            periodPreamble: PreambleVisibility = PreambleVisibility.ALWAYS,
            wearPreamble: PreambleVisibility = PreambleVisibility.ALWAYS,
        ): InsightFormatter {
            val locale = region.toJavaLocale() ?: context.currentResourcesLocale()
            return forContext(
                context,
                locale,
                temperatureUnit,
                rangeFormat,
                clothesFormat,
                bottomsFormat,
                accessoriesFormat,
                precipTimeFormat,
                periodPreamble,
                wearPreamble,
            )
        }
    }
}

private fun Region.toJavaLocale(): Locale? = bcp47?.let { Locale.forLanguageTag(it) }

private fun Context.localizedResources(locale: Locale): Resources {
    val config = Configuration(resources.configuration).apply { setLocale(locale) }
    return createConfigurationContext(config).resources
}

private fun Context.currentResourcesLocale(): Locale {
    val locales = resources.configuration.locales
    if (!locales.isEmpty) return locales[0]
    @Suppress("DEPRECATION")
    return resources.configuration.locale
}
