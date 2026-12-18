package app.clothescast.ui.nav

import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.width
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.kotest.matchers.floats.shouldBeGreaterThan
import io.kotest.matchers.floats.shouldBeLessThan
import io.kotest.matchers.shouldBe
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A back swipe draws the same close as the back button (`NavTransitions`):
 * mid-swipe, the page being left has slid a little toward the end at full
 * size, and the one it returns to is already on screen beneath it.
 *
 * Driven through the activity's real `OnBackPressedDispatcher`, which is what
 * the platform feeds a predictive-back gesture into, so the NavHost's own
 * handler seeks its transition exactly as it does on a device. Robolectric
 * can't show what the swipe looks like; a device check owns that.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33])
class PredictiveBackTransitionTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var nav: NavHostController

    private fun setUp() {
        composeRule.setContent {
            nav = rememberNavController()
            NavHost(
                navController = nav,
                startDestination = SettingsRootDest,
                enterTransition = NavTransitions.enter,
                exitTransition = NavTransitions.exit,
                popEnterTransition = NavTransitions.popEnter,
                popExitTransition = NavTransitions.popExit,
                predictivePopEnterTransition = NavTransitions.predictivePopEnter,
                predictivePopExitTransition = NavTransitions.predictivePopExit,
            ) {
                composable<SettingsRootDest> { Box(Modifier.fillMaxSize().testTag(ROOT)) }
                composable<DisplayDest> { Box(Modifier.fillMaxSize().testTag(SUB)) }
            }
        }
        composeRule.runOnUiThread { nav.navigate(DisplayDest) }
        composeRule.waitForIdle()
    }

    private val dispatcher get() = composeRule.activity.onBackPressedDispatcher

    private fun swipe(progress: Float, edge: Int = BackEventCompat.EDGE_LEFT) =
        BackEventCompat(touchX = 0f, touchY = 0f, progress = progress, swipeEdge = edge)

    private fun subWidth() = composeRule.onNodeWithTag(SUB).getBoundsInRoot().width.value

    private fun subLeft() = composeRule.onNodeWithTag(SUB).getBoundsInRoot().left.value

    @Test
    fun `mid-swipe the page slides a little at full size and the one beneath shows`() {
        setUp()
        val full = subWidth()

        composeRule.runOnUiThread {
            dispatcher.dispatchOnBackStarted(swipe(0f))
            dispatcher.dispatchOnBackProgressed(swipe(0.4f))
        }
        composeRule.waitForIdle()

        // Not shrunk, and moved toward the end by no more than the short slide.
        subWidth() shouldBe full
        subLeft() shouldBeGreaterThan 0f
        subLeft() shouldBeLessThan full / PAGE_SLIDE_PARTS + 1f
        // The page being returned to is already there.
        composeRule.onNodeWithTag(ROOT).assertExists()
    }

    @Test
    fun `a canceled swipe puts the page back as it was`() {
        setUp()
        val full = subWidth()

        composeRule.runOnUiThread {
            dispatcher.dispatchOnBackStarted(swipe(0f))
            dispatcher.dispatchOnBackProgressed(swipe(0.4f))
        }
        composeRule.waitForIdle()
        composeRule.runOnUiThread { dispatcher.dispatchOnBackCancelled() }
        composeRule.waitForIdle()

        subWidth() shouldBe full
        composeRule.onNodeWithTag(ROOT).assertDoesNotExist()
    }

    @Test
    fun `a committed swipe goes back`() {
        setUp()

        composeRule.runOnUiThread {
            dispatcher.dispatchOnBackStarted(swipe(0f, BackEventCompat.EDGE_RIGHT))
            dispatcher.dispatchOnBackProgressed(swipe(0.4f, BackEventCompat.EDGE_RIGHT))
            dispatcher.onBackPressed()
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(SUB).assertDoesNotExist()
        composeRule.onNodeWithTag(ROOT).assertExists()
    }

    @Test
    fun `the back button closes the page in the short slide, not the 700 ms default`() {
        setUp()
        composeRule.mainClock.autoAdvance = false

        composeRule.runOnUiThread { nav.popBackStack() }
        composeRule.mainClock.advanceTimeByFrame()
        // Mid-close both pages are on screen.
        composeRule.mainClock.advanceTimeBy(PAGE_CLOSE_MILLIS / 2L)
        composeRule.onNodeWithTag(SUB).assertExists()
        composeRule.onNodeWithTag(ROOT).assertExists()

        // A few frames' slack for the clock's frame rounding.
        composeRule.mainClock.advanceTimeBy(PAGE_CLOSE_MILLIS / 2L + 100L)
        composeRule.onNodeWithTag(SUB).assertDoesNotExist()
        composeRule.onNodeWithTag(ROOT).assertExists()
    }

    private companion object {
        const val ROOT = "root"
        const val SUB = "sub"
    }
}
