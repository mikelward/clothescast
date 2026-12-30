package app.clothescast.tts

import android.content.Context
import android.media.AudioManager
import app.clothescast.diag.DiagLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Whether the user is on a call, or one is ringing. Read from the device's
 * audio mode, which needs no permission and covers internet calls (WhatsApp,
 * Meet) as well as phone calls.
 */
internal class PhoneCalls(context: Context) {
    private val audioManager =
        context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    // Every mode but NORMAL is a call: ringing, screening, a carrier or
    // internet call, or one redirected to another device.
    fun isActive(): Boolean = audioManager != null && audioManager.mode != AudioManager.MODE_NORMAL

    /** [isActive], now and on every change. */
    private val active: Flow<Boolean> = callbackFlow {
        val listener = AudioManager.OnModeChangedListener { trySend(isActive()) }
        audioManager?.addOnModeChangedListener(Runnable::run, listener)
        // After the listener, so a change in between isn't missed.
        trySend(isActive())
        awaitClose { audioManager?.removeOnModeChangedListener(listener) }
    }.distinctUntilChanged()

    /** Waits up to [timeoutMs] for there to be no call; false if there still is one. */
    suspend fun awaitEnd(timeoutMs: Long): Boolean =
        withTimeoutOrNull(timeoutMs) { active.first { !it } } != null

    /** Runs [block], cancelling it if a call starts; false if one did. */
    suspend fun runUntilCall(block: suspend () -> Unit): Boolean = coroutineScope {
        var interrupted = false
        val work = async { block() }
        val watcher = launch {
            active.first { it }
            interrupted = true
            work.cancel()
        }
        try {
            work.await()
            true
        } catch (e: CancellationException) {
            // Only a call's own cancellation is ours to absorb.
            if (!interrupted) throw e
            DiagLog.i(TAG, "A call started; stopped speaking.")
            false
        } finally {
            watcher.cancel()
        }
    }

    private companion object {
        const val TAG = "PhoneCalls"
    }
}
