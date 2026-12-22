package app.clothescast.core.domain.model

import java.time.Clock
import java.time.Instant
import java.time.ZoneId

/**
 * The system clock in the zone the device is in now. [Clock.systemDefaultZone]
 * keeps the zone it was created in, so one held by a long-lived object goes on
 * giving the old zone's date after the user travels.
 */
object SystemZoneClock : Clock() {
    override fun getZone(): ZoneId = ZoneId.systemDefault()
    override fun withZone(zone: ZoneId): Clock = system(zone)
    override fun instant(): Instant = Instant.now()
    override fun millis(): Long = System.currentTimeMillis()
}
