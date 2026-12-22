package app.clothescast.core.domain.model

import app.clothescast.core.domain.usecase.EvaluateClothesRules
import app.clothescast.core.domain.usecase.RenderInsightSummary
import app.clothescast.core.domain.usecase.slicedForToday
import app.clothescast.core.domain.usecase.slicedForTonight
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalTime

class PrecipConditionSelectionTest {

    private val renderSummary = RenderInsightSummary()
    private val evaluateClothes = EvaluateClothesRules()
    private val date = LocalDate.of(2026, 12, 19)

    private fun hour(
        h: Int,
        prob: Double,
        condition: WeatherCondition,
        feelsLikeC: Double = 8.0,
    ) = HourlyForecast(
        time = LocalTime.of(h, 0),
        temperatureC = feelsLikeC,
        feelsLikeC = feelsLikeC,
        precipitationProbabilityPct = prob,
        condition = condition,
    )

    private fun dayWith(hourly: List<HourlyForecast>, condition: WeatherCondition = WeatherCondition.CLOUDY) =
        DailyForecast(
            date = date,
            temperatureMinC = 4.0,
            temperatureMaxC = 10.0,
            feelsLikeMinC = 3.0,
            feelsLikeMaxC = 9.0,
            precipitationProbabilityMaxPct = hourly.maxOfOrNull { it.precipitationProbabilityPct } ?: 0.0,
            precipitationMmTotal = 2.0,
            condition = condition,
            hourly = hourly,
        )

    @Test
    fun likelyDrizzleAndPossibleThunderstorm_chainsLikelyPrimaryWithPossibleSecondary() {
        val today = dayWith(
            listOf(
                hour(9, 80.0, WeatherCondition.DRIZZLE),
                hour(15, 45.0, WeatherCondition.THUNDERSTORM),
            ),
        )
        val summary = renderSummary(today, today, emptyList(), emptyList())
        val precip = summary.precip!!

        assertEquals(WeatherCondition.DRIZZLE, precip.condition)
        assertEquals(PrecipLikelihood.LIKELY, precip.likelihood)
        assertEquals(LocalTime.of(9, 0), precip.time)
        assertEquals(WeatherCondition.THUNDERSTORM, precip.secondaryCondition)
        assertEquals(PrecipLikelihood.POSSIBLE, precip.secondaryLikelihood)
    }

    @Test
    fun likelySnowAndLikelyRain_ordersMoreSevereSnowFirstAndKeepsRainSecondary() {
        val today = dayWith(
            listOf(
                hour(8, 60.0, WeatherCondition.SNOW),
                hour(14, 70.0, WeatherCondition.RAIN),
            ),
        )
        val summary = renderSummary(today, today, emptyList(), emptyList())
        val precip = summary.precip!!

        assertEquals(WeatherCondition.SNOW, precip.condition)
        assertEquals(PrecipLikelihood.LIKELY, precip.likelihood)
        assertEquals(LocalTime.of(8, 0), precip.time)
        assertEquals(WeatherCondition.RAIN, precip.secondaryCondition)
        assertEquals(PrecipLikelihood.LIKELY, precip.secondaryLikelihood)
        assertTrue(precip.warrantsRainAccessory())
    }

    @Test
    fun likelyThunderstormAndLikelyRain_ordersThunderstormFirst() {
        val today = dayWith(
            listOf(
                hour(11, 80.0, WeatherCondition.RAIN),
                hour(15, 55.0, WeatherCondition.THUNDERSTORM),
            ),
        )
        val summary = renderSummary(today, today, emptyList(), emptyList())
        val precip = summary.precip!!

        assertEquals(WeatherCondition.THUNDERSTORM, precip.condition)
        assertEquals(PrecipLikelihood.LIKELY, precip.likelihood)
        assertEquals(WeatherCondition.RAIN, precip.secondaryCondition)
        assertEquals(PrecipLikelihood.LIKELY, precip.secondaryLikelihood)
    }

    @Test
    fun rainSubsumesDrizzleWhenAtLeastAsLikely_andLikelyDrizzleSubsumesPossibleRain() {
        val rainAndDrizzle = dayWith(
            listOf(
                hour(9, 60.0, WeatherCondition.DRIZZLE),
                hour(14, 80.0, WeatherCondition.RAIN),
            ),
        )
        val precip1 = renderSummary(rainAndDrizzle, rainAndDrizzle, emptyList(), emptyList()).precip!!
        assertEquals(WeatherCondition.RAIN, precip1.condition)
        assertNull(precip1.secondaryCondition)

        val likelyDrizzlePossibleRain = dayWith(
            listOf(
                hour(9, 80.0, WeatherCondition.DRIZZLE),
                hour(14, 30.0, WeatherCondition.RAIN),
            ),
        )
        val precip2 = renderSummary(likelyDrizzlePossibleRain, likelyDrizzlePossibleRain, emptyList(), emptyList()).precip!!
        assertEquals(WeatherCondition.DRIZZLE, precip2.condition)
        assertNull(precip2.secondaryCondition)
    }

    @Test
    fun twoPossibleConditions_ordersMoreSevereFirst() {
        val today = dayWith(
            listOf(
                hour(10, 40.0, WeatherCondition.DRIZZLE),
                hour(15, 35.0, WeatherCondition.THUNDERSTORM),
            ),
        )
        val precip = renderSummary(today, today, emptyList(), emptyList()).precip!!

        assertEquals(WeatherCondition.THUNDERSTORM, precip.condition)
        assertEquals(PrecipLikelihood.POSSIBLE, precip.likelihood)
        assertEquals(WeatherCondition.DRIZZLE, precip.secondaryCondition)
        assertEquals(PrecipLikelihood.POSSIBLE, precip.secondaryLikelihood)
    }

    @Test
    fun belowPossibleFloor_isIgnored() {
        val today = dayWith(
            listOf(
                hour(9, 80.0, WeatherCondition.DRIZZLE),
                hour(15, 5.0, WeatherCondition.THUNDERSTORM),
            ),
        )
        val precip = renderSummary(today, today, emptyList(), emptyList()).precip!!

        assertEquals(WeatherCondition.DRIZZLE, precip.condition)
        assertNull(precip.secondaryCondition)
    }

    @Test
    fun threeDistinctLikelyConditions_capsAtTwoMostSevere() {
        val today = dayWith(
            listOf(
                hour(8, 60.0, WeatherCondition.SNOW),
                hour(12, 70.0, WeatherCondition.RAIN),
                hour(16, 55.0, WeatherCondition.THUNDERSTORM),
            ),
        )
        val precip = renderSummary(today, today, emptyList(), emptyList()).precip!!

        assertEquals(WeatherCondition.THUNDERSTORM, precip.condition)
        assertEquals(WeatherCondition.SNOW, precip.secondaryCondition)
    }

    @Test
    fun mixedSnowAndRain_keepsUmbrellaAndRainJacket_whilePureSnowSuppressesThem() {
        val rules = listOf(
            ClothesRule(Garment.UMBRELLA, ClothesRule.PrecipitationProbabilityAbove(18.0)),
            ClothesRule(Garment.RAIN_JACKET, ClothesRule.PrecipitationProbabilityAbove(50.0)),
            ClothesRule(Garment.BEANIE, ClothesRule.SnowProbabilityAbove(10.0)),
        )

        val mixed = dayWith(
            listOf(
                hour(8, 60.0, WeatherCondition.SNOW, feelsLikeC = 1.0),
                hour(14, 70.0, WeatherCondition.RAIN, feelsLikeC = 4.0),
            ),
        ).slicedForToday(LocalTime.of(7, 0), LocalTime.of(19, 0))

        assertEquals(WeatherCondition.SNOW, mixed.condition)
        val mixedItems = evaluateClothes(mixed, rules).items
        assertTrue("umbrella" in mixedItems)
        assertTrue("rain-jacket" in mixedItems)
        assertTrue("beanie" in mixedItems)

        val mixedOutfit = OutfitSuggestion.fromForecast(mixed, rules)
        assertEquals(OutfitSuggestion.Carried.UMBRELLA, mixedOutfit.carried)
        assertEquals(OutfitSuggestion.Outer.RAIN_JACKET, mixedOutfit.outer)
        assertEquals(OutfitSuggestion.Head.BEANIE, mixedOutfit.head)

        val pureSnow = dayWith(
            listOf(
                hour(8, 60.0, WeatherCondition.SNOW, feelsLikeC = -1.0),
                hour(14, 70.0, WeatherCondition.SNOW, feelsLikeC = 0.0),
            ),
        ).slicedForToday(LocalTime.of(7, 0), LocalTime.of(19, 0))

        val snowItems = evaluateClothes(pureSnow, rules).items
        assertTrue("umbrella" !in snowItems)
        assertTrue("rain-jacket" !in snowItems)
        assertTrue("beanie" in snowItems)
    }

    @Test
    fun thunderstormAndSnow_preservesSnowRuleMatchingEvenWhenThunderstormIsPrimary() {
        val rules = listOf(
            ClothesRule(Garment.BEANIE, ClothesRule.SnowProbabilityAbove(10.0)),
            ClothesRule(Garment.UMBRELLA, ClothesRule.PrecipitationProbabilityAbove(18.0)),
        )
        val stormAndSnow = dayWith(
            listOf(
                hour(8, 90.0, WeatherCondition.SNOW, feelsLikeC = 0.0),
                hour(14, 55.0, WeatherCondition.THUNDERSTORM, feelsLikeC = 2.0),
            ),
        ).slicedForToday(LocalTime.of(7, 0), LocalTime.of(19, 0))

        assertEquals(WeatherCondition.THUNDERSTORM, stormAndSnow.condition)
        val items = evaluateClothes(stormAndSnow, rules).items
        assertTrue("beanie" in items)
        assertTrue("umbrella" in items)
    }

    @Test
    fun slicedForToday_preservesOriginalRainFallbackForUnknownHoursWhenSnowBecomesPrimary() {
        val rules = listOf(
            ClothesRule(Garment.UMBRELLA, ClothesRule.PrecipitationProbabilityAbove(18.0)),
            ClothesRule(Garment.RAIN_JACKET, ClothesRule.PrecipitationProbabilityAbove(50.0)),
        )
        val sliced = dayWith(
            hourly = listOf(
                hour(8, 55.0, WeatherCondition.SNOW, feelsLikeC = 1.0),
                hour(14, 90.0, WeatherCondition.UNKNOWN, feelsLikeC = 4.0),
            ),
            condition = WeatherCondition.RAIN,
        ).slicedForToday(LocalTime.of(7, 0), LocalTime.of(19, 0))

        assertEquals(WeatherCondition.SNOW, sliced.condition)
        val precip = renderSummary(sliced, sliced, emptyList(), emptyList()).precip!!
        assertEquals(WeatherCondition.SNOW, precip.condition)
        assertEquals(WeatherCondition.RAIN, precip.secondaryCondition)

        val items = evaluateClothes(sliced, rules).items
        assertTrue("umbrella" in items)
        assertTrue("rain-jacket" in items)
    }

    @Test
    fun zeroPercentSnowRule_doesNotMatchDryOrRainOnlyDay() {
        val rules = listOf(ClothesRule(Garment.BEANIE, ClothesRule.SnowProbabilityAbove(0.0)))
        val clearDay = dayWith(
            hourly = listOf(hour(12, 0.0, WeatherCondition.CLEAR)),
            condition = WeatherCondition.CLEAR,
        )
        val clearNoHourly = dayWith(hourly = emptyList(), condition = WeatherCondition.CLEAR)

        assertTrue("beanie" !in evaluateClothes(clearDay, rules).items)
        assertTrue("beanie" !in evaluateClothes(clearNoHourly, rules).items)
    }

    @Test
    fun slicedForToday_normalizesWetUnknownHourWhenDailyFallbackIsUnknown() {
        val rules = listOf(
            ClothesRule(Garment.UMBRELLA, ClothesRule.PrecipitationProbabilityAbove(18.0)),
            ClothesRule(Garment.RAIN_JACKET, ClothesRule.PrecipitationProbabilityAbove(50.0)),
        )
        val sliced = dayWith(
            hourly = listOf(
                hour(8, 55.0, WeatherCondition.SNOW, feelsLikeC = 1.0),
                hour(14, 90.0, WeatherCondition.UNKNOWN, feelsLikeC = 4.0),
            ),
            condition = WeatherCondition.UNKNOWN,
        ).slicedForToday(LocalTime.of(7, 0), LocalTime.of(19, 0))

        assertEquals(WeatherCondition.SNOW, sliced.condition)
        val precip = renderSummary(sliced, sliced, emptyList(), emptyList()).precip!!
        assertEquals(WeatherCondition.SNOW, precip.condition)
        assertEquals(WeatherCondition.RAIN, precip.secondaryCondition)

        val items = evaluateClothes(sliced, rules).items
        assertTrue("umbrella" in items)
        assertTrue("rain-jacket" in items)
    }

    @Test
    fun snowRule_goesByTheSameChanceOfSnowAsTheSummary() {
        val today = dayWith(
            listOf(
                hour(8, 20.0, WeatherCondition.SNOW, feelsLikeC = 0.0),
                hour(9, 80.0, WeatherCondition.CLOUDY, feelsLikeC = 0.0),
            ),
        ).slicedForToday(LocalTime.of(7, 0), LocalTime.of(19, 0))
        val rules = listOf(ClothesRule(Garment.BEANIE, ClothesRule.SnowProbabilityAbove(50.0)))

        val precip = renderSummary(today, today, emptyList(), emptyList()).precip!!
        assertEquals(WeatherCondition.SNOW, precip.condition)
        assertEquals(PrecipLikelihood.LIKELY, precip.likelihood)
        assertTrue("beanie" in evaluateClothes(today, rules).items)
    }

    @Test
    fun hourWithNoWeatherCodeBesideSnow_staysRainOnAnOvercastDay() {
        val today = dayWith(
            hourly = listOf(
                hour(8, 55.0, WeatherCondition.SNOW, feelsLikeC = 1.0),
                hour(14, 90.0, WeatherCondition.UNKNOWN, feelsLikeC = 4.0),
            ),
            condition = WeatherCondition.CLOUDY,
        )
        val windows = listOf(
            today.slicedForToday(LocalTime.of(7, 0), LocalTime.of(19, 0)),
            today.slicedForTonight(LocalTime.of(8, 0), LocalTime.of(7, 0), emptyList()),
        )
        for (window in windows) {
            val precip = renderSummary(window, window, emptyList(), emptyList()).precip!!
            assertEquals(WeatherCondition.SNOW, precip.condition)
            assertEquals(WeatherCondition.RAIN, precip.secondaryCondition)
            val items = evaluateClothes(window, ClothesRule.DEFAULTS).items
            assertTrue("umbrella" in items)
            assertTrue("rain-jacket" in items)
        }
    }

    @Test
    fun overcastHourBesideSnow_isAChanceOfSnow_notRain() {
        val today = dayWith(
            listOf(
                hour(8, 20.0, WeatherCondition.CLOUDY, feelsLikeC = 0.0),
                hour(9, 80.0, WeatherCondition.SNOW, feelsLikeC = -1.0),
            ),
        ).slicedForToday(LocalTime.of(7, 0), LocalTime.of(19, 0))

        val precip = renderSummary(today, today, emptyList(), emptyList()).precip!!
        assertEquals(WeatherCondition.SNOW, precip.condition)
        assertNull(precip.secondaryCondition)

        val items = evaluateClothes(today, ClothesRule.DEFAULTS).items
        assertTrue("umbrella" !in items)
        assertTrue("rain-jacket" !in items)
        assertTrue("beanie" in items)

        val outfit = OutfitSuggestion.fromForecast(today, ClothesRule.DEFAULTS)
        assertNull(outfit.carried)
        assertNull(outfit.outer)
    }

    @Test
    fun likelySnowWithPossibleDrizzle_bringsUmbrellaButNoRainJacket() {
        val today = dayWith(
            listOf(
                hour(9, 80.0, WeatherCondition.SNOW, feelsLikeC = -1.0),
                hour(16, 10.0, WeatherCondition.DRIZZLE, feelsLikeC = 3.0),
            ),
        ).slicedForToday(LocalTime.of(7, 0), LocalTime.of(19, 0))

        val items = evaluateClothes(today, ClothesRule.DEFAULTS).items
        assertTrue("umbrella" in items)
        assertTrue("rain-jacket" !in items)
        assertTrue("beanie" in items)
        assertNull(OutfitSuggestion.fromForecast(today, ClothesRule.DEFAULTS).outer)
    }
}
