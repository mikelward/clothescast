package app.clothescast.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import app.clothescast.diag.DiagLog
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Speaks via [block] while holding audio focus, and never during a call.
 *
 * A call holds speech back: with [waitForCall] we wait up to
 * [MAX_FOCUS_WAIT_MS] for it to end and then give up; without, we give up at
 * once, for a caller that delivers later by other means. A call that starts
 * part-way through stops the speech. Returns false when a call kept [block]
 * from running to its end.
 *
 * Focus, so the briefing doesn't talk over music or a podcast, is two-stage:
 * 1. Try `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK` first — polite. Other apps just
 *    drop their volume for the duration; nothing pauses. This is the path
 *    taken in the common case (no other holder of exclusive focus).
 * 2. If ducking is refused, retry with `AUDIOFOCUS_GAIN` (full focus,
 *    non-ducking — other media stops rather than just dimming) plus
 *    `setAcceptsDelayedFocusGain(true)`. The system queues us until the holder
 *    releases, then fires `AUDIOFOCUS_GAIN` on the listener — at which point we
 *    proceed. Only `AUDIOFOCUS_GAIN` supports delayed grant; ducking grants are
 *    immediate-or-fail.
 *
 * The delayed wait is bounded too, so another app holding focus doesn't keep a
 * [androidx.work.CoroutineWorker] open until WorkManager kills the whole job.
 * Past the cap we speak at full volume rather than silently swallowing the
 * briefing.
 */
internal suspend fun withSpeechAudioFocus(
    context: Context,
    waitForCall: Boolean = true,
    block: suspend () -> Unit,
): Boolean {
    val calls = PhoneCalls(context)
    if (calls.isActive()) {
        if (!waitForCall) return false
        DiagLog.i(TAG, "On a call; waiting up to %sms to speak.", MAX_FOCUS_WAIT_MS)
        if (!calls.awaitEnd(MAX_FOCUS_WAIT_MS)) {
            DiagLog.w(TAG, "Still on a call; not speaking.")
            return false
        }
    }
    return calls.runUntilCall { holdingAudioFocus(context, block) }
}

private suspend fun holdingAudioFocus(context: Context, block: suspend () -> Unit) {
    val am = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        ?: return block()

    // The listener Handler must be supplied explicitly: the no-arg
    // setOnAudioFocusChangeListener overload uses the calling thread's Looper,
    // and we're invoked from Dispatchers.IO / WorkManager — neither has one,
    // so Builder.build() would crash with "Can't create handler inside thread
    // that has not called Looper.prepare()". Pin the listener to the main
    // Looper, which is always available.
    val mainHandler = Handler(Looper.getMainLooper())
    val ducking = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(SPEECH_ATTRS)
        .setOnAudioFocusChangeListener({}, mainHandler)
        .build()
    if (am.requestAudioFocus(ducking) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
        return try {
            block()
        } finally {
            runCatching { am.abandonAudioFocusRequest(ducking) }
        }
    }

    // Ducking refused — another app holds AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE,
    // which is incompatible with our duck-alongside request. Retry with full
    // focus (AUDIOFOCUS_GAIN, the non-ducking gain) plus delayed-grant; the
    // system queues us until the holder releases. Past the cap we give up and
    // speak anyway — a stale briefing isn't worth waiting forever for. A call
    // starting meanwhile cancels us (see PhoneCalls.runUntilCall).
    val granted = CompletableDeferred<Boolean>()
    val listener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN ->
                if (!granted.isCompleted) granted.complete(true)
            AudioManager.AUDIOFOCUS_LOSS ->
                if (!granted.isCompleted) granted.complete(false)
        }
    }
    val fullFocus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(SPEECH_ATTRS)
        .setAcceptsDelayedFocusGain(true)
        .setOnAudioFocusChangeListener(listener, mainHandler)
        .build()
    when (am.requestAudioFocus(fullFocus)) {
        AudioManager.AUDIOFOCUS_REQUEST_GRANTED -> Unit
        AudioManager.AUDIOFOCUS_REQUEST_DELAYED -> {
            DiagLog.i(TAG, "Audio focus delayed; waiting up to %sms", MAX_FOCUS_WAIT_MS)
            // null = our own timeout fired (current holder still has focus
            // after the cap); false = the listener got an explicit
            // AUDIOFOCUS_LOSS while we were queued (some other system event
            // revoked our pending grant). Distinguish in the log so a stuck
            // holder vs. a system revocation is visible.
            when (withTimeoutOrNull(MAX_FOCUS_WAIT_MS) { granted.await() }) {
                true -> Unit
                false -> DiagLog.w(TAG, "Delayed audio focus explicitly lost while waiting; speaking anyway.")
                null -> DiagLog.w(TAG, "Timed out waiting for delayed audio focus; speaking anyway.")
            }
        }
        else -> DiagLog.w(TAG, "Audio focus refused outright; speaking anyway.")
    }
    return try {
        block()
    } finally {
        runCatching { am.abandonAudioFocusRequest(fullFocus) }
    }
}

// 5 minutes, for a call and for another app's focus alike. Catches typical
// short calls (under ~3 min) with margin while
// staying well inside WorkManager's ~10-minute soft job ceiling and well
// short of the point where the briefing is too stale to matter.
private const val MAX_FOCUS_WAIT_MS: Long = 5 * 60 * 1000L

private val SPEECH_ATTRS: AudioAttributes = AudioAttributes.Builder()
    .setUsage(AudioAttributes.USAGE_ASSISTANT)
    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
    .build()

private const val TAG = "SpeechAudioFocus"
