/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2026 Fcitx5 for Android Contributors
 */
package org.fcitx.fcitx5.android

import org.fcitx.fcitx5.android.input.voice.VoiceAudioGate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceAudioGateTest {
    @Test
    fun rejectsSilenceAndDcOffset() {
        val samples = ShortArray(1600) { 1_000 }
        assertFalse(VoiceAudioGate.hasSignal(samples))
    }

    @Test
    fun acceptsSpeechLikeSignal() {
        val samples = ShortArray(1600) { index ->
            if (index % 2 == 0) 1_500 else -1_500
        }
        assertTrue(VoiceAudioGate.hasSignal(samples))
    }

    @Test
    fun reportsPeakAndRmsAfterRemovingDcOffset() {
        val level = VoiceAudioGate.level(shortArrayOf(900, 1_100, 900, 1_100))
        assertTrue(level.peak >= 100)
        assertTrue(level.rms >= 90.0)
    }
}
