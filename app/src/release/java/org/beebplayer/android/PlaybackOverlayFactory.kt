// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.view.View
import android.widget.FrameLayout
import androidx.media3.exoplayer.ExoPlayer

// Beeb Preview alone includes the statistics UI, sampler and MENU gesture.
internal fun createPlaybackOverlay(player: ExoPlayer, host: FrameLayout, header: View): PlaybackOverlay? = null
