package app.clothescast.core.domain.model

/**
 * A user-configured rule that suggests an item of clothing or gear when a forecast
 * crosses a threshold.
 *
 * Temperature thresholds are checked against "feels like" (apparent) values rather
 * than raw 2 m air temperature — what the user actually experiences when stepping
 * outside, factoring in wind chill and humidity. Precipitation rules check the day's
 * peak probability.
 *
 * [item] is a typed [Garment]; the on-disk DTO stores its key as a string and
 * drops any stored rule whose key isn't in the catalog (legacy free-form items
 * from before the catalog existed). The editor picks from the fixed catalog, so
 * new rules are always catalog garments.
 *
 * TODO(rules-redesign): broaden the [Garment] catalog beyond tops + bottoms
 * (headwear, scarf / gloves, footwear, rain / sun gear — gated on the outfit
 * display model), and add a "user-defined" path with an explicit translation
 * hook for items outside the catalog.
 *
 * TODO(rules-in-layers): companion to [ClothesFormat.LAYER_COUNT] — let the
 * user *author* rules in layer-count terms too ("below 12°C → 3 layers")
 * instead of always picking a specific garment. Sugar over the existing
 * garment-keyed path: each layer-count target maps to a representative
 * [Garment] of that [Garment.layerCount] under the hood (e.g. 2 → SWEATER,
 * 3 → JACKET, 4 → PUFFER), so the rule engine, outfit card, and item
 * persistence stay unchanged. The editor would gain a "type" toggle
 * (specific garment vs. layer count) and the rationale dialog needs a
 * matching phrasing.
 */
data class ClothesRule(
    val item: Garment,
    val condition: Condition,
) {
    /**
     * Whether the rule fires on [forecast]. Rain gear answers to the chance of
     * rain alone, so snow at 80% beside drizzle at 10% doesn't call for the rain
     * jacket; anything else keyed on the chance of precipitation counts both.
     */
    fun appliesTo(forecast: DailyForecast): Boolean =
        if (item.isRainGear && condition is PrecipitationProbabilityAbove) {
            forecast.rainProbabilityMaxPct() >= condition.percent
        } else {
            condition.matches(forecast)
        }

    sealed interface Condition {
        fun matches(forecast: DailyForecast): Boolean
    }

    /**
     * Below-threshold temperature condition. [value] is denominated in [unit] —
     * the rule remembers what the user typed so a 65°F threshold stays exactly
     * 65°F across °C↔°F switches in Region settings (no integer round-trip drift).
     * [unit] defaults to [TemperatureUnit.CELSIUS] so legacy on-disk rules
     * (written before the unit field existed) and existing call sites keep
     * working unchanged.
     */
    data class TemperatureBelow(
        val value: Double,
        val unit: TemperatureUnit = TemperatureUnit.CELSIUS,
    ) : Condition {
        override fun matches(forecast: DailyForecast) =
            forecast.feelsLikeMinC < value.fromUnit(unit)
    }

    /** Above-threshold temperature condition. See [TemperatureBelow] for the [unit] semantics. */
    data class TemperatureAbove(
        val value: Double,
        val unit: TemperatureUnit = TemperatureUnit.CELSIUS,
    ) : Condition {
        override fun matches(forecast: DailyForecast) =
            forecast.feelsLikeMaxC > value.fromUnit(unit)
    }

    /**
     * Fires when the day's blended-consensus chance of rain
     * ([DailyForecast.precipitationProbabilityMaxPct]) is at least [percent]. The
     * comparison is inclusive (≥) so the boundary lines up exactly with the
     * prose's chance-of-rain bar ([PrecipProbability.POSSIBLE_THRESHOLD], 10%) and
     * the conditions strip — a forecast sitting right on the gate fires the
     * umbrella the same moment the prose says "chance of rain" and the strip shows
     * a droplet. (So a `> N` reading of "above" is really "at or above N".)
     */
    data class PrecipitationProbabilityAbove(val percent: Double) : Condition {
        override fun matches(forecast: DailyForecast) = forecast.precipitationProbabilityMaxPct >= percent
    }

    /**
     * The snow counterpart of [PrecipitationProbabilityAbove]: fires when the
     * day's chance of precipitation is at least [percent] *and* that
     * precipitation is snow. Open-Meteo's probability of precipitation already
     * covers snow, so the day's weather code ([WeatherCondition.SNOW], via
     * [isFrozenPrecipitation]) is what makes it a chance of snow. It uses the
     * same inclusive ≥ bar, so it fires on exactly the days the snow gate in
     * [app.clothescast.core.domain.usecase.EvaluateClothesRules] suppresses the
     * rain gear — the beanie stands in for the umbrella on a snowy day.
     */
    data class SnowProbabilityAbove(val percent: Double) : Condition {
        override fun matches(forecast: DailyForecast) =
            forecast.snowProbabilityMaxPct()?.let { it >= percent } == true
    }

    companion object {
        // Item keys are en-US-flavoured ("sweater", not "jumper") so they
        // align with the `today_outfit_top_*` labels in values/strings.xml.
        // Per-language phrasers translate at format time
        // (e.g. GermanClothesPhraser maps "sweater" → "Pullover").
        // Both rain-gear defaults key off the single blended-consensus chance of
        // rain ([DailyForecast.precipitationProbabilityMaxPct]):
        //  - Umbrella (carried): ≥ 10% — the chance-of-rain bar. Folded into the
        //    insight's rain clause ("Tonight, rain, bring an umbrella.").
        //  - Rain jacket (outer shell): ≥ 50% — the confident-rain bar. A heavier
        //    bar than the umbrella; you reach for a jacket when rain is likely.
        // Snow never fires either rule: the rule engine's snow gate
        // ([EvaluateClothesRules], via [isFrozenPrecipitation]) suppresses rain
        // gear on snow days even when snow clears the probability gate. Like every
        // default both are editable — the user can retune the percent or delete
        // the rule from the clothes-rule editor.
        // The beanie is the snow counterpart of the umbrella: it keys off the
        // same blended chance of precipitation at the same ≥ 10% bar, but only
        // when that precipitation is snow ([SnowProbabilityAbove]) — so it fires
        // on exactly the days the snow gate drops the umbrella / rain jacket. It
        // is worn warmth gear, not rain gear, so the snow gate leaves it alone.
        // TODO(rain-accessory-variants): broaden the rain-gear rules further
        //  (hood, rain boots, …) once the resource strings and per-locale
        //  phrasers cover them.
        val DEFAULTS: List<ClothesRule> = listOf(
            ClothesRule(Garment.SWEATER, TemperatureBelow(16.0)),
            ClothesRule(Garment.JACKET, TemperatureBelow(10.0)),
            ClothesRule(Garment.COAT, TemperatureBelow(4.0)),
            ClothesRule(Garment.GLOVES, TemperatureBelow(4.0)),
            ClothesRule(Garment.SHORTS, TemperatureAbove(23.0)),
            ClothesRule(Garment.UMBRELLA, PrecipitationProbabilityAbove(10.0)),
            ClothesRule(Garment.RAIN_JACKET, PrecipitationProbabilityAbove(50.0)),
            ClothesRule(Garment.BEANIE, SnowProbabilityAbove(10.0)),
        )

        /** Sanity bounds in °C for the rationale dialog's `+1°` / `−1°` taps. Wide enough
         * that no realistic weather rule ever touches them; narrow enough that a runaway
         * tap can't stamp a billion degrees into preferences. The Settings clothes-rule
         * editor doesn't enforce these — typing 100°C by hand is still allowed — they
         * exist only to bound the inline-nudge path. */
        const val THRESHOLD_MIN_C: Double = -20.0
        const val THRESHOLD_MAX_C: Double = 40.0
    }
}

/**
 * The Celsius-equivalent threshold of a temperature-keyed rule, regardless of
 * which unit the user typed it in. Returns `null` for the precip-keyed
 * [ClothesRule.PrecipitationProbabilityAbove] / [ClothesRule.SnowProbabilityAbove],
 * which carry no temperature.
 */
fun ClothesRule.thresholdC(): Double? = when (val c = condition) {
    is ClothesRule.TemperatureBelow -> c.value.fromUnit(c.unit)
    is ClothesRule.TemperatureAbove -> c.value.fromUnit(c.unit)
    // Precip-keyed conditions carry no temperature; the rationale / fallback-range
    // callers drop them (a rain probability rule has no °C cutoff to show).
    is ClothesRule.PrecipitationProbabilityAbove -> null
    is ClothesRule.SnowProbabilityAbove -> null
}

