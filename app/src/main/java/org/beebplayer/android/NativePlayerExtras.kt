// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.*
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

internal interface PlaybackOverlay {
    fun addDialogAction(builder: AlertDialog.Builder)
    fun handleMenuKey(event: KeyEvent): Boolean
    fun cancelMenu()
    fun setActive(active: Boolean)
    fun dispose()
}

/** Supplementary metadata. Transport, timeline, settings and subtitles are unmodified Media3 UI. */
@OptIn(UnstableApi::class)
class NativePlayerExtras(context: Context, private val player: ExoPlayer, private val playerView: PlayerView,
                         private val episode: Programme?, title: String, private val nextAction: () -> Unit) : FrameLayout(context) {
    private val header = LinearLayout(context)
    internal val overlay: PlaybackOverlay?
    private val metadata = LinearLayout(context)
    private var dialog: Dialog? = null
    private var activeSkip: Skip? = null
    private var nextEpisode: Programme? = null
    private var firstFrame = false
    val quality = button("", "Received stream quality") { qualityDialog() }
    val skip = button("Skip intro", "Skip intro") { activeSkip?.let { player.seekTo(it.endMs); show() } }
    private val nextButton = button("Play next", "Play next episode") { nextAction() }
    val play: View get() = playerView.findViewById(androidx.media3.ui.R.id.exo_play_pause)
    val visible: Boolean get() = playerView.isControllerFullyVisible

    init {
        // Only the gradient spans the screen. The two focus targets must not overlap.
        header.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xD9000000.toInt(), Color.TRANSPARENT))
        metadata.apply { orientation = LinearLayout.VERTICAL; setPadding(dp(28), dp(18), 0, dp(16)) }
        metadata.addView(label(episode?.title ?: title, 24f).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        episode?.subtitle?.takeIf { it.isNotBlank() }?.let { metadata.addView(label(it, 17f)) }
        val details = listOfNotNull(episode?.duration?.takeIf { it.isNotBlank() }?.let { "Length: $it" }, broadcastDate(episode?.date.orEmpty()).takeIf { it.isNotBlank() }?.let { "Broadcast: $it" }).joinToString("  ·  ")
        if (details.isNotEmpty()) metadata.addView(label(details, 14f))
        episode?.summary?.takeIf { it.isNotBlank() }?.let { metadata.addView(label(it, 15f).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }) }
        metadata.contentDescription = "Programme details. " + listOfNotNull(episode?.title, episode?.subtitle, details, episode?.summary).joinToString(". ")
        for (target in listOf(metadata, quality)) {
            target.id = View.generateViewId()
            target.isFocusable = true
            target.foreground = focusOutline()
            target.nextFocusDownId = play.id
        }
        play.nextFocusUpId = metadata.id
        metadata.nextFocusRightId = quality.id
        quality.nextFocusLeftId = metadata.id
        metadata.setOnClickListener { detailsDialog() }
        header.layoutDirection = LAYOUT_DIRECTION_LTR
        header.addView(metadata, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(16) })
        header.addView(quality, LinearLayout.LayoutParams(-2, dp(42)).apply { topMargin = dp(22); marginEnd = dp(24) })
        addView(header, LayoutParams(-1, -2, Gravity.TOP))
        skip.visibility = GONE; nextButton.visibility = GONE
        addView(skip, LayoutParams(-2, dp(44), Gravity.RIGHT or Gravity.BOTTOM).apply { bottomMargin = dp(90); rightMargin = dp(24) })
        addView(nextButton, LayoutParams(-2, dp(44), Gravity.LEFT or Gravity.BOTTOM).apply { bottomMargin = dp(90); leftMargin = dp(24) })
        playerView.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener {
            header.visibility = if (visible) VISIBLE else GONE
            if (visible) {
                // A reveal can finish after the player became ready or during a previous fade.
                if (!hasFocus() && !playerView.hasFocus()) play.requestFocus()
                if (player.isPlaying && dialog == null) playerView.showController()
            } else if (dialog == null) playerView.controllerShowTimeoutMs = NORMAL_TIMEOUT_MS
            playerView.subtitleView?.setBottomPaddingFraction(if (visible) .22f else .08f)
        })
        header.visibility = if (visible) VISIBLE else GONE
        overlay = createPlaybackOverlay(player, this, header)
        update()
    }
    fun show() {
        val revealing = !visible
        playerView.showController()
        if (!hasFocus() && (revealing || !playerView.hasFocus())) play.requestFocus()
    }
    fun navigate() {
        // Media3 restarts its own hide timer on show, even when focus is outside PlayerView.
        if (dialog == null) playerView.controllerShowTimeoutMs = NAVIGATION_TIMEOUT_MS
        playerView.showController()
    }
    fun hide() = playerView.hideController()
    fun ready() { if (!firstFrame) { firstFrame = true; show() } }
    fun update(marker: Skip? = activeSkip, upcoming: Programme? = nextEpisode) {
        activeSkip = marker; nextEpisode = upcoming
        skip.text = activeSkip?.title.orEmpty(); skip.contentDescription = activeSkip?.title
        val nearEnd = upcoming != null && player.duration > 0 && player.duration - player.currentPosition <= 30_000
        val losingFocus = (!nearEnd && nextButton.hasFocus()) || (activeSkip == null && skip.hasFocus())
        skip.visibility = if (activeSkip == null) GONE else VISIBLE
        nextButton.visibility = if (nearEnd) VISIBLE else GONE
        if (losingFocus) { show(); play.requestFocus() }
        val f = player.videoFormat
        quality.text = when { f == null || f.height <= 0 -> ""; f.height >= 2160 && f.colorInfo?.colorTransfer == C.COLOR_TRANSFER_HLG -> "4K HDR · HLG"; f.height >= 2160 && f.colorInfo?.colorTransfer == C.COLOR_TRANSFER_ST2084 -> "4K HDR"; f.height >= 2160 -> "4K"; f.height >= 1080 -> "Full HD"; f.height >= 720 -> "HD"; else -> "SD" }
        if (quality.text.isEmpty() && quality.hasFocus()) metadata.requestFocus()
        quality.visibility = if (quality.text.isNotEmpty()) VISIBLE else GONE
    }
    fun replayNotice() { Toast.makeText(context, "Rewound 10 seconds · captions temporarily on", Toast.LENGTH_SHORT).show() }
    fun dismissTransientNotice() = Unit
    private fun present(d: Dialog) {
        if (dialog != null) return
        val previous = rootView.findFocus()?.takeIf { visible }
        dialog = d
        playerView.controllerShowTimeoutMs = 0
        playerView.showController()
        d.setOnDismissListener {
            if (dialog !== d) return@setOnDismissListener
            dialog = null
            navigate()
            if (previous == null || !previous.isShown || !previous.isEnabled || !previous.requestFocus()) play.requestFocus()
        }
        d.show()
    }
    private fun detailsDialog() {
        val info = listOfNotNull(episode?.subtitle?.takeIf { it.isNotBlank() }, episode?.duration?.takeIf { it.isNotBlank() }?.let { "Length: $it" }, broadcastDate(episode?.date.orEmpty()).takeIf { it.isNotBlank() }?.let { "Broadcast: $it" }, episode?.summary?.takeIf { it.isNotBlank() }).joinToString("\n\n")
        present(AlertDialog.Builder(context).setTitle(episode?.title ?: "Programme details").setMessage(info.ifBlank { "Programme information is unavailable." }).setPositiveButton("Close", null).create())
    }
    internal fun qualityDialog() {
        val f = player.videoFormat ?: return
        val range = when (f.colorInfo?.colorTransfer) { C.COLOR_TRANSFER_HLG -> "HLG"; C.COLOR_TRANSFER_ST2084 -> "HDR10"; else -> "SDR / unspecified" }
        val builder = AlertDialog.Builder(context).setTitle("Received stream")
            .setMessage("${f.width} × ${f.height}\n${f.codecs ?: f.sampleMimeType.orEmpty()}\nHDR: $range\n\n${UhdSupport.inspect(context).description}\n\nCheck the TV's HDR status for its output mode.")
            .setPositiveButton("Close", null)
        overlay?.addDialogAction(builder)
        present(builder.create())
    }
    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus) overlay?.cancelMenu()
    }
    internal fun debugDialogShowing(): Boolean { check(BuildConfig.DEBUG); return dialog?.isShowing == true }
    internal fun debugDismissDialog() { check(BuildConfig.DEBUG); dialog?.dismiss() }
    fun dispose() {
        overlay?.dispose()
        playerView.setControllerVisibilityListener(null as PlayerView.ControllerVisibilityListener?)
        dialog?.setOnDismissListener(null); dialog?.dismiss(); dialog = null
    }
    private fun focusOutline() = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply {
            cornerRadius = dp(10).toFloat()
            setStroke(dp(3), 0xFFFA2389.toInt())
        })
    }
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun label(value: String, size: Float) = TextView(context).apply { text = value; textSize = size; setTextColor(Color.WHITE); setPadding(0, dp(2), 0, dp(2)) }
    private fun button(title: String, description: String, action: () -> Unit) = Button(context).apply { text = title; textSize = 14f; isAllCaps = false; contentDescription = description; setOnClickListener { action() } }
    private fun broadcastDate(raw: String): String {
        if (raw.isBlank()) return ""
        val date = runCatching { Instant.parse(raw).atZone(java.time.ZoneId.systemDefault()).toLocalDate() }.getOrElse { runCatching { LocalDate.parse(raw.take(10)) }.getOrNull() } ?: return raw
        return date.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.UK))
    }
    companion object {
        const val NORMAL_TIMEOUT_MS = 1500
        private const val NAVIGATION_TIMEOUT_MS = 5000
    }
}
