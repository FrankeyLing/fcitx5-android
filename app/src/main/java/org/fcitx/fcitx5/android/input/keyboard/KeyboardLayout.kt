/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2021-2026 Fcitx5 for Android Contributors
 */
package org.fcitx.fcitx5.android.input.keyboard

import androidx.annotation.VisibleForTesting
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Versioned, declarative keyboard layout. Tokens refer to built-in key actions so a
 * user can reorder or omit keys without serialising Android views or Fcitx objects.
 */
@Serializable
data class KeyboardLayoutDocument(
    val version: Int = KeyboardLayoutCodec.CurrentVersion,
    val rows: List<List<String>>
)

/** Codec and resolver shared by the real keyboard and settings previews. */
object KeyboardLayoutCodec {
    const val CurrentVersion = 1

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val defaultRows = listOf(
        listOf("letter/Q/1", "letter/W/2", "letter/E/3", "letter/R/4", "letter/T/5", "letter/Y/6", "letter/U/7", "letter/I/8", "letter/O/9", "letter/P/0"),
        listOf("letter/A/@", "letter/S/*", "letter/D/+", "letter/F/-", "letter/G/=", "letter/H/slash", "letter/J/#", "letter/K/(", "letter/L/)") ,
        listOf("caps", "letter/Z/'", "letter/X/:", "letter/C/\"", "letter/V/?", "letter/B/!", "letter/N/~", "letter/M/\\", "backspace"),
        listOf("layout-switch/?123", "comma", "language", "space", "symbol/.", "return")
    )

    val defaultDocument: KeyboardLayoutDocument = KeyboardLayoutDocument(rows = defaultRows)
    val defaultJson: String get() = json.encodeToString(defaultDocument)

    /** Decode malformed or unsupported data as the built-in layout. */
    fun decode(raw: String?): KeyboardLayoutDocument {
        val document = try {
            raw?.let { json.decodeFromString<KeyboardLayoutDocument>(it) }
        } catch (_: SerializationException) {
            // Invalid JSON or an unknown field type is user input; keep the last saved layout.
            null
        }
        return document?.takeIf(::isValid) ?: defaultDocument
    }

    /** Return null for invalid user input so the editor can reject it without overwriting saved data. */
    fun parseEditable(raw: String): KeyboardLayoutDocument? {
        val document = try {
            json.decodeFromString<KeyboardLayoutDocument>(raw)
        } catch (_: SerializationException) {
            // Only reject malformed user input; do not replace a valid saved preference.
            null
        }
        return document?.takeIf(::isValid)
    }

    /** Encode valid user input and fall back to the built-in layout for corrupted persisted data. */
    fun encode(document: KeyboardLayoutDocument): String = json.encodeToString(
        document.takeIf(::isValid) ?: defaultDocument
    )

    /**
     * Resolve a document into fresh KeyDef instances for one keyboard view.
     */
    fun resolve(document: KeyboardLayoutDocument): List<List<KeyDef>> {
        val safeDocument = document.takeIf(::isValid) ?: defaultDocument
        return safeDocument.rows.map { row ->
            row.mapNotNull(::resolveToken)
        }.filter { it.isNotEmpty() }
    }

    fun resolve(raw: String?): List<List<KeyDef>> = resolve(decode(raw))

    /** Move a token between rows while retaining a valid, persistable document. */
    fun move(document: KeyboardLayoutDocument, token: String, row: Int, index: Int): KeyboardLayoutDocument {
        if (!isValid(document) || token !in document.rows.flatten() || row !in document.rows.indices) return document
        val rows = document.rows.map { it.toMutableList() }.toMutableList()
        rows.forEach { it.remove(token) }
        rows[row].add(index.coerceIn(0, rows[row].size), token)
        return KeyboardLayoutDocument(document.version, rows.map { it.toList() })
    }

    @VisibleForTesting
    internal fun isValid(document: KeyboardLayoutDocument): Boolean {
        if (document.version != CurrentVersion || document.rows.isEmpty() || document.rows.size > 8) return false
        val tokens = document.rows.flatten()
        if (tokens.isEmpty() || tokens.size > 80 || tokens.any { it !in knownTokens }) return false
        if (!requiredTokens.all(tokens::contains)) return false
        return tokens.distinct().size == tokens.size
    }

    private val knownTokens: Set<String> = buildSet {
        defaultRows.flatten().forEach(::add)
    }
    // These controls are addressed by TextKeyboard's runtime state updates and must remain present.
    private val requiredTokens = setOf("caps", "backspace", "language", "space", "return")

    private fun resolveToken(token: String): KeyDef? {
        val parts = token.split('/')
        return when {
            parts.size == 3 && parts[0] == "letter" && parts[1].length == 1 ->
                AlphabetKey(parts[1], if (parts[2] == "slash") "/" else parts[2])
            parts.size == 2 && parts[0] == "layout-switch" -> LayoutSwitchKey(parts[1], "")
            parts.size == 2 && parts[0] == "symbol" -> SymbolKey(parts[1])
            token == "caps" -> CapsKey()
            token == "backspace" -> BackspaceKey()
            token == "comma" -> CommaKey(0.1f, KeyDef.Appearance.Variant.Alternative)
            token == "language" -> LanguageKey()
            token == "space" -> SpaceKey()
            token == "return" -> ReturnKey()
            else -> null
        }
    }
}
