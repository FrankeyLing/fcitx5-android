/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2026 Fcitx5 for Android Contributors
 */
package org.fcitx.fcitx5.android

import org.fcitx.fcitx5.android.input.voice.SenseVoiceModelManager
import org.junit.Assert.assertEquals
import org.junit.Test

class SenseVoiceModelManagerTest {
    @Test
    fun sha256FormattingUsesUnsignedLowercaseBytes() {
        // Byte values above 0x7f must not expand to eight hexadecimal digits.
        assertEquals(
            "00ff80127f",
            SenseVoiceModelManager.formatSha256(byteArrayOf(0x00, 0xFF.toByte(), 0x80.toByte(), 0x12, 0x7f))
        )
    }
}
