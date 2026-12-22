package app.clothescast.core.domain.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.ZoneId
import java.util.TimeZone

class SystemZoneClockTest {

    @Test
    fun followsTheDeviceToANewTimeZone() {
        val home = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/London"))
            val clock = SystemZoneClock
            assertEquals(ZoneId.of("Europe/London"), clock.zone)
            TimeZone.setDefault(TimeZone.getTimeZone("Australia/Sydney"))
            assertEquals(ZoneId.of("Australia/Sydney"), clock.zone)
        } finally {
            TimeZone.setDefault(home)
        }
    }
}
