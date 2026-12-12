/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2026 Fcitx5 for Android Contributors
 */
package org.fcitx.fcitx5.android.input.voice

import android.content.Context
import android.net.Uri
import android.system.Os
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale

/**
 * Installs the separately distributed Q4 GGUF model into the app-private files
 * directory. The model is intentionally not an APK asset because it is large
 * and has its own upstream distribution and licensing terms.
 */
object SenseVoiceModelManager {
    const val MODEL_FILE_NAME = "sense-voice-small-q4_k.gguf"
    const val MODEL_RELATIVE_PATH = "models/$MODEL_FILE_NAME"

    fun modelFile(context: Context): File = File(context.filesDir, MODEL_RELATIVE_PATH)

    // A malformed picker result must not fill the private data directory without
    // a practical bound; the upstream Q4 model is much smaller than this limit.
    private const val MAX_MODEL_BYTES = 512L * 1024L * 1024L

    data class InstallResult(val sha256: String, val sizeBytes: Long)

    internal fun formatSha256(digest: ByteArray): String = digest.joinToString("") {
        "%02x".format(Locale.ROOT, it.toInt() and 0xff)
    }

    /**
     * Streams a picked file to a temporary sibling, hashes it while copying,
     * then renames it into place. A failed or interrupted import leaves the
     * previously installed model untouched.
     */
    fun installFromUri(context: Context, uri: Uri): InstallResult {
        val destination = modelFile(context)
        val directory = destination.parentFile ?: error("model directory unavailable")
        check(directory.mkdirs() || directory.isDirectory) { "unable to create model directory" }
        val temporary = File(directory, ".$MODEL_FILE_NAME.tmp-${System.nanoTime()}")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var size = 0L
            val input = context.contentResolver.openInputStream(uri)
                ?: error("unable to open selected model")
            input.use { source ->
                FileOutputStream(temporary).use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        size += count
                        check(size <= MAX_MODEL_BYTES) { "model is larger than 512 MiB" }
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                    }
                    output.fd.sync()
                }
            }
            check(size > 0) { "selected model is empty" }

            val sha256 = formatSha256(digest.digest())
            // Os.rename replaces the previous destination atomically on Android,
            // so a failed import never exposes a partial GGUF to the recognizer.
            Os.rename(temporary.absolutePath, destination.absolutePath)

            // Keep provenance data beside the model so a later UI can display or
            // verify exactly which bytes were imported without reading the GGUF.
            File(directory, "$MODEL_FILE_NAME.sha256").writeText(
                "sha256=$sha256\nsize=$size\n",
                Charsets.UTF_8
            )
            return InstallResult(sha256, size)
        } finally {
            temporary.delete()
        }
    }
}
