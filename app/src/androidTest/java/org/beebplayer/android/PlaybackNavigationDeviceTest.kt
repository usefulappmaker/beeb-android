// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.content.Intent
import android.os.SystemClock
import android.util.Base64
import android.view.KeyEvent
import android.view.KeyEvent.*
import android.view.View
import android.view.ViewConfiguration
import android.widget.TextView
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

private val ins get() = InstrumentationRegistry.getInstrumentation()

private fun waitFor(description: String, timeout: Long = 8000, condition: () -> Boolean) {
    val deadline = SystemClock.uptimeMillis() + timeout
    do {
        var ready = false
        ins.runOnMainSync { ready = condition() }
        if (ready) return
        SystemClock.sleep(50)
    } while (SystemClock.uptimeMillis() < deadline)
    fail("Timed out waiting for $description")
}

private fun press(key: Int) {
    ins.sendKeyDownUpSync(key)
    ins.waitForIdleSync()
}

internal fun openQualityWithRemote(activity: PlaybackActivity, pauseBetweenKeys: Boolean = false): View {
    val controls = activity.debugControls()
    press(KEYCODE_DPAD_CENTER)
    waitFor("default Play/Pause focus") { controls.visible && controls.play.hasFocus() }
    press(KEYCODE_DPAD_UP)
    waitFor("programme details") { activity.currentFocus?.contentDescription?.startsWith("Programme details") == true }
    val details = checkNotNull(activity.currentFocus)
    // A deliberate pause between directions exceeds the ordinary 1.5 s fade.
    if (pauseBetweenKeys) SystemClock.sleep(2000)
    ins.runOnMainSync { assertSame(details, activity.currentFocus); assertTrue(controls.visible) }
    press(KEYCODE_DPAD_RIGHT)
    waitFor("quality focus") { controls.quality.hasFocus() }
    press(KEYCODE_DPAD_CENTER)
    waitFor("Received stream") { controls.debugDialogShowing() && !activity.hasWindowFocus() }
    return details
}

private fun holdMenu(cancel: Boolean = false) {
    val start = SystemClock.uptimeMillis()
    fun send(action: Int, repeat: Int, flags: Int = 0) {
        ins.sendKeySync(KeyEvent(start, SystemClock.uptimeMillis(), action, KEYCODE_MENU, repeat, 0, -1, 0, flags))
    }
    send(ACTION_DOWN, 0)
    if (!cancel) {
        SystemClock.sleep(ViewConfiguration.getLongPressTimeout() + 150L)
        send(ACTION_DOWN, 1, FLAG_LONG_PRESS)
        send(ACTION_DOWN, 2)
    }
    send(ACTION_UP, 0, if (cancel) FLAG_CANCELED else 0)
    ins.waitForIdleSync()
}

internal fun checkHlsStatistics(activity: PlaybackActivity) {
    holdMenu()
    waitFor("HLS playback statistics") {
        val text = activity.findViewById<TextView>(R.id.playback_statistics)?.text
        text != null && text.contains("HLS") && !text.contains("://") && !activity.debugControls().debugDialogShowing()
    }
}

@RunWith(AndroidJUnit4::class)
@OptIn(UnstableApi::class)
class PlaybackNavigationDeviceTest {
    private fun assertReceivedStreamTitle() {
        // The accessibility window can lag behind the dialogue's focus event.
        val automation = ins.uiAutomation
        val deadline = SystemClock.uptimeMillis() + 4000
        do {
            val root = automation.rootInActiveWindow
            if (root != null && root.findAccessibilityNodeInfosByText("Received stream").any { it.text.toString() == "Received stream" }) return
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        fail("Received stream title missing")
    }

    private fun withPlayer(test: (PlaybackActivity, NativePlayerExtras) -> Unit) {
        val intent = Intent(ins.targetContext, PlaybackActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("testNoPlayback", true).putExtra("title", "Test channel")
        val activity = ins.startActivitySync(intent) as PlaybackActivity
        try {
            val controls = activity.debugControls()
            // A minute of silent black H.264 video in the test APK. No BBC requests or saved history.
            val video = ins.context.assets.open("fixtures/black-screen-60s.mp4").use { Base64.encodeToString(it.readBytes(), Base64.NO_WRAP) }
            ins.runOnMainSync {
                val view = generateSequence(controls.play) { it.parent as? View }.filterIsInstance<PlayerView>().first()
                val player = checkNotNull(view.player)
                player.setMediaItem(MediaItem.fromUri("data:video/mp4;base64,$video"))
                player.prepare()
                player.play()
            }
            waitFor("local playback", 20000) {
                activity.hasWindowFocus() && activity.debugSnapshot().getBoolean("playing") && controls.quality.isShown
            }
            waitFor("normal auto-hide", 6000) { !activity.findViewById<View>(androidx.media3.ui.R.id.exo_controller).isShown }
            test(activity, controls)
        } catch (failure: AssertionError) {
            var state = ""
            ins.runOnMainSync { state = "Focus ${activity.currentFocus}, ${activity.debugSnapshot()}" }
            throw AssertionError("${failure.message}. $state", failure)
        } finally {
            ins.runOnMainSync { activity.finish() }
            waitFor("player teardown") { activity.isDestroyed }
        }
    }

    @Test fun remoteCanReachAndSelectBothHeaderControls() = withPlayer { activity, controls ->
        val details = openQualityWithRemote(activity, pauseBetweenKeys = true)
        assertReceivedStreamTitle()
        press(KEYCODE_BACK)
        waitFor("restored badge focus") { activity.hasWindowFocus() && controls.quality.hasFocus() }
        press(KEYCODE_DPAD_LEFT)
        waitFor("return to details") { activity.currentFocus === details }
        press(KEYCODE_DPAD_CENTER)
        waitFor("programme dialogue") { controls.debugDialogShowing() && !activity.hasWindowFocus() }
        press(KEYCODE_BACK)
        waitFor("restored details focus") { activity.hasWindowFocus() && activity.currentFocus === details }
        press(KEYCODE_DPAD_DOWN)
        waitFor("return to Play/Pause") { controls.play.hasFocus() }
        press(KEYCODE_DPAD_UP)
        press(KEYCODE_DPAD_RIGHT)
        waitFor("quality focus again") { controls.quality.hasFocus() }
        press(KEYCODE_DPAD_DOWN)
        waitFor("direct return to Play/Pause") { controls.play.hasFocus() }
        waitFor("auto-hide after navigation") { !controls.visible }
    }

    @Test fun menuOpensQualityAndBackDismissesInOrder() = withPlayer { activity, controls ->
        press(KEYCODE_MENU)
        waitFor("MENU dialogue") { controls.debugDialogShowing() && !activity.hasWindowFocus() }
        assertReceivedStreamTitle()
        press(KEYCODE_BACK)
        waitFor("visible transport") { activity.hasWindowFocus() && controls.visible && controls.play.hasFocus() }
        press(KEYCODE_BACK)
        waitFor("hidden transport") { !controls.visible && !activity.isFinishing }
        press(KEYCODE_BACK)
        waitFor("player exit") { activity.isFinishing }
    }

    @Test fun heldMenuTogglesOnceWithoutOpeningDialogueOrTakingFocus() = withPlayer { activity, controls ->
        fun panel(): TextView? = activity.findViewById(R.id.playback_statistics)
        ins.runOnMainSync { assertNull(panel()) }
        holdMenu(cancel = true)
        SystemClock.sleep(ViewConfiguration.getLongPressTimeout() + 100L)
        ins.runOnMainSync { assertNull(panel()); assertFalse(controls.debugDialogShowing()) }
        holdMenu()
        waitFor("video statistics") { panel()?.text?.contains("320 × 180") == true }
        lateinit var first: String
        ins.runOnMainSync {
            val view = checkNotNull(panel())
            first = view.text.toString()
            assertFalse(view.isFocusable || view.isClickable || controls.visible || controls.debugDialogShowing())
            assertFalse(first.contains("base64"))
            assertTrue(first.contains("AVC"))
        }
        waitFor("updated frame counters", 3500) { panel()?.text.toString().substringAfter("Frames") != first.substringAfter("Frames") }
        press(KEYCODE_DPAD_CENTER)
        waitFor("controls above overlay") { controls.visible && controls.play.hasFocus() && (panel()?.y ?: 0f) > controls.quality.height }
        press(KEYCODE_DPAD_UP)
        press(KEYCODE_DPAD_RIGHT)
        waitFor("badge focus with statistics") { controls.quality.hasFocus() }
        holdMenu()
        ins.runOnMainSync { assertNull(panel()); assertFalse(controls.debugDialogShowing()); assertTrue(controls.quality.hasFocus()) }
    }

    @Test fun receivedStreamCanShowAndHideStatisticsWithoutMenuShortcut() = withPlayer { activity, controls ->
        fun selectAction() {
            assertReceivedStreamTitle()
            press(KEYCODE_DPAD_DOWN)
            press(KEYCODE_DPAD_LEFT)
            press(KEYCODE_DPAD_CENTER)
            waitFor("dialogue dismissal") { activity.hasWindowFocus() && !controls.debugDialogShowing() }
        }
        openQualityWithRemote(activity)
        selectAction()
        waitFor("statistics and restored focus") { activity.findViewById<View>(R.id.playback_statistics) != null && controls.quality.hasFocus() }
        press(KEYCODE_BACK)
        waitFor("controls hidden, statistics visible") {
            !activity.findViewById<View>(androidx.media3.ui.R.id.exo_controller).isShown &&
                activity.findViewById<View>(R.id.playback_statistics)?.isShown == true
        }
        openQualityWithRemote(activity)
        selectAction()
        ins.runOnMainSync {
            assertNull(activity.findViewById<View>(R.id.playback_statistics))
            assertTrue(activity.debugSnapshot().getBoolean("playing"))
        }
    }

    @Test fun hiddenDirectionsSeekAndRestoreNormalAutoHide() = withPlayer { activity, controls ->
        press(KEYCODE_DPAD_RIGHT)
        waitFor("forward seek") { controls.visible && activity.debugSnapshot().getLong("positionMs") >= 10000 }
        waitFor("ordinary fade after seek", 3000) { !controls.visible }
        var before = 0L
        ins.runOnMainSync { before = activity.debugSnapshot().getLong("positionMs") }
        press(KEYCODE_DPAD_LEFT)
        waitFor("rewind") { controls.visible && activity.debugSnapshot().getLong("positionMs") <= before - 8000 }
    }

    @Test fun pausedNavigationPreservesTransportAndTimeline() = withPlayer { activity, controls ->
        press(KEYCODE_DPAD_CENTER)
        waitFor("Play/Pause") { controls.visible && controls.play.hasFocus() }
        press(KEYCODE_DPAD_CENTER)
        waitFor("pause") { !activity.debugSnapshot().getBoolean("playing") }
        press(KEYCODE_DPAD_UP)
        press(KEYCODE_DPAD_RIGHT)
        waitFor("paused quality focus") { controls.quality.hasFocus() }
        SystemClock.sleep(5500)
        ins.runOnMainSync { assertTrue(controls.visible && controls.quality.hasFocus()) }
        press(KEYCODE_DPAD_DOWN)
        press(KEYCODE_DPAD_LEFT)
        waitFor("rewind button") { activity.currentFocus?.id == androidx.media3.ui.R.id.exo_rew_with_amount }
        press(KEYCODE_DPAD_RIGHT)
        waitFor("Play/Pause again") { controls.play.hasFocus() }
        press(KEYCODE_DPAD_DOWN)
        waitFor("native timeline") { activity.currentFocus?.id == androidx.media3.ui.R.id.exo_progress }
        press(KEYCODE_DPAD_RIGHT)
        press(KEYCODE_DPAD_CENTER)
        waitFor("native scrub") { activity.debugSnapshot().getLong("positionMs") > 3000 }
    }
}
