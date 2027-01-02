// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.view.KeyEvent.*
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackNavigationTest {
    @Test fun hiddenTransportKeepsSeekShortcuts() {
        assertEquals(DirectionAction.REWIND, directionAction(KEYCODE_DPAD_LEFT, false, false))
        assertEquals(DirectionAction.FORWARD, directionAction(KEYCODE_DPAD_RIGHT, false, false))
        assertEquals(DirectionAction.REVEAL, directionAction(KEYCODE_DPAD_UP, false, false))
        assertEquals(DirectionAction.REVEAL, directionAction(KEYCODE_DPAD_DOWN, false, false))
    }

    @Test fun visibleControlsAndFocusedExtrasKeepDirectionsForNavigation() {
        for (key in listOf(KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN)) {
            assertEquals(DirectionAction.NAVIGATE, directionAction(key, true, false))
            assertEquals(DirectionAction.NAVIGATE, directionAction(key, true, true))
            assertEquals(DirectionAction.NAVIGATE, directionAction(key, false, true))
        }
    }
}
