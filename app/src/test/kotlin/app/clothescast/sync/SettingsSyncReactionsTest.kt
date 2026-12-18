package app.clothescast.sync

import app.clothescast.core.domain.model.DeliveryMode
import app.clothescast.core.domain.model.Region
import app.clothescast.core.domain.model.Schedule
import app.clothescast.core.domain.model.TemperatureUnit
import app.clothescast.core.domain.model.UserPreferences
import app.clothescast.core.domain.model.WindSpeedUnit
import io.kotest.matchers.shouldBe
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

/** What Settings does beside saving, done when a sync takes a change in from another device. */
class SettingsSyncReactionsTest {
    private val prefs = UserPreferences(
        schedule = Schedule(time = LocalTime.of(7, 0), days = Schedule.EVERY_DAY, zoneId = ZoneId.of("UTC")),
        deliveryMode = DeliveryMode.NOTIFICATION_AND_TTS,
        temperatureUnit = TemperatureUnit.CELSIUS,
        windSpeedUnit = WindSpeedUnit.KMH,
        clothesRules = emptyList(),
    )

    private val alerts = mutableListOf<Boolean>()
    private val regions = mutableListOf<Region>()

    private suspend fun react(before: UserPreferences, after: UserPreferences) =
        SettingsSync.reactToTakenIn(before, after, alertsChanged = { alerts += it }, regionChanged = { regions += it })

    @Test
    fun `alerts turned on elsewhere start the check here, and turned off stop it`() = runTest {
        react(prefs.copy(weatherAlerts = false), prefs.copy(weatherAlerts = true))
        react(prefs.copy(weatherAlerts = true), prefs.copy(weatherAlerts = false))
        alerts shouldBe listOf(true, false)
        regions shouldBe emptyList()
    }

    @Test
    fun `a region changed elsewhere applies its locale here`() = runTest {
        react(prefs.copy(region = Region.SYSTEM), prefs.copy(region = Region.EN_GB))
        regions shouldBe listOf(Region.EN_GB)
        alerts shouldBe emptyList()
    }

    @Test
    fun `nothing else changed does nothing`() = runTest {
        react(prefs, prefs.copy(temperatureUnit = TemperatureUnit.FAHRENHEIT))
        alerts shouldBe emptyList()
        regions shouldBe emptyList()
    }
}
