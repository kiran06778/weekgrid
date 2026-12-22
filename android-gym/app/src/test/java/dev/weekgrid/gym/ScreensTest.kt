package dev.weekgrid.gym

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ScreensTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun shot(name: String) { rule.waitForIdle(); rule.onRoot().captureRoboImage("build/shots/$name.png") }

    @Test fun walkThrough() {
        shot("1-today")
        rule.onAllNodesWithText("Start workout").onFirst().performClick()
        rule.mainClock.advanceTimeBy(800)
        shot("2-workout")
        rule.onAllNodesWithText("8").onFirst().performClick()  // reps for set 1
        rule.mainClock.advanceTimeBy(800)
        shot("3-after-set")
        // First Back dismisses the full-screen Rest dial; second Back returns from WorkoutScreen to Today
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        rule.mainClock.advanceTimeBy(400)
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        rule.mainClock.advanceTimeBy(800)
        rule.onNodeWithText("History").performClick()
        rule.mainClock.advanceTimeBy(600)
        shot("4-history")
        rule.onNodeWithText("Settings").performClick()
        rule.mainClock.advanceTimeBy(600)
        shot("5-settings")
    }

    @Test fun circularDialWarmupSessionRestAndCardio() {
        rule.runOnUiThread {
            App.store.stopRest()
            App.store.stopWarmup()
            App.store.cancelHold()
            App.store.setRun(null)
            App.store.update { App.store.seedState() }
        }
        rule.waitForIdle()

        // Open today's workout and press "Start session" -> 5:00 Warmup circular dial
        rule.onAllNodesWithText("Start workout").onFirst().performClick()
        rule.mainClock.advanceTimeBy(600)
        rule.onNodeWithText("Start session").performClick()
        rule.mainClock.advanceTimeBy(400)
        rule.onNodeWithText("WARMUP").assertIsDisplayed()
        rule.onNodeWithText("Warmup").assertIsDisplayed()
        shot("6-warmup-dial")

        // Minimize via ✕ -> pill appears -> tap pill -> skip warmup
        rule.onNodeWithText("✕").performClick()
        rule.mainClock.advanceTimeBy(400)
        rule.onNodeWithText("Warmup · Full screen ↗").assertIsDisplayed()
        rule.onNodeWithText("Warmup · Full screen ↗").performClick()
        rule.mainClock.advanceTimeBy(400)
        rule.onNodeWithText("Skip warmup").performClick()
        rule.mainClock.advanceTimeBy(400)

        // Tap workout session clock -> Workout time circular dial
        rule.onNodeWithText("in the gym ↗").performClick()
        rule.mainClock.advanceTimeBy(400)
        rule.onNodeWithText("WORKOUT TIME").assertIsDisplayed()
        shot("7-session-dial")
        rule.onNodeWithText("Back to sets").performClick()
        rule.mainClock.advanceTimeBy(400)

        // Log set 1 of Flat barbell bench -> Rest circular dial shows Flat barbell bench
        rule.onAllNodesWithText("8").onFirst().performClick()
        rule.mainClock.advanceTimeBy(400)
        rule.onNodeWithText("REST").assertIsDisplayed()
        assertEquals("Flat barbell bench", App.store.restLabel)
        assertEquals("Set 2 of 4", App.store.restSub)
        rule.onNodeWithText("Skip rest").performClick()
        rule.mainClock.advanceTimeBy(400)

        // Go back to Today and start Cardio -> Cardio circular dial shows machine name
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        rule.mainClock.advanceTimeBy(600)
        rule.onNodeWithText("CARDIO").performClick()
        rule.mainClock.advanceTimeBy(400)
        rule.onNodeWithText("Start").performClick()
        rule.mainClock.advanceTimeBy(400)
        assertNotNull(App.store.cardioRun)
        assertEquals("cardio", App.store.dialKind)
        shot("8-cardio-dial")
        rule.onNodeWithText("Discard").performClick()
        rule.mainClock.advanceTimeBy(400)
    }
}
