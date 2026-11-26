package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.R
import com.example.data.model.EnterKeyBehavior
import com.example.data.model.KeyShortcutBinding
import com.example.data.model.MacroPlaybackSettings
import com.example.data.model.ShortcutAction
import com.example.data.model.WindowsKeyboardLayout
import com.example.ui.components.WindowsButton
import com.example.ui.components.WindowsCheckbox
import com.example.ui.components.WindowsGroupBox
import com.example.ui.components.WindowsNumericUpDown
import com.example.ui.components.WindowsRadioButton
import com.example.ui.components.WindowsTextBox
import com.example.ui.localizedKeyBindingDisplayText
import com.example.ui.localizedLabel
import com.example.ui.theme.WinPalette

@Composable
fun OptionsDialog(
    currentSettings: MacroPlaybackSettings,
    shortcuts: Map<ShortcutAction, KeyShortcutBinding>,
    onDismiss: () -> Unit,
    onSave: (MacroPlaybackSettings) -> Unit,
    onOpenShortcutsManager: () -> Unit
) {
    var directoryLabel by remember(currentSettings) { mutableStateOf(currentSettings.recordDirectoryLabel) }
    var doNotStopOnManualKey by remember(currentSettings) { mutableStateOf(currentSettings.doNotStopOnManualKey) }
    var doNotShowProgressWindow by remember(currentSettings) { mutableStateOf(currentSettings.doNotShowProgressWindow) }
    var preStartDelayMs by remember(currentSettings) { mutableStateOf(currentSettings.preStartDelayMs.toInt()) }
    var enterKeyBehavior by remember(currentSettings) { mutableStateOf(currentSettings.enterKeyBehavior) }
    var defaultWindowsLayout by remember(currentSettings) { mutableStateOf(currentSettings.defaultWindowsLayout) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = WinPalette.ClientBg,
            shape = RoundedCornerShape(1.dp),
            border = BorderStroke(1.dp, WinPalette.TableOuterBorder),
            shadowElevation = 10.dp
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Dialog Title Bar matching Screenshots 2 & 4
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .background(WinPalette.TitleBarBg)
                        .padding(start = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.options_title),
                        fontSize = 13.sp,
                        color = WinPalette.TitleBarText,
                        modifier = Modifier.weight(1f)
                    )
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.Close,
                            stringResource(R.string.cd_close_options),
                            modifier = Modifier.size(15.dp),
                            tint = WinPalette.TitleBarText
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // 1. Record Directory GroupBox
                    WindowsGroupBox(title = stringResource(R.string.group_record_directory)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            WindowsTextBox(
                                value = directoryLabel,
                                onValueChange = { directoryLabel = it },
                                modifier = Modifier.weight(1f).height(30.dp),
                                testTag = "options_directory_input"
                            )
                            WindowsButton(
                                text = "...",
                                isPrimary = true,
                                onClick = {
                                    directoryLabel = "Documents/MouseAndKeyboardRecorder/Records"
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                modifier = Modifier.width(42.dp).height(30.dp)
                            )
                        }
                    }

                    // 2. Hotkey Setting GroupBox
                    WindowsGroupBox(title = stringResource(R.string.group_hotkey_setting)) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            val rows = listOf(
                                stringResource(R.string.hotkey_start_recording) to localizedKeyBindingDisplayText(shortcuts[ShortcutAction.START_RECORDING]?.displayText ?: "Ctrl + F1"),
                                stringResource(R.string.hotkey_stop_recording) to localizedKeyBindingDisplayText(shortcuts[ShortcutAction.STOP_RECORDING]?.displayText ?: "Ctrl + F4"),
                                stringResource(R.string.hotkey_start_repeating) to localizedKeyBindingDisplayText(shortcuts[ShortcutAction.REPEAT_PLAYBACK]?.displayText ?: "Alt + F3"),
                                stringResource(R.string.hotkey_stop_repeating) to localizedKeyBindingDisplayText(shortcuts[ShortcutAction.STOP_PLAYBACK]?.displayText ?: "Ctrl + F7"),
                                stringResource(R.string.hotkey_pause_repeating) to localizedKeyBindingDisplayText(shortcuts[ShortcutAction.PAUSE_PLAYBACK]?.displayText ?: "Ctrl + F6")
                            )
                            rows.forEach { (label, hotkey) ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = label,
                                        fontSize = 12.5.sp,
                                        color = WinPalette.TextPrimary,
                                        modifier = Modifier.width(126.dp)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(28.dp)
                                            .background(Color.White)
                                            .border(1.dp, WinPalette.InputBorder)
                                            .clickable { onOpenShortcutsManager() }
                                            .padding(horizontal = 8.dp),
                                        contentAlignment = Alignment.CenterStart
                                    ) {
                                        Text(
                                            text = hotkey,
                                            fontSize = 12.5.sp,
                                            color = WinPalette.TextPrimary
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(2.dp))
                            WindowsButton(
                                text = stringResource(R.string.btn_configure_all_shortcuts),
                                onClick = {
                                    onDismiss()
                                    onOpenShortcutsManager()
                                },
                                isPrimary = true,
                                testTag = "options_open_shortcuts_btn",
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    // 3. Messaging & Windows .rsmk Layout Compatibility
                    WindowsGroupBox(title = stringResource(R.string.group_whatsapp_enter_layout)) {
                        Text(stringResource(R.string.label_enter_key_behavior), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        EnterKeyBehavior.entries.forEach { mode ->
                            WindowsRadioButton(
                                selected = enterKeyBehavior == mode,
                                label = mode.localizedLabel(),
                                onClick = { enterKeyBehavior = mode }
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(stringResource(R.string.label_windows_rsmk_layout), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        WindowsKeyboardLayout.entries.forEach { layout ->
                            WindowsRadioButton(
                                selected = defaultWindowsLayout == layout,
                                label = layout.localizedLabel(),
                                onClick = { defaultWindowsLayout = layout }
                            )
                        }
                    }

                    // 4. General GroupBox (100% keyboard-only, zero mouse options)
                    WindowsGroupBox(title = stringResource(R.string.group_general)) {
                        WindowsCheckbox(
                            checked = doNotStopOnManualKey,
                            label = stringResource(R.string.chk_do_not_stop_manual),
                            onCheckedChange = { doNotStopOnManualKey = it }
                        )
                        WindowsCheckbox(
                            checked = doNotShowProgressWindow,
                            label = stringResource(R.string.chk_do_not_show_progress),
                            onCheckedChange = { doNotShowProgressWindow = it }
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(stringResource(R.string.label_pre_start_delay), fontSize = 12.5.sp, color = WinPalette.TextPrimary)
                            WindowsNumericUpDown(
                                value = preStartDelayMs,
                                onValueChange = { preStartDelayMs = it },
                                range = 0..60_000,
                                width = 84.dp
                            )
                        }
                    }

                    // Bottom OK / Cancel buttons matching Screenshots 2 & 4
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        WindowsButton(
                            text = stringResource(R.string.action_ok),
                            onClick = {
                                onSave(
                                    currentSettings.copy(
                                        recordDirectoryLabel = directoryLabel.ifBlank { "Documents/MouseAndKeyboardRecorder/Records" },
                                        doNotStopOnManualKey = doNotStopOnManualKey,
                                        doNotShowProgressWindow = doNotShowProgressWindow,
                                        preStartDelayMs = preStartDelayMs.toLong(),
                                        enterKeyBehavior = enterKeyBehavior,
                                        defaultWindowsLayout = defaultWindowsLayout
                                    )
                                )
                            },
                            testTag = "options_ok_btn",
                            modifier = Modifier.width(96.dp)
                        )
                        Spacer(Modifier.width(18.dp))
                        WindowsButton(
                            text = stringResource(R.string.action_cancel),
                            onClick = onDismiss,
                            testTag = "options_cancel_btn",
                            modifier = Modifier.width(96.dp)
                        )
                    }
                }
            }
        }
    }
}
