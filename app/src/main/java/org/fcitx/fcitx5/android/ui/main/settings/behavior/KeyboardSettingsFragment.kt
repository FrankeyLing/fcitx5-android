/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2026 Fcitx5 for Android Contributors
 */
package org.fcitx.fcitx5.android.ui.main.settings.behavior

import android.Manifest
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.preference.ListPreference
import androidx.preference.PreferenceScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.data.prefs.AppPrefs
import org.fcitx.fcitx5.android.data.prefs.ManagedPreferenceFragment
import org.fcitx.fcitx5.android.input.keyboard.KeyboardLayoutCodec
import org.fcitx.fcitx5.android.input.keyboard.SpaceLongPressBehavior
import org.fcitx.fcitx5.android.input.voice.SenseVoiceModelManager
import org.fcitx.fcitx5.android.ui.common.withLoadingDialog
import org.fcitx.fcitx5.android.utils.addPreference
import org.fcitx.fcitx5.android.utils.str
import org.fcitx.fcitx5.android.utils.toast
import splitties.views.setPaddingDp

/** Settings for the editable keyboard layout and the optional voice model. */
class KeyboardSettingsFragment : ManagedPreferenceFragment(AppPrefs.getInstance().keyboard) {

    private lateinit var modelLauncher: ActivityResultLauncher<Array<String>>
    private lateinit var audioPermissionLauncher: ActivityResultLauncher<String>

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        modelLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@registerForActivityResult
            val context = requireContext()
            lifecycleScope.withLoadingDialog(context, R.string.importing) {
                try {
                    val result = withContext(Dispatchers.IO) {
                        SenseVoiceModelManager.installFromUri(context, uri)
                    }
                    context.toast(getString(R.string.sensevoice_model_imported, result.sha256))
                } catch (failure: Throwable) {
                    context.toast(failure)
                }
            }
        }
        audioPermissionLauncher = registerForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->
            if (granted) {
                // The original preference change was rejected while permission was
                // pending; persist Voice only after Android grants the permission.
                AppPrefs.getInstance().keyboard.spaceKeyLongPressBehavior.setValue(
                    SpaceLongPressBehavior.Voice
                )
                findPreference<ListPreference>(SPACE_LONG_PRESS_KEY)?.value =
                    SpaceLongPressBehavior.Voice.name
                requireContext().toast(R.string.sensevoice_permission_granted)
            } else {
                // Returning false from the preference listener leaves the previous
                // legacy long-press behavior selected when the user rejects access.
                requireContext().toast(R.string.sensevoice_permission_required)
            }
        }
    }

    override fun onPreferenceUiCreated(screen: PreferenceScreen) {
        // Keep the editor in the existing virtual-keyboard settings page and preserve the old pref key.
        screen.addPreference(
            R.string.custom_keyboard_layout,
            R.string.custom_keyboard_layout_summary,
            onClick = { showLayoutEditor() }
        )
        screen.addPreference(
            R.string.sensevoice_model_import,
            R.string.sensevoice_model_import_summary,
            onClick = { modelLauncher.launch(arrayOf("*/*")) }
        )
        screen.findPreference<ListPreference>(SPACE_LONG_PRESS_KEY)?.setOnPreferenceChangeListener {
                _, newValue ->
            if (newValue == SpaceLongPressBehavior.Voice.name &&
                ContextCompat.checkSelfPermission(
                    requireContext(), Manifest.permission.RECORD_AUDIO
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                requestVoicePermission()
                false
            } else {
                true
            }
        }
    }

    private fun requestVoicePermission() {
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.sensevoice_permission_title)
            .setMessage(R.string.sensevoice_permission_message)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.grant_permission) { _, _ ->
                audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
            .show()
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

    companion object {
        private const val SPACE_LONG_PRESS_KEY = "space_long_press_behavior"
    }
}
