// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.media.MediaCodecInfo.CodecProfileLevel
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackStatisticsTest {
    @Test fun declaredRatesUseDecimalUnitsAndPreserveFractionalFps() = with(PlaybackStatistics) {
        assertEquals("18.2 Mbps avg", bitrate(18_200_000, 20_000_000))
        assertEquals("720 kbps peak", bitrate(-1, 720_000))
        assertEquals("59.94 fps", frameRate(59.94f))
        assertEquals("50 fps", frameRate(50f))
        assertEquals("24.6 s", buffer(24612))
    }

    @Test fun missingValuesStayUnknown() = with(PlaybackStatistics) {
        assertEquals("N/A", size(0, 1080))
        assertEquals("N/A", frameRate(Float.NaN))
        assertEquals("N/A", bitrate(-1, -1))
        assertEquals("N/A", buffer(C.TIME_UNSET))
        assertEquals("N/A · N/A · N/A", signal(null, -1, -1))
        assertEquals("N/A", videoCodec("https://example.invalid/?secret", null))
    }

    @Test fun signalAndProfileAreIndependent() = with(PlaybackStatistics) {
        assertEquals("HEVC Main 10", videoCodec(MimeTypes.VIDEO_H265, CodecProfileLevel.HEVCProfileMain10))
        assertEquals("HEVC", videoCodec(MimeTypes.VIDEO_H265, null))
        assertEquals("HLG · BT.2020 · 10-bit", signal(C.COLOR_TRANSFER_HLG, C.COLOR_SPACE_BT2020, 10))
        assertEquals("PQ (ST 2084) · BT.2020 · N/A", signal(C.COLOR_TRANSFER_ST2084, C.COLOR_SPACE_BT2020, null))
        assertEquals("SDR · BT.709 · 8-bit", signal(C.COLOR_TRANSFER_SDR, C.COLOR_SPACE_BT709, 8))
    }

    @Test fun audioReportsChannelCountWithoutAssumingLayout() = with(PlaybackStatistics) {
        assertEquals("AAC · 2 ch · 48 kHz", audio(MimeTypes.AUDIO_AAC, 2, 48000))
        assertEquals("E-AC-3 · 6 ch · 44.1 kHz", audio(MimeTypes.AUDIO_E_AC3, 6, 44100))
        assertEquals("N/A · N/A · N/A", audio("unsupported", -1, -1))
    }
}
