package app.clothescast.alarm

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import androidx.core.content.getSystemService
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.ListenableWorker.Result
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import app.clothescast.ClothesCastApplication
import app.clothescast.core.domain.model.DailyForecast
import app.clothescast.core.domain.model.DeliveryMode
import app.clothescast.core.domain.model.ForecastPeriod
import app.clothescast.core.domain.model.ForecastSnapshot
import app.clothescast.core.domain.model.HourlyForecast
import app.clothescast.core.domain.model.Location
import app.clothescast.core.domain.model.WeatherCondition
import app.clothescast.core.domain.repository.ForecastBundle
import app.clothescast.data.InsightCache
import app.clothescast.work.FetchAndNotifyWorker
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.Executor

/**
 * A scheduled forecast that comes due during a call waits for the call to end:
 * the worker hands what it owes to a recheck alarm, and the alarm delivers it.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33])
class HeldDeliveryTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val app = context as ClothesCastApplication
    private val audioManager: AudioManager = context.getSystemService()!!
    private val alarmManager: AlarmManager = context.getSystemService()!!
    private val notifications: NotificationManager = context.getSystemService()!!
    private val today: LocalDate = LocalDate.now()

    @Before
    fun setUp() {
        awaitInitialScheduling()
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        // Never runs what's enqueued: each test runs the worker itself.
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().setExecutor(Executor { }).setTaskExecutor(Executor { it.run() }).build(),
        )
        runBlocking {
            // Equal times leave the evening window empty, so it's always daytime.
            app.settingsRepository.setSchedule(LocalTime.MIDNIGHT, DayOfWeek.entries.toSet())
            app.settingsRepository.setTonightSchedule(LocalTime.MIDNIGHT, DayOfWeek.entries.toSet())
            app.settingsRepository.setDailyEnabled(true)
            app.settingsRepository.setDeliveryMode(DeliveryMode.NOTIFICATION_ONLY)
            app.settingsRepository.setUseDeviceLocation(false)
            app.settingsRepository.setLocation(LONDON)
            app.insightCache.store(InsightCache.Slot.THIS_PERIOD, snapshot())
        }
        awaitScheduleObserver()
        HeldDeliveryScheduler.cancel(context)
        notifications.cancelAll()
    }

    @After
    fun tearDown() {
        audioManager.mode = AudioManager.MODE_NORMAL
        HeldDeliveryScheduler.cancel(context)
        notifications.cancelAll()
        runBlocking {
            app.settingsRepository.setDailyEnabled(false)
            app.settingsRepository.clearLocation()
            app.insightCache.clear()
        }
    }

    @Test
    fun `without a call the scheduled forecast is delivered straight away`() {
        runScheduled()

        forecastPosted() shouldBe true
        heldAlarm() shouldBe null
    }

    @Test
    fun `a call holds the notification back and arms a recheck`() {
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION

        runScheduled()

        forecastPosted() shouldBe false
        heldAlarm() shouldBe HeldDelivery(ForecastPeriod.TODAY, today.toString(), notification = true)
    }

    @Test
    fun `a call holds speech back too`() {
        runBlocking { app.settingsRepository.setDeliveryMode(DeliveryMode.NOTIFICATION_AND_TTS) }
        audioManager.mode = AudioManager.MODE_IN_CALL

        runScheduled()

        heldAlarm() shouldBe
            HeldDelivery(ForecastPeriod.TODAY, today.toString(), notification = true, speech = true)
    }

    @Test
    fun `the recheck keeps waiting while the call goes on`() {
        audioManager.mode = AudioManager.MODE_IN_CALL

        fireHeldAlarm(HELD)

        heldAlarm() shouldBe HELD
        heldWorkers() shouldBe 0
    }

    @Test
    fun `the recheck hands the forecast to a worker once the call ends`() {
        fireHeldAlarm(HELD)

        heldAlarm() shouldBe null
        heldWorkers() shouldBe 1
    }

    @Test
    fun `the recheck drops a forecast from another day`() {
        audioManager.mode = AudioManager.MODE_IN_CALL

        fireHeldAlarm(HELD.copy(forDate = today.minusDays(1).toString()))

        heldAlarm() shouldBe null
        heldWorkers() shouldBe 0
    }

    @Test
    fun `the held run posts the notification it owed`() {
        run(FetchAndNotifyWorker.KEY_HELD to HELD.encode())

        forecastPosted() shouldBe true
        heldAlarm() shouldBe null
    }

    @Test
    fun `the held run doesn't repeat a notification already posted`() {
        run(FetchAndNotifyWorker.KEY_HELD to HELD.copy(notification = false, cast = true).encode())

        forecastPosted() shouldBe false
    }

    @Test
    fun `an evening forecast stays current past midnight but not into the morning`() {
        val prefs = runBlocking {
            app.settingsRepository.setSchedule(LocalTime.of(7, 0), DayOfWeek.entries.toSet())
            app.settingsRepository.setTonightSchedule(LocalTime.of(19, 0), DayOfWeek.entries.toSet())
            app.settingsRepository.setTonightEnabled(true)
            app.settingsRepository.preferences.first()
        }
        runBlocking { app.settingsRepository.setTonightEnabled(false) }
        val evening = LocalDate.of(2026, 12, 30)
        val held = HeldDelivery(ForecastPeriod.TONIGHT, evening.toString(), notification = true)
        fun currentAt(date: LocalDate, hour: Int) = held.isCurrent(prefs, LocalDateTime.of(date, LocalTime.of(hour, 0)))

        currentAt(evening, 20) shouldBe true
        currentAt(evening.plusDays(1), 1) shouldBe true
        currentAt(evening.plusDays(1), 8) shouldBe false
        currentAt(evening.plusDays(1), 20) shouldBe false
        held.isCurrent(prefs.copy(tonightEnabled = false), evening.atTime(20, 0)) shouldBe false
    }

    private fun runScheduled() = run(FetchAndNotifyWorker.KEY_PERIOD to ForecastPeriod.TODAY.name)

    private fun run(vararg input: Pair<String, Any?>) {
        val worker = TestListenableWorkerBuilder<FetchAndNotifyWorker>(context)
            .setInputData(workDataOf(*input))
            .build()
        runBlocking { worker.doWork() }.shouldBeInstanceOf<Result.Success>()
    }

    private fun fireHeldAlarm(held: HeldDelivery) {
        AlarmReceiver().onReceive(
            context,
            Intent(AlarmReceiver.ACTION_DELIVER_HELD)
                .putExtra(HeldDeliveryScheduler.EXTRA_HELD, held.encode()),
        )
        awaitBroadcasts()
    }

    private fun forecastPosted(): Boolean = notifications.activeNotifications.any { it.id == 1001 }

    private fun heldWorkers(): Int = WorkManager.getInstance(context)
        .getWorkInfosForUniqueWork(FetchAndNotifyWorker.UNIQUE_WORK_NAME).get()
        .count { !it.state.isFinished }

    private fun heldAlarm(): HeldDelivery? = shadowOf(alarmManager).scheduledAlarms
        .mapNotNull { it.operation?.let { op -> shadowOf(op).savedIntent } }
        .firstOrNull { it.action == AlarmReceiver.ACTION_DELIVER_HELD }
        ?.let { HeldDelivery.decode(it.getStringExtra(HeldDeliveryScheduler.EXTRA_HELD)) }

    private fun snapshot(): ForecastSnapshot {
        val daily = DailyForecast(
            date = today,
            temperatureMinC = 10.0,
            temperatureMaxC = 18.0,
            feelsLikeMinC = 9.0,
            feelsLikeMaxC = 17.0,
            precipitationProbabilityMaxPct = 0.0,
            precipitationMmTotal = 0.0,
            condition = WeatherCondition.CLEAR,
            hourly = (0..23).map {
                HourlyForecast(
                    time = LocalTime.of(it, 0),
                    temperatureC = 15.0,
                    feelsLikeC = 14.0,
                    precipitationProbabilityPct = 0.0,
                    condition = WeatherCondition.CLEAR,
                )
            },
        )
        return ForecastSnapshot(
            bundle = ForecastBundle(
                today = daily,
                yesterday = daily.copy(date = today.minusDays(1)),
                forecastZone = ZoneId.systemDefault(),
            ),
            events = emptyList(),
            location = LONDON,
            period = ForecastPeriod.TODAY,
            generatedAt = Instant.now(),
        )
    }

    private companion object {
        val LONDON = Location(latitude = 51.5, longitude = -0.12, displayName = "London")
        val HELD = HeldDelivery(ForecastPeriod.TODAY, LocalDate.now().toString(), notification = true)
    }
}
