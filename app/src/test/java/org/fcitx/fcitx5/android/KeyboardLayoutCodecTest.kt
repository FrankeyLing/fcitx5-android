/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2021-2026 Fcitx5 for Android Contributors
 */
package org.fcitx.fcitx5.android

import org.fcitx.fcitx5.android.input.keyboard.KeyboardLayoutCodec
import org.fcitx.fcitx5.android.input.keyboard.KeyboardLayoutDocument
import org.junit.Assert.assertEquals
import org.junit.Test

class KeyboardLayoutCodecTest {
    @Test
    fun malformedInputFallsBackToDefault() {
        assertEquals(KeyboardLayoutCodec.defaultDocument, KeyboardLayoutCodec.decode("not-json"))
    }

    @Test
    fun unknownTokenFallsBackToDefault() {
        val raw = "{\"version\":1,\"rows\":[[\"unknown\"]]}"
        assertEquals(KeyboardLayoutCodec.defaultDocument, KeyboardLayoutCodec.decode(raw))
    }

    @Test
    fun duplicateTokenFallsBackToDefault() {
        val raw = "{\"version\":1,\"rows\":[[\"caps\",\"caps\",\"backspace\",\"language\",\"space\",\"return\"]]}"
        assertEquals(KeyboardLayoutCodec.defaultDocument, KeyboardLayoutCodec.decode(raw))
    }

    @Test
    fun editorParserRejectsMalformedAndUnsafeLayouts() {
        // Invalid user documents must not be mistaken for the safe fallback used for storage reads.
        assertEquals(null, KeyboardLayoutCodec.parseEditable("not-json"))
        assertEquals(null, KeyboardLayoutCodec.parseEditable("{\"version\":1,\"rows\":[[\"unknown\"]]}"))
        assertEquals(KeyboardLayoutCodec.defaultDocument,
            KeyboardLayoutCodec.parseEditable(KeyboardLayoutCodec.defaultJson))
    }

    @Test
    fun moveAndRoundTripPreserveVersionedLayout() {
        val source = KeyboardLayoutCodec.defaultDocument
        val moved = KeyboardLayoutCodec.move(source, "symbol/.", 0, 0)
        val decoded = KeyboardLayoutCodec.decode(KeyboardLayoutCodec.encode(moved))
        assertEquals(moved, decoded)
        assertEquals("symbol/.", decoded.rows.first().first())
    }

    @Test
    fun unsupportedVersionFallsBackToDefault() {
        val document = KeyboardLayoutDocument(version = 99, rows = KeyboardLayoutCodec.defaultDocument.rows)
        assertEquals(KeyboardLayoutCodec.defaultDocument, KeyboardLayoutCodec.decode(KeyboardLayoutCodec.encode(document)))
    }
}
