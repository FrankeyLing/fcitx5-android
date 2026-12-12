/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2026 Fcitx5 for Android Contributors
 */
package org.fcitx.fcitx5.android.input.voice

/** JNI boundary for the pinned SenseVoice.cpp C++ runtime. */
object SenseVoiceNative {
    init {
        System.loadLibrary("sensevoice-jni")
    }

    external fun nativeCreate(modelPath: String, threads: Int, language: String, useItn: Boolean): Long
    external fun nativeTranscribe(handle: Long, pcm16: ShortArray): String?
    external fun nativeDestroy(handle: Long)
}
