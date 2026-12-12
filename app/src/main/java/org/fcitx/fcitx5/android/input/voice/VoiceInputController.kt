/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2026 Fcitx5 for Android Contributors
 */
package org.fcitx.fcitx5.android.input.voice

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.fcitx.fcitx5.android.core.CapabilityFlag
import org.fcitx.fcitx5.android.input.FcitxInputMethodService
import timber.log.Timber
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Owns the hold-to-speak lifecycle. Recognition is intentionally segment based:
 * SenseVoice.cpp exposes full-window inference, so each capture is committed as
 * one composing span rather than pretending that Q4 weights provide streaming.
 */
class VoiceInputController(private val service: FcitxInputMethodService) {
    private val recording = AtomicBoolean(false)
    private var captureJob: Job? = null
    private var composing = ""

    fun onLongPressTriggered() {
        // A previous capture may still be doing its final inference after the key
        // was released; do not start a second native session in parallel.
        if (recording.get() || captureJob?.isCompleted == false) return
        if (service.capabilityFlagsForVoice().has(CapabilityFlag.PasswordOrSensitive)) {
            Timber.i("Voice input disabled for password or sensitive editor")
            return
        }
        if (ContextCompat.checkSelfPermission(service, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED) {
            Timber.w("Voice input requires RECORD_AUDIO permission")
            return
        }
        Timber.i("SenseVoice capture requested")
        recording.set(true)
        captureJob = service.lifecycleScope.launch(Dispatchers.IO) { captureUntilReleased() }
    }

    /** Called by the space-key Up event; a short tap never reaches this method. */
    fun onSpaceReleased() {
        // Do not cancel the job here: it must flush one final recognition window.
        Timber.d("SenseVoice capture release requested")
        recording.set(false)
    }

    /** Cancels a system-interrupted gesture without running final recognition. */
    fun onSpaceCancelled() {
        Timber.d("SenseVoice capture cancelled")
        stop()
    }

    fun stop() {
        recording.set(false)
        captureJob?.cancel()
        // Keep the cancelled Job reference until it completes; AudioRecord.read()
        // may take a short time to return before native resources are destroyed.
        if (composing.isNotEmpty()) {
            service.setVoiceComposingText("")
            composing = ""
        }
    }

    private suspend fun captureUntilReleased() = withContext(Dispatchers.IO) {
        var nativeHandle = 0L
        var recorder: AudioRecord? = null
        var recorderStarted = false
        var sawSignal = false
        var maxPeak = 0
        var maxRms = 0.0
        try {
            val minBuffer = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuffer <= 0) {
                Timber.e("AudioRecord does not support 16 kHz mono PCM")
                return@withContext
            }
            val model = SenseVoiceModelManager.modelFile(service)
            if (!model.isFile) {
                Timber.w("SenseVoice model is not installed: ${model.absolutePath}")
                return@withContext
            }
            nativeHandle = runCatching {
                SenseVoiceNative.nativeCreate(model.absolutePath, 2, "auto", true)
            }.getOrDefault(0L)
            Timber.i("SenseVoice model load: success=${nativeHandle != 0L}")
            if (nativeHandle == 0L) {
                Timber.e("Unable to load SenseVoice model: ${model.absolutePath}")
                return@withContext
            }

            recorder = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuffer, SAMPLE_RATE / 2)
            )
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                Timber.e("AudioRecord failed to initialize")
                return@withContext
            }

            val pcm = ShortArray(SAMPLE_RATE / 2)
            val speech = ArrayList<Short>(SAMPLE_RATE * MAX_SECONDS)
            var nextDraftAt = SAMPLE_RATE / 2
            recorder.startRecording()
            recorderStarted = true
            Timber.d("SenseVoice AudioRecord started: sampleRate=$SAMPLE_RATE")
            while (recording.get() && speech.size < SAMPLE_RATE * MAX_SECONDS) {
                ensureActive()
                val count = recorder.read(pcm, 0, pcm.size)
                if (count < 0) {
                    Timber.e("AudioRecord read failed: $count")
                    break
                }
                for (i in 0 until count) speech.add(pcm[i])
                val level = VoiceAudioGate.level(pcm.copyOf(count))
                sawSignal = sawSignal || VoiceAudioGate.hasSignal(level)
                maxPeak = maxOf(maxPeak, level.peak)
                maxRms = maxOf(maxRms, level.rms)
                if (speech.size >= nextDraftAt && sawSignal) {
                    val draft = runCatching {
                        SenseVoiceNative.nativeTranscribe(nativeHandle, speech.toShortArray()).orEmpty()
                    }.getOrDefault("")
                    Timber.d(
                        "SenseVoice draft: samples=${speech.size} peak=${maxPeak} rms=${"%.1f".format(maxRms)} chars=${draft.length}"
                    )
                    if (draft.isNotEmpty()) {
                        withContext(Dispatchers.Main) { updateComposing(draft) }
                    }
                    nextDraftAt += SAMPLE_RATE / 2
                }
            }
            recording.set(false)
            ensureActive()
            val finalText = if (speech.isEmpty() || !sawSignal) "" else runCatching {
                SenseVoiceNative.nativeTranscribe(nativeHandle, speech.toShortArray()).orEmpty()
            }.getOrDefault("")
            Timber.i(
                "SenseVoice final: samples=${speech.size} peak=${maxPeak} rms=${"%.1f".format(maxRms)} signal=$sawSignal chars=${finalText.length}"
            )
            withContext(Dispatchers.Main) {
                if (finalText.isNotEmpty()) {
                    // commitText recognizes the matching composing span and finishes it.
                    updateComposing(finalText)
                    service.commitText(finalText)
                } else if (composing.isNotEmpty()) {
                    service.setVoiceComposingText("")
                }
                composing = ""
            }
        } catch (cancelled: CancellationException) {
            // A field change or service shutdown cancels capture; drafts are never
            // allowed to leak into the next editor.
            withContext(NonCancellable + Dispatchers.Main) {
                if (composing.isNotEmpty()) service.setVoiceComposingText("")
                composing = ""
            }
            throw cancelled
        } catch (failure: Throwable) {
            Timber.e(failure, "SenseVoice capture failed")
            withContext(NonCancellable + Dispatchers.Main) {
                if (composing.isNotEmpty()) service.setVoiceComposingText("")
                composing = ""
            }
        } finally {
            // Early returns must also release the hold state so the next long press can retry.
            recording.set(false)
            if (recorderStarted) runCatching { recorder?.stop() }
            recorder?.release()
            if (nativeHandle != 0L) SenseVoiceNative.nativeDestroy(nativeHandle)
        }
    }

    private fun updateComposing(text: String) {
        service.setVoiceComposingText(text)
        composing = text
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val MAX_SECONDS = 15
    }
}
