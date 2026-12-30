package app.clothescast.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.content.getSystemService
import app.clothescast.core.domain.model.ForecastPeriod
import app.clothescast.core.domain.model.UserPreferences
import app.clothescast.diag.DiagLog
import app.clothescast.work.FetchAndNotifyWorker
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * What a scheduled run still owes the user because they were on a call: the
 * forecast it was for ([period] and [forDate], the insight's own date) and
 * which destinations were held back. MQTT is never held, so it's never owed.
 *
 * Travels as one JSON string, on the recheck alarm and then on the worker that
 * delivers it.
 */
@Serializable
internal data class HeldDelivery(
    val period: ForecastPeriod,
    val forDate: String,
    val notification: Boolean = false,
    val cast: Boolean = false,
    val speech: Boolean = false,
    /** The original alarm's timestamps, so the delay we report includes the call. */
    val alarmScheduledAtMs: Long = 0L,
    val alarmFiredAtMs: Long = 0L,
) {
    val isEmpty: Boolean get() = !notification && !cast && !speech

    fun encode(): String = Json.encodeToString(serializer(), this)

    /**
     * Whether this forecast is still the one to give the user at [now]: its
     * slot is still on and its window hasn't ended. A long call can outlast the
     * window, and this morning's forecast is wrong by the evening.
     */
    fun isCurrent(prefs: UserPreferences, now: LocalDateTime): Boolean {
        val enabled = when (period) {
            ForecastPeriod.TODAY -> prefs.dailyEnabled
            ForecastPeriod.TONIGHT -> prefs.tonightEnabled
        }
        if (!enabled) return false
        val time = now.toLocalTime()
        if (FetchAndNotifyWorker.currentPeriodForSchedule(prefs, time) != period) return false
        val overnight = FetchAndNotifyWorker.currentWindowIsOvernight(prefs, period, time)
        val currentDate = if (overnight) now.toLocalDate().minusDays(1) else now.toLocalDate()
        return forDate == currentDate.toString()
    }

    companion object {
        fun of(
            period: ForecastPeriod,
            forDate: LocalDate,
            notification: Boolean,
            cast: Boolean,
            speech: Boolean,
            alarmScheduledAtMs: Long,
            alarmFiredAtMs: Long,
        ) = HeldDelivery(
            period, forDate.toString(), notification, cast, speech, alarmScheduledAtMs, alarmFiredAtMs,
        )

        fun decode(json: String?): HeldDelivery? {
            if (json == null) return null
            return runCatching { Json.decodeFromString(serializer(), json) }
                .onFailure { DiagLog.w(TAG, it, "Couldn't read the held forecast; dropping it.") }
                .getOrNull()
        }

        private const val TAG = "HeldDelivery"
    }
}

/**
 * Rechecks, once a minute, whether the call holding a forecast back has ended.
 *
 * An alarm rather than a worker that waits: WorkManager stops a run after about
 * ten minutes, and only an exact alarm lets the app start the foreground
 * service that speech needs from the background. There is one slot, because a
 * newer scheduled forecast replaces an older held one.
 */
internal object HeldDeliveryScheduler {
    fun arm(context: Context, held: HeldDelivery) {
        val alarmManager = context.getSystemService<AlarmManager>() ?: run {
            DiagLog.w(TAG, "AlarmManager unavailable; the held %s forecast won't be delivered", held.period)
            return
        }
        val triggerAtMs = System.currentTimeMillis() + RECHECK_MS
        val pendingIntent = pendingIntent(context, held)
        if (alarmManager.canScheduleExactAlarms()) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pendingIntent)
        } else {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pendingIntent)
        }
        DiagLog.i(
            TAG,
            "On a call; holding the %s forecast (notification=%s, cast=%s, speech=%s), rechecking in %sms",
            held.period, held.notification, held.cast, held.speech, RECHECK_MS,
        )
    }

    fun cancel(context: Context) {
        context.getSystemService<AlarmManager>()?.cancel(pendingIntent(context, held = null))
    }

    // PendingIntent equality ignores extras, so cancel() doesn't need them.
    internal fun pendingIntent(context: Context, held: HeldDelivery?): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            Intent(context, AlarmReceiver::class.java)
                .setAction(AlarmReceiver.ACTION_DELIVER_HELD)
                .putExtra(EXTRA_HELD, held?.encode()),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    const val EXTRA_HELD = "app.clothescast.alarm.HELD"
    private const val REQUEST_CODE = 0xADA5
    private const val RECHECK_MS = 60_000L
    private const val TAG = "HeldDelivery"
}
