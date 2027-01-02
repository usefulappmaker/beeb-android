// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.TextView
import androidx.media3.exoplayer.ExoPlayer

internal fun createPlaybackOverlay(player: ExoPlayer, host: FrameLayout, header: View): PlaybackOverlay =
    DebugPlaybackOverlay(player, host, header)

private class DebugPlaybackOverlay(
    private val player: ExoPlayer,
    private val host: FrameLayout,
    private val header: View
) : PlaybackOverlay {
    private var active = false
    private var enabled = false
    private var sampler: PlaybackStatsSampler? = null
    private var panel: TextView? = null
    private var menuDown = false
    private val holdMs = ViewConfiguration.getLongPressTimeout().toLong()
    private val longPress = Runnable {
        if (menuDown) {
            menuDown = false
            toggle()
        }
    }

    override fun handleMenuKey(event: KeyEvent): Boolean {
        if (!active || event.isCanceled) {
            cancelMenu()
            return true
        }
        when (event.action) {
            KeyEvent.ACTION_DOWN -> if (event.repeatCount == 0 && !menuDown) {
                menuDown = true
                host.postDelayed(longPress, holdMs)
            }
            KeyEvent.ACTION_UP -> if (menuDown) {
                cancelMenu()
                // A delayed UI thread may receive the key-up before the timer callback.
                if (event.eventTime - event.downTime < holdMs) return false
                toggle()
            }
        }
        return true
    }

    override fun cancelMenu() {
        host.removeCallbacks(longPress)
        menuDown = false
    }

    override fun addDialogAction(builder: AlertDialog.Builder) {
        val label = if (enabled) R.string.hide_playback_statistics else R.string.show_playback_statistics
        builder.setNeutralButton(label) { _, _ -> toggle() }
    }

    private fun toggle() {
        enabled = !enabled
        updateVisibility()
    }

    override fun setActive(active: Boolean) {
        this.active = active
        if (!active) cancelMenu()
        updateVisibility()
    }

    private fun dp(value: Int) = (value * host.resources.displayMetrics.density).toInt()
    private val position = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        panel?.translationY = if (header.isShown) header.bottom.toFloat() else 0f
    }

    private fun updateVisibility() {
        if (!enabled || !active) {
            host.removeCallbacks(refresh)
            host.removeOnLayoutChangeListener(position)
            panel?.let { host.removeView(it) }
            panel = null
            sampler = null
            return
        }
        if (panel != null) return
        sampler = PlaybackStatsSampler(player)
        panel = TextView(host.context).apply {
            id = R.id.playback_statistics
            typeface = Typeface.MONOSPACE
            textSize = 12f
            setTextColor(Color.WHITE)
            textDirection = View.TEXT_DIRECTION_LTR
            isFocusable = false
            isClickable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setLineSpacing(dp(1).toFloat(), 1f)
            background = GradientDrawable().apply {
                cornerRadius = dp(6).toFloat()
                setColor(0xD0101016.toInt())
            }
        }
        host.addOnLayoutChangeListener(position)
        host.addView(panel, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply {
            marginStart = dp(24)
            topMargin = dp(12)
        })
        refresh.run()
    }

    private val refresh = object : Runnable {
        override fun run() {
            val view = panel ?: return
            val values = sampler?.sample() ?: return
            val title = host.context.getString(R.string.playback_statistics_title)
            val text = SpannableStringBuilder(title).append("\n").append(values)
            if (!android.text.TextUtils.equals(view.text, text)) {
                text.setSpan(ForegroundColorSpan(0xFFFF80B6.toInt()), 0, title.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                view.text = text
            }
            host.postDelayed(this, 1000)
        }
    }

    override fun dispose() {
        enabled = false
        setActive(false)
    }
}
