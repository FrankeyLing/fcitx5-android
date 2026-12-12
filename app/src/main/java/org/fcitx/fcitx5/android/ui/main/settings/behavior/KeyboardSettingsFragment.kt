/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2026 Fcitx5 for Android Contributors
 */
package org.fcitx.fcitx5.android.ui.main.settings.behavior

import android.app.AlertDialog
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import androidx.preference.PreferenceScreen
import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.data.prefs.AppPrefs
import org.fcitx.fcitx5.android.data.prefs.ManagedPreferenceFragment
import org.fcitx.fcitx5.android.input.keyboard.KeyboardLayoutCodec
import org.fcitx.fcitx5.android.utils.addPreference
import org.fcitx.fcitx5.android.utils.str
import splitties.views.setPaddingDp

/** Settings entry for editing the versioned text-keyboard layout document. */
class KeyboardSettingsFragment : ManagedPreferenceFragment(AppPrefs.getInstance().keyboard) {

    override fun onPreferenceUiCreated(screen: PreferenceScreen) {
        // Keep the editor in the existing virtual-keyboard settings page and preserve the old pref key.
        screen.addPreference(
            R.string.custom_keyboard_layout,
            R.string.custom_keyboard_layout_summary,
            onClick = { showLayoutEditor() }
        )
    }

    private fun showLayoutEditor() {
        val field = EditText(requireContext()).apply {
            setPaddingDp(20, 16, 20, 16)
            setText(KeyboardLayoutCodec.encode(KeyboardLayoutCodec.decode(
                AppPrefs.getInstance().internal.customKeyboardLayout.getValue()
            )))
            hint = getString(R.string.custom_keyboard_layout_hint)
            setHorizontallyScrolling(false)
            isSingleLine = false
            minLines = 8
            maxLines = 16
            textSize = 14f
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        val container = FrameLayout(requireContext()).apply {
            val horizontal = (24 * resources.displayMetrics.density).toInt()
            val vertical = (8 * resources.displayMetrics.density).toInt()
            setPadding(horizontal, vertical, horizontal, vertical)
            addView(field, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.custom_keyboard_layout)
            .setMessage(R.string.custom_keyboard_layout_help)
            .setView(container)
            .setPositiveButton(android.R.string.ok, null)
            .setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.reset, null)
            .show()
            .apply {
                // Validate before persistence; a rejected document leaves the last good layout active.
                getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                    val decoded = KeyboardLayoutCodec.parseEditable(field.str)
                    if (decoded == null) {
                        field.error = getString(R.string.custom_keyboard_layout_invalid)
                        field.requestFocus()
                    } else {
                        field.error = null
                        AppPrefs.getInstance().internal.customKeyboardLayout.setValue(
                            KeyboardLayoutCodec.encode(decoded)
                        )
                        dismiss()
                    }
                }
                // Reset uses the same validated save path so the active keyboard also refreshes.
                getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                    AppPrefs.getInstance().internal.customKeyboardLayout.setValue(
                        KeyboardLayoutCodec.defaultJson
                    )
                    dismiss()
                }
            }
    }
}
