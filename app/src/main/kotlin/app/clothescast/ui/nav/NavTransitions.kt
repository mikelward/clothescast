package app.clothescast.ui.nav

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.navigation.NavBackStackEntry

/** How long a page takes to open over the one it was opened from. */
internal const val PAGE_OPEN_MILLIS = 250

/** How long it takes to close back to it: a little faster than opening. */
internal const val PAGE_CLOSE_MILLIS = 200

/** Both pages slide this fraction of the width: enough to show direction, not a full sweep. */
internal const val PAGE_SLIDE_PARTS = 8

/**
 * The transitions every destination uses, as in travelmo and stopdash: a page
 * opens with a short slide, an eighth of the width, as it fades in over the
 * one it was opened from, which slides and fades the other way; closing is
 * the reverse, a little faster.
 *
 * The library default is a 700 ms crossfade, which reads as waiting. A full-
 * width slide, with the predictive-back peek (shrink to 90%) for a swipe, was
 * two different motions, and the peeked page vanished in one frame when the
 * swipe committed (maintainer, 2026-12-18). Now a back swipe draws the same
 * close as the back button, following the finger. The fade does run while the
 * finger is down on a long drag; travelmo and stopdash accept that.
 *
 * Start/End (not Left/Right) so the motion mirrors in RTL locales (ar/fa/iw).
 */
internal object NavTransitions {
    val enter: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
        slideIntoContainer(SlideDirection.Start, tween(PAGE_OPEN_MILLIS)) { it / PAGE_SLIDE_PARTS } +
            fadeIn(tween(PAGE_OPEN_MILLIS))
    }
    val exit: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
        slideOutOfContainer(SlideDirection.Start, tween(PAGE_OPEN_MILLIS)) { it / PAGE_SLIDE_PARTS } +
            fadeOut(tween(PAGE_OPEN_MILLIS))
    }
    val popEnter: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
        slideIntoContainer(SlideDirection.End, tween(PAGE_CLOSE_MILLIS)) { it / PAGE_SLIDE_PARTS } +
            fadeIn(tween(PAGE_CLOSE_MILLIS))
    }
    val popExit: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
        slideOutOfContainer(SlideDirection.End, tween(PAGE_CLOSE_MILLIS)) { it / PAGE_SLIDE_PARTS } +
            fadeOut(tween(PAGE_CLOSE_MILLIS))
    }

    /** A back swipe draws the same close as the back button, as the finger moves. */
    val predictivePopEnter: AnimatedContentTransitionScope<NavBackStackEntry>.(Int) -> EnterTransition = {
        popEnter()
    }
    val predictivePopExit: AnimatedContentTransitionScope<NavBackStackEntry>.(Int) -> ExitTransition = {
        popExit()
    }
}
