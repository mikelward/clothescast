package app.clothescast.widget

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameSettlerTest {

    @Test
    fun staticSingleFrame_settlesAfterIdlePolls() {
        val settler = FrameSettler(requiredStableSamples = 2, requiredIdlePolls = 5)

        // Blank polls before any frame arrives never settle.
        repeat(10) { assertFalse(settler.onNoNewFrame()) }

        // A single non-blank frame doesn't settle immediately.
        assertFalse(settler.onFrame(hash = 42, isBlank = false))
        // Idle polls 1..4 keep waiting; poll 5 settles.
        repeat(4) { assertFalse(settler.onNoNewFrame()) }
        assertTrue(settler.onNoNewFrame())
    }

    @Test
    fun blankFrame_doesNotTriggerIdleSettle() {
        val settler = FrameSettler(requiredStableSamples = 2, requiredIdlePolls = 3)

        assertFalse(settler.onFrame(hash = 17, isBlank = true))
        repeat(10) { assertFalse(settler.onNoNewFrame()) }

        // Once a real frame draws, idle settling begins.
        assertFalse(settler.onFrame(hash = 99, isBlank = false))
        assertFalse(settler.onNoNewFrame())
        assertFalse(settler.onNoNewFrame())
        assertTrue(settler.onNoNewFrame())
    }

    @Test
    fun animatedFrames_resetIdleCounterAndSettleOnStableRepeats() {
        val settler = FrameSettler(requiredStableSamples = 2, requiredIdlePolls = 3)

        assertFalse(settler.onFrame(hash = 1, isBlank = false))
        assertFalse(settler.onNoNewFrame())
        assertFalse(settler.onNoNewFrame())
        // New frame arrives before idle threshold -> resets idle counter.
        assertFalse(settler.onFrame(hash = 2, isBlank = false))
        assertFalse(settler.onNoNewFrame())
        // Matching non-blank frame increments stable (1), second match settles (2).
        assertFalse(settler.onFrame(hash = 2, isBlank = false))
        assertTrue(settler.onFrame(hash = 2, isBlank = false))
    }

    @Test
    fun preReadyChromeFrame_doesNotSettleUntilModelReady() {
        val settler = FrameSettler(requiredStableSamples = 2, requiredIdlePolls = 3)

        // Card chrome paints before ChartModelTransaction finishes: non-blank,
        // repeated, and followed by idle polls — must NOT settle while isReady=false.
        assertFalse(settler.onFrame(hash = 77, isBlank = false, isReady = false))
        assertFalse(settler.onFrame(hash = 77, isBlank = false, isReady = false))
        assertFalse(settler.onFrame(hash = 77, isBlank = false, isReady = false))
        repeat(10) { assertFalse(settler.onNoNewFrame(isReady = false)) }

        // Even once isReady flips true, idle polls before the post-ready plot
        // frame paints must not settle on the stale pre-ready chrome.
        repeat(5) { assertFalse(settler.onNoNewFrame(isReady = true)) }

        // Once the plotted frame arrives with isReady=true, idle polls settle it.
        assertFalse(settler.onFrame(hash = 88, isBlank = false, isReady = true))
        assertFalse(settler.onNoNewFrame(isReady = true))
        assertFalse(settler.onNoNewFrame(isReady = true))
        assertTrue(settler.onNoNewFrame(isReady = true))
    }
}
