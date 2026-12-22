package app.clothescast.core.domain.model

/**
 * True when this condition represents falling precipitation (rain, drizzle,
 * snow, thunderstorm) as opposed to a dry sky state (clear, cloud, fog) or
 * the unknown sentinel. Shared by the today/tonight and week-ahead insight
 * paths so they agree on what counts as "it's precipitating".
 */
internal fun WeatherCondition.isPrecipitation(): Boolean = when (this) {
    WeatherCondition.DRIZZLE,
    WeatherCondition.RAIN,
    WeatherCondition.SNOW,
    WeatherCondition.THUNDERSTORM -> true
    WeatherCondition.CLEAR,
    WeatherCondition.PARTLY_CLOUDY,
    WeatherCondition.CLOUDY,
    WeatherCondition.FOG,
    WeatherCondition.UNKNOWN -> false
}

/**
 * True when a "bring an umbrella" carried accessory reads correctly for this
 * condition — wet, rain-shaped precipitation the user shelters under. RAIN and
 * DRIZZLE qualify; THUNDERSTORM does too — it's rain with lightning, and a
 * thunderstorm forecast is still a wet one the user wants an umbrella for. SNOW
 * isn't wet-in-the-umbrella sense, and FOG / dry-sky / UNKNOWN states aren't
 * precipitation at all.
 *
 * The single source of truth shared by every umbrella surface so they can't
 * drift: the rule engine ([EvaluateClothesRules]) gates the carried-accessory
 * rule on it (so the home-screen icon, the bulleted recommendations, and the
 * outfit card all agree), and the prose formatter gates the "bring an umbrella"
 * clause on it too.
 */
fun WeatherCondition.warrantsRainAccessory(): Boolean = when (this) {
    WeatherCondition.RAIN,
    WeatherCondition.DRIZZLE,
    WeatherCondition.THUNDERSTORM -> true
    WeatherCondition.SNOW,
    WeatherCondition.FOG,
    WeatherCondition.CLEAR,
    WeatherCondition.PARTLY_CLOUDY,
    WeatherCondition.CLOUDY,
    WeatherCondition.UNKNOWN -> false
}

/**
 * True when this condition is frozen precipitation — snow — which an umbrella
 * doesn't shelter against.
 *
 * This is the carried-accessory gate the *rule engine* uses
 * ([EvaluateClothesRules], mirrored in [OutfitSuggestion.fromForecast]), and
 * it's deliberately the inverse-minus-snow of [warrantsRainAccessory] rather
 * than `!warrantsRainAccessory()`. The rule engine reads the daily aggregate
 * `precipitationProbabilityMaxPct` — the blended-consensus chance of rain — so
 * the rain-gear rules ([ClothesRule.PrecipitationProbabilityAbove]) fire purely
 * on that probability; the only thing the condition gate adds is suppressing
 * rain gear on a *snowy* day (snow can clear the probability gate too, and you
 * don't umbrella snow). Any rain-shaped day keeps the umbrella, so the card,
 * the recommendations, and the prose agree.
 */
internal fun WeatherCondition.isFrozenPrecipitation(): Boolean = this == WeatherCondition.SNOW

/**
 * The single blended-consensus probability-of-precipitation bar shared across
 * every rain surface — the prose's "chance of rain", the umbrella / rain-jacket
 * defaults ([ClothesRule.DEFAULTS]), and the conditions strip's droplet
 * ([app.clothescast.ui.garment] `RAIN_PEAK_THRESHOLD_PCT`). It's a *consensus
 * blend*, not a per-model agreement vote: the day's
 * [DailyForecast.precipitationProbabilityMaxPct] and the hourly
 * [HourlyForecast.precipitationProbabilityPct] are already the cross-model
 * blended chance of rain (see ConsensusBlend.kt), so every surface keys off the
 * same number and can't disagree.
 *
 * Two tiers, in precipitation-probability percent:
 *  - [POSSIBLE_THRESHOLD] (10%) — the chance-of-rain bar: at/above it the prose
 *    says "chance of rain", the umbrella default fires, and the strip shows a
 *    droplet.
 *  - [LIKELY_THRESHOLD] (50%) — the confident-rain bar: at/above it the prose
 *    drops the hedge and just says "rain", and the rain-jacket default fires.
 */
object PrecipProbability {
    const val POSSIBLE_THRESHOLD: Double = 10.0
    const val LIKELY_THRESHOLD: Double = 50.0

    /**
     * Fraction of a period's reported hours that must clear [LIKELY_THRESHOLD]
     * before the insight stops naming a single peak hour ("Rain at 4pm.") and
     * says the rain runs the whole window ("Rain all day."). 0.6 = a clear
     * majority of the hours are wet, so a single time would undersell it — the
     * exact case where the chart shows rain ≥ 50% across nearly every hour.
     * Pairs with a separate "two or more separated rainy spells also count as
     * all-day" rule in the renderer; either condition trips the all-day wording.
     */
    const val ALL_DAY_COVERAGE_FRACTION: Double = 0.6
}

/**
 * What kind of precipitation a window's wet hours carry, for labeling the
 * precipitation charts. Open-Meteo's probability and amount series already
 * cover rain and snow together, so the charts plot one combined series; only
 * the words around it ("Chance of rain" vs "Chance of snow") need to know.
 */
enum class PrecipitationKind { RAIN, SNOW, MIXED }

/**
 * Classifies [hourly]'s wet hours — those [isWet] accepts — by their weather
 * condition. Snow-only wet hours read [PrecipitationKind.SNOW], snow alongside
 * rain, drizzle or thunderstorms reads [PrecipitationKind.MIXED], and
 * everything else, a dry window included, stays [PrecipitationKind.RAIN] so the
 * default labels are unchanged.
 *
 * [isWet] is the caller's own dryness test, so the label can only name what
 * that chart actually surfaces: the probability card counts an hour by its
 * chance, the amount card by its millimetres.
 */
fun precipitationKind(
    hourly: List<HourlyForecast>,
    isWet: (HourlyForecast) -> Boolean,
): PrecipitationKind {
    var snow = false
    var rain = false
    for (hour in hourly) {
        if (!isWet(hour)) continue
        when {
            hour.condition.isFrozenPrecipitation() -> snow = true
            hour.condition.isPrecipitation() -> rain = true
        }
    }
    return when {
        snow && rain -> PrecipitationKind.MIXED
        snow -> PrecipitationKind.SNOW
        else -> PrecipitationKind.RAIN
    }
}

/**
 * Relative hazard severity of precipitating [WeatherCondition]s, used to rank
 * conditions within the same [PrecipLikelihood] tier:
 * `THUNDERSTORM > SNOW > RAIN > DRIZZLE`. Non-precipitating conditions rank 0.
 */
internal fun WeatherCondition.precipSeverity(): Int = when (this) {
    WeatherCondition.THUNDERSTORM -> 4
    WeatherCondition.SNOW -> 3
    WeatherCondition.RAIN -> 2
    WeatherCondition.DRIZZLE -> 1
    WeatherCondition.CLEAR,
    WeatherCondition.PARTLY_CLOUDY,
    WeatherCondition.CLOUDY,
    WeatherCondition.FOG,
    WeatherCondition.UNKNOWN -> 0
}

/**
 * One selected precipitation condition for a forecast window: the normalized
 * precipitating [condition], its [likelihood] tier (from its peak hourly
 * probability), and the [peakTime] / [maxProbabilityPct] at which it peaks.
 */
internal data class SelectedPrecipCondition(
    val condition: WeatherCondition,
    val likelihood: PrecipLikelihood,
    val peakTime: java.time.LocalTime,
    val maxProbabilityPct: Double,
)

/**
 * Selects up to two distinct precipitating conditions from [hourly] for a
 * forecast window:
 *
 *  1. Considers hours with `precipitationProbabilityPct >=`
 *     [PrecipProbability.POSSIBLE_THRESHOLD] (10%). Non-precipitating codes at
 *     those hours are coerced to [WeatherCondition.RAIN] (matching the single-
 *     number consensus rule so a high-POP overcast hour still reads as rain),
 *     or to [WeatherCondition.SNOW] when snow is all the window's codes call
 *     for: an overcast hour at the edge of a snowfall is a chance of snow.
 *  2. Groups by condition, taking each condition's peak probability and hour.
 *  3. Collapses `DRIZZLE` and `RAIN` when both are present: `RAIN` subsumes
 *     `DRIZZLE` when `RAIN` is at least as likely; when `DRIZZLE` is `LIKELY`
 *     and `RAIN` is only `POSSIBLE`, `DRIZZLE` wins alone (avoiding "Drizzle,
 *     with a chance of rain").
 *  4. Ranks by likelihood tier first (`LIKELY` before `POSSIBLE`), then by
 *     severity (`THUNDERSTORM > SNOW > RAIN > DRIZZLE`), and returns at most 2.
 */
internal fun selectPrecipConditions(
    hourly: List<HourlyForecast>,
    fallbackCondition: WeatherCondition,
): List<SelectedPrecipCondition> {
    val byCondition = LinkedHashMap<WeatherCondition, SelectedPrecipCondition>()
    val onlySnow = hourly.onlySnowForecast(fallbackCondition)
    for (hour in hourly) {
        if (hour.precipitationProbabilityPct < PrecipProbability.POSSIBLE_THRESHOLD) continue
        val normalized = hour.precipCondition(fallbackCondition, onlySnow)
        val existing = byCondition[normalized]
        if (existing == null || hour.precipitationProbabilityPct > existing.maxProbabilityPct) {
            val likelihood = if (hour.precipitationProbabilityPct >= PrecipProbability.LIKELY_THRESHOLD) {
                PrecipLikelihood.LIKELY
            } else {
                PrecipLikelihood.POSSIBLE
            }
            byCondition[normalized] = SelectedPrecipCondition(
                condition = normalized,
                likelihood = likelihood,
                peakTime = hour.time,
                maxProbabilityPct = hour.precipitationProbabilityPct,
            )
        }
    }
    if (byCondition.isEmpty()) return emptyList()

    val rain = byCondition[WeatherCondition.RAIN]
    val drizzle = byCondition[WeatherCondition.DRIZZLE]
    if (rain != null && drizzle != null) {
        if (rain.likelihood <= drizzle.likelihood) {
            byCondition.remove(WeatherCondition.DRIZZLE)
        } else {
            byCondition.remove(WeatherCondition.RAIN)
        }
    }

    return byCondition.values
        .sortedWith(compareBy<SelectedPrecipCondition> { it.likelihood.ordinal }.thenByDescending { it.condition.precipSeverity() })
        .take(2)
}

/** Whether snow is the only precipitation forecast in the hours that clear [PrecipProbability.POSSIBLE_THRESHOLD]. */
private fun List<HourlyForecast>.onlySnowForecast(fallbackCondition: WeatherCondition): Boolean {
    val forecast = filter { it.precipitationProbabilityPct >= PrecipProbability.POSSIBLE_THRESHOLD }
        .map { if (it.condition == WeatherCondition.UNKNOWN) fallbackCondition else it.condition }
        .filter { it.isPrecipitation() }
    return forecast.isNotEmpty() && forecast.all { it.isFrozenPrecipitation() }
}

/**
 * What this hour's chance of precipitation is a chance of. A dry code takes the
 * window's snow when [onlySnow], else rain; an hour with no code at all isn't
 * known to be part of the snowfall, so it stays rain.
 */
private fun HourlyForecast.precipCondition(
    fallbackCondition: WeatherCondition,
    onlySnow: Boolean,
): WeatherCondition {
    val raw = if (condition == WeatherCondition.UNKNOWN) fallbackCondition else condition
    return when {
        raw.isPrecipitation() -> raw
        onlySnow && condition != WeatherCondition.UNKNOWN -> WeatherCondition.SNOW
        else -> WeatherCondition.RAIN
    }
}

/**
 * Picks the representative [WeatherCondition] for a sliced window's [hourly]
 * series: uses the primary condition from [selectPrecipConditions] when any
 * hour clears [PrecipProbability.POSSIBLE_THRESHOLD], otherwise keeps the
 * dry-sky condition at the highest-probability hour (or [fallbackCondition]).
 */
internal fun representativeWindowCondition(
    hourly: List<HourlyForecast>,
    fallbackCondition: WeatherCondition,
): WeatherCondition {
    val selected = selectPrecipConditions(hourly, fallbackCondition)
    if (selected.isNotEmpty()) return selected.first().condition
    return hourly.maxByOrNull { it.precipitationProbabilityPct }
        ?.condition
        ?.takeIf { it != WeatherCondition.UNKNOWN }
        ?: fallbackCondition
}

/**
 * True when this forecast's precipitation is snow-only (no liquid/wet
 * precipitation such as rain, drizzle, or thunderstorm clearing
 * [PrecipProbability.POSSIBLE_THRESHOLD]). Used by the rain-gear suppression
 * gate so pure-snow windows suppress umbrellas and rain jackets while mixed
 * snow-and-rain windows keep them.
 */
internal fun DailyForecast.isSnowOnlyPrecipitation(): Boolean {
    if (!condition.isFrozenPrecipitation()) return false
    if (hourly.isEmpty()) return true
    val selected = selectPrecipConditions(hourly, condition)
    return selected.isEmpty() || selected.none { it.condition.warrantsRainAccessory() }
}

/**
 * Highest precipitation probability among snow hours in this forecast window
 * (the hours [selectPrecipConditions] counts as snow, so the snow rules and the
 * summary go by one number), or `null` when no snow is present (falling back to
 * [DailyForecast.precipitationProbabilityMaxPct] when no hourly series is
 * present and [DailyForecast.condition] is snow). Returning `null` when snow is
 * absent preserves the snow-presence check even for a 0% threshold rule.
 */
internal fun DailyForecast.snowProbabilityMaxPct(): Double? {
    if (hourly.isEmpty()) {
        return if (condition.isFrozenPrecipitation()) precipitationProbabilityMaxPct else null
    }
    val onlySnow = hourly.onlySnowForecast(condition)
    return hourly
        .filter { it.precipCondition(condition, onlySnow).isFrozenPrecipitation() }
        .maxOfOrNull { it.precipitationProbabilityPct }
}

/**
 * Highest precipitation probability among the hours that aren't snow: the
 * chance of rain the rain gear answers to. It's
 * [DailyForecast.precipitationProbabilityMaxPct] unless snow is forecast, and 0
 * when snow is all there is.
 */
internal fun DailyForecast.rainProbabilityMaxPct(): Double {
    if (snowProbabilityMaxPct() == null) return precipitationProbabilityMaxPct
    val onlySnow = hourly.onlySnowForecast(condition)
    return hourly
        .filterNot { it.precipCondition(condition, onlySnow).isFrozenPrecipitation() }
        .maxOfOrNull { it.precipitationProbabilityPct }
        ?: 0.0
}
