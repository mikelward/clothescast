package app.clothescast.tts

import android.content.Context
import android.media.AudioManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The spoken forecast never plays over a call. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33])
class SpeechDuringCallTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val audioManager = context.getSystemService(AudioManager::class.java)

    @After
    fun hangUp() {
        audioManager.mode = AudioManager.MODE_NORMAL
    }

    @Test
    fun `speaks when there is no call`() = runTest {
        var spoke = false
        withSpeechAudioFocus(context, waitForCall = false) { spoke = true } shouldBe true
        spoke shouldBe true
    }

    @Test
    fun `phone calls, internet calls and ringing all hold speech back`() = runTest {
        for (mode in listOf(
            AudioManager.MODE_IN_CALL,
            AudioManager.MODE_IN_COMMUNICATION,
            AudioManager.MODE_RINGTONE,
        )) {
            audioManager.mode = mode
            var spoke = false
            withSpeechAudioFocus(context, waitForCall = false) { spoke = true } shouldBe false
            spoke shouldBe false
        }
    }

    @Test
    fun `gives up rather than speaking over a call that outlasts the wait`() = runTest {
        audioManager.mode = AudioManager.MODE_IN_CALL
        var spoke = false
        withSpeechAudioFocus(context, waitForCall = true) { spoke = true } shouldBe false
        spoke shouldBe false
    }

    @Test
    fun `a call that starts part-way through stops the speech`(): Unit = runBlocking {
        val started = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        launch {
            started.await()
            audioManager.mode = AudioManager.MODE_IN_CALL
        }
        withSpeechAudioFocus(context, waitForCall = false) {
            started.complete(Unit)
            try {
                awaitCancellation()
            } finally {
                stopped.complete(Unit)
            }
        } shouldBe false
        stopped.isCompleted shouldBe true
    }

    @Test
    fun `a speech failure still reaches the caller`() {
        shouldThrow<IllegalStateException> {
            runBlocking { withSpeechAudioFocus(context) { error("engine broke") } }
        }
    }
}
