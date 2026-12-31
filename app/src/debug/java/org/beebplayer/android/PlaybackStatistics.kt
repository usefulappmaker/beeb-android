// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.media.MediaCodecInfo.CodecProfileLevel
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.CodecSpecificDataUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.dash.manifest.DashManifest
import androidx.media3.exoplayer.hls.HlsManifest
import java.util.Locale

/** Only display recognised stream attributes. Never pass through a URI, tag or raw metadata. */
@OptIn(UnstableApi::class)
internal object PlaybackStatistics {
    const val UNKNOWN = "N/A"

    fun size(width: Int, height: Int) = if (width > 0 && height > 0) "$width × $height" else UNKNOWN

    fun frameRate(rate: Float) = if (rate.isFinite() && rate > 0) "${decimal(rate.toDouble())} fps" else UNKNOWN

    fun bitrate(average: Int, peak: Int): String {
        val bps = if (average > 0) average else peak
        if (bps <= 0) return UNKNOWN
        val value = if (bps >= 1_000_000) "${decimal(bps / 1_000_000.0)} Mbps" else "${decimal(bps / 1000.0)} kbps"
        return if (average > 0) "$value avg" else "$value peak"
    }

    fun videoCodec(mime: String?, profile: Int?) = when (mime) {
        MimeTypes.VIDEO_H265 -> when (profile) {
            CodecProfileLevel.HEVCProfileMain -> "HEVC Main"
            CodecProfileLevel.HEVCProfileMain10, CodecProfileLevel.HEVCProfileMain10HDR10,
            CodecProfileLevel.HEVCProfileMain10HDR10Plus -> "HEVC Main 10"
            else -> "HEVC"
        }
        MimeTypes.VIDEO_H264 -> when (profile) {
            CodecProfileLevel.AVCProfileHigh -> "AVC High"
            CodecProfileLevel.AVCProfileMain -> "AVC Main"
            CodecProfileLevel.AVCProfileBaseline -> "AVC Baseline"
            else -> "AVC"
        }
        MimeTypes.VIDEO_AV1 -> "AV1"
        MimeTypes.VIDEO_VP9 -> "VP9"
        MimeTypes.VIDEO_DOLBY_VISION -> "Dolby Vision"
        else -> UNKNOWN
    }

    fun signal(transfer: Int?, space: Int?, depth: Int?): String {
        val range = when (transfer) {
            C.COLOR_TRANSFER_HLG -> "HLG"
            C.COLOR_TRANSFER_ST2084 -> "PQ (ST 2084)"
            C.COLOR_TRANSFER_SDR -> "SDR"
            C.COLOR_TRANSFER_SRGB -> "sRGB"
            C.COLOR_TRANSFER_GAMMA_2_2 -> "Gamma 2.2"
            else -> UNKNOWN
        }
        val colour = when (space) {
            C.COLOR_SPACE_BT2020 -> "BT.2020"
            C.COLOR_SPACE_BT709 -> "BT.709"
            C.COLOR_SPACE_BT601 -> "BT.601"
            else -> UNKNOWN
        }
        val bits = if (depth != null && depth > 0) "$depth-bit" else UNKNOWN
        return "$range · $colour · $bits"
    }

    fun audio(mime: String?, channels: Int, sampleRate: Int): String {
        val codec = when (mime) {
            MimeTypes.AUDIO_AAC -> "AAC"
            MimeTypes.AUDIO_AC3 -> "AC-3"
            MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> "E-AC-3"
            MimeTypes.AUDIO_OPUS -> "Opus"
            MimeTypes.AUDIO_MPEG -> "MP3"
            MimeTypes.AUDIO_RAW -> "PCM"
            else -> UNKNOWN
        }
        val count = if (channels > 0) "$channels ch" else UNKNOWN
        val rate = if (sampleRate > 0) "${decimal(sampleRate / 1000.0)} kHz" else UNKNOWN
        return "$codec · $count · $rate"
    }

    private fun decimal(n: Double) = String.format(Locale.UK, "%.3f", n).trimEnd('0').trimEnd('.')

    private fun declared(value: String) = if (value == UNKNOWN) UNKNOWN else "$value (declared)"

    fun video(format: Format?): String {
        val colour = format?.colorInfo
        val profile = format?.let { CodecSpecificDataUtil.getMediaCodecProfileAndLevel(it)?.profile }
        return buildString {
            appendLine("Codec      ${videoCodec(format?.sampleMimeType, profile)}")
            appendLine("Frame rate ${declared(frameRate(format?.frameRate ?: -1f))}")
            appendLine("Bitrate    ${declared(bitrate(format?.averageBitrate ?: -1, format?.peakBitrate ?: -1))}")
            appendLine("Received   ${signal(colour?.colorTransfer, colour?.colorSpace, colour?.lumaBitdepth)}")
        }
    }

    fun buffer(ms: Long) = if (ms >= 0) String.format(Locale.UK, "%.1f s", ms / 1000.0) else UNKNOWN
}

/** Sample on ExoPlayer's application thread. Reformat track details only on a format change. */
@OptIn(UnstableApi::class)
internal class PlaybackStatsSampler(private val player: ExoPlayer) {
    private var lastVideo: Format? = null
    private var lastAudio: Format? = null
    private var videoLines = PlaybackStatistics.video(null)
    private var audioLine = PlaybackStatistics.UNKNOWN

    fun sample(): String = with(PlaybackStatistics) {
        val v = player.videoFormat
        val a = player.audioFormat
        if (lastVideo !== v) {
            lastVideo = v
            videoLines = video(v)
        }
        if (lastAudio !== a) {
            lastAudio = a
            audioLine = if (a == null) UNKNOWN else audio(a.sampleMimeType, a.channelCount, a.sampleRate)
        }
        val output = player.videoSize
        val protocol = when (player.currentManifest) {
            is DashManifest -> "DASH"
            is HlsManifest -> "HLS"
            else -> UNKNOWN
        }
        val counters = player.videoDecoderCounters
        counters?.ensureUpdated()
        buildString {
            appendLine("Video      ${size(output.width, output.height)}")
            if (v != null && v.width > 0 && v.height > 0 && (v.width != output.width || v.height != output.height)) {
                appendLine("Stream     ${size(v.width, v.height)}")
            }
            append(videoLines)
            appendLine("Audio      $audioLine")
            appendLine("Protocol   $protocol")
            appendLine("Buffer     ${buffer(player.totalBufferedDuration)}")
            append("Frames     ")
            if (counters == null) append(UNKNOWN)
            else append("${counters.droppedBufferCount} dropped · ${counters.renderedOutputBufferCount} rendered")
        }
    }
}
