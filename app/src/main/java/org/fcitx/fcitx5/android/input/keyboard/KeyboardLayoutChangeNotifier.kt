/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2026 Fcitx5 for Android Contributors
 */
package org.fcitx.fcitx5.android.input.keyboard

import java.lang.ref.WeakReference

/**
 * Keeps the active IME view reachable from settings without making a stale window live
 * indefinitely; only the most recently created keyboard window is notified.
 */
object KeyboardLayoutChangeNotifier {
    @Volatile
    private var keyboardWindow = WeakReference<KeyboardWindow>(null)

    /** Register a weak reference so settings can notify only the currently active IME instance. */
    fun register(window: KeyboardWindow) {
        keyboardWindow = WeakReference(window)
    }

    /** Ask the active window to recreate the text layout after a persisted layout change. */
    fun notifyChanged() {
        keyboardWindow.get()?.rebuildTextKeyboard()
    }
}
