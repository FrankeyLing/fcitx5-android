/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2026 Fcitx5 for Android Contributors
 */
package org.fcitx.fcitx5.android.input.voice

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Conservative gate for microphone frames before full-window inference.
 *
 * SenseVoice can produce punctuation for an empty or nearly silent window. The
 * gate removes DC offset, then requires both enough peak and RMS energy so a
 * silent microphone cannot turn into committed text.
 */
internal object VoiceAudioGate {
    // These values are deliberately low enough for normal speech but reject
    // zeroed emulator input and very quiet device noise.
    const val MIN_PEAK = 256
    const val MIN_RMS = 96.0

    data class Level(val rms: Double, val peak: Int)

    fun level(samples: ShortArray): Level {
        if (samples.isEmpty()) return Level(0.0, 0)

        var sum = 0L
        for (sample in samples) sum += sample.toLong()
        val mean = sum.toDouble() / samples.size

        var squared = 0.0
        var peak = 0
        for (sample in samples) {
            val centered = sample.toDouble() - mean
            squared += centered * centered
            peak = maxOf(peak, abs(centered).toInt())
        }
        return Level(sqrt(squared / samples.size), peak)
    }

    fun hasSignal(level: Level): Boolean {
        return level.peak >= MIN_PEAK && level.rms >= MIN_RMS
    }

    fun hasSignal(samples: ShortArray): Boolean = hasSignal(level(samples))
}
