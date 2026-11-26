package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.R
import com.example.data.model.ConnectedKeyboardInfo
import com.example.data.model.KeyShortcutBinding
import com.example.data.model.KeyTestReport
import com.example.data.model.ShortcutAction
import com.example.data.model.ShortcutCompatibility
import com.example.engine.ShortcutManager
import com.example.ui.components.WindowsButton
import com.example.ui.components.WindowsGroupBox
import com.example.ui.localizedCompatibilityNote
import com.example.ui.localizedConnectionType
import com.example.ui.localizedDescription
import com.example.ui.localizedDeviceName
import com.example.ui.localizedKeyBindingDisplayText
import com.example.ui.localizedModifiersText
import com.example.ui.localizedTitle
import com.example.ui.theme.WinPalette

@Composable
fun ShortcutsSettingsScreen(
    bindings: Map<ShortcutAction, KeyShortcutBinding>,
    connectedKeyboards: List<ConnectedKeyboardInfo>,
    capturingAction: ShortcutAction?,
    conflictWarning: ShortcutManager.ShortcutConflict?,
    testerReport: KeyTestReport,
    accessibilityConnected: Boolean,
    onRefreshDevices: () -> Unit,
    onStartCapture: (ShortcutAction) -> Unit,
    onCancelCapture: () -> Unit,
    onClearShortcut: (ShortcutAction) -> Unit,
    onRestoreDefaults: () -> Unit,
    onConfirmConflictOverwrite: () -> Unit,
    onDismissConflict: () -> Unit,
    onTestExecuteAction: (ShortcutAction) -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WinPalette.ClientBg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Title Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .background(WinPalette.TitleBarBg)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            WindowsButton(
                text = stringResource(R.string.action_back),
                onClick = onBack,
                testTag = "shortcuts_back_btn",
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.shortcuts_title),
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = WinPalette.TitleBarText,
                modifier = Modifier.weight(1f)
            )
            WindowsButton(
                text = stringResource(R.string.shortcuts_restore_defaults),
                onClick = onRestoreDefaults,
                testTag = "shortcuts_restore_defaults_btn",
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            )
        }
        HorizontalDivider(color = WinPalette.MenuBorder)

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // 1. Connected External Keyboard Status (USB OTG / Bluetooth)
            item {
                WindowsGroupBox(title = stringResource(R.string.group_ext_keyboard_status)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Keyboard,
                            contentDescription = null,
                            tint = if (connectedKeyboards.isNotEmpty()) WinPalette.PlayGreen else WinPalette.TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            if (connectedKeyboards.isEmpty()) {
                                Text(
                                    stringResource(R.string.shortcuts_no_ext_kb),
                                    fontSize = 12.5.sp,
                                    color = WinPalette.TextPrimary
                                )
                                Text(
                                    stringResource(R.string.shortcuts_connect_ext_hint),
                                    fontSize = 11.sp,
                                    color = WinPalette.TextSecondary
                                )
                            } else {
                                connectedKeyboards.forEach { kb ->
                                    Text(
                                        text = stringResource(
                                            R.string.kb_name_with_conn,
                                            localizedDeviceName(kb.name),
                                            localizedConnectionType(kb.connectionType)
                                        ),
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = WinPalette.PlayGreen
                                    )
                                }
                            }
                        }
                        WindowsButton(
                            text = stringResource(R.string.action_refresh),
                            onClick = onRefreshDevices,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }

                    if (!accessibilityConnected) {
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(WinPalette.WarningBg)
                                .border(1.dp, WinPalette.WarningBorder)
                                .padding(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.shortcuts_acc_warning),
                                fontSize = 11.5.sp,
                                modifier = Modifier.weight(1f)
                            )
                            WindowsButton(
                                text = stringResource(R.string.action_enable),
                                onClick = onOpenAccessibilitySettings,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }

            // 2. Live Capture Prompt Banner
            if (capturingAction != null) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(WinPalette.ButtonHoverBg)
                            .border(1.5.dp, WinPalette.AccentBlue)
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.shortcuts_listening_banner, capturingAction.localizedTitle()),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = WinPalette.AccentBlue
                            )
                            Text(
                                text = stringResource(R.string.shortcuts_listening_hint),
                                fontSize = 11.5.sp,
                                color = WinPalette.TextPrimary
                            )
                        }
                        WindowsButton(
                            text = stringResource(R.string.action_cancel),
                            onClick = onCancelCapture,
                            testTag = "cancel_capture_btn"
                        )
                    }
                }
            }

            // 3. Live Shortcut Tester Panel
            item {
                WindowsGroupBox(title = stringResource(R.string.group_shortcut_tester)) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        TesterRow(
                            stringResource(R.string.tester_connected_kb),
                            stringResource(
                                R.string.kb_name_with_conn_parens,
                                localizedDeviceName(testerReport.keyboardName),
                                localizedConnectionType(testerReport.connectionType)
                            )
                        )
                        TesterRow(
                            stringResource(R.string.tester_last_key),
                            stringResource(R.string.tester_last_key_value, testerReport.lastKeyLabel, testerReport.lastKeyCode)
                        )
                        TesterRow(
                            stringResource(R.string.tester_modifier_state),
                            localizedModifiersText(testerReport.activeModifiersText)
                        )
                        TesterRow(
                            stringResource(R.string.tester_detected_shortcut),
                            localizedKeyBindingDisplayText(testerReport.detectedComboText),
                            highlight = true
                        )
                        TesterRow(
                            stringResource(R.string.tester_matched_function),
                            testerReport.matchedAction?.localizedTitle() ?: stringResource(R.string.action_none)
                        )
                        if (testerReport.compatibilityNote.isNotEmpty()) {
                            Text(
                                text = localizedCompatibilityNote(testerReport.compatibilityNote),
                                fontSize = 11.sp,
                                color = WinPalette.TextSecondary
                            )
                        }
                        if (testerReport.matchedAction != null) {
                            Spacer(Modifier.height(4.dp))
                            WindowsButton(
                                text = stringResource(R.string.tester_test_trigger, testerReport.matchedAction.localizedTitle()),
                                onClick = { onTestExecuteAction(testerReport.matchedAction) },
                                isPrimary = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }

            // 4. All 12 Assignable Shortcut Functions
            item {
                Text(
                    text = stringResource(R.string.shortcuts_assigned_header),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = WinPalette.TextPrimary,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            items(ShortcutAction.entries, key = { it.name }) { action ->
                val binding = bindings[action] ?: KeyShortcutBinding(action)
                val isListening = capturingAction == action
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(if (isListening) WinPalette.ButtonHoverBg else Color.White)
                        .border(
                            width = if (isListening) 1.5.dp else 1.dp,
                            color = if (isListening) WinPalette.AccentBlue else WinPalette.GroupBoxBorder
                        )
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = action.localizedTitle(),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = WinPalette.TextPrimary
                            )
                            Text(
                                text = action.localizedDescription(),
                                fontSize = 11.sp,
                                color = WinPalette.TextSecondary
                            )
                        }
                        Box(
                            modifier = Modifier
                                .background(WinPalette.ClientBg)
                                .border(1.dp, WinPalette.InputBorder)
                                .padding(horizontal = 8.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = if (isListening) stringResource(R.string.shortcuts_press_key) else localizedKeyBindingDisplayText(binding.displayText),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (binding.keyCode == 0) WinPalette.TextDisabled else WinPalette.AccentBlue
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (binding.compatibility == ShortcutCompatibility.SYSTEM_RESERVED_WARNING) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = stringResource(R.string.cd_compat_warning),
                                tint = WinPalette.PauseAmber,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        Text(
                            text = localizedCompatibilityNote(binding.compatibilityNote),
                            fontSize = 10.5.sp,
                            color = if (binding.compatibility == ShortcutCompatibility.SYSTEM_RESERVED_WARNING) {
                                WinPalette.PauseAmber
                            } else {
                                WinPalette.TextSecondary
                            },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        WindowsButton(
                            text = if (isListening) stringResource(R.string.shortcuts_listening_btn) else stringResource(R.string.shortcuts_assign_btn),
                            onClick = { onStartCapture(action) },
                            isPrimary = isListening,
                            testTag = "assign_${action.name.lowercase()}",
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 3.dp),
                            modifier = Modifier.height(30.dp)
                        )
                        WindowsButton(
                            text = stringResource(R.string.action_clear),
                            onClick = { onClearShortcut(action) },
                            enabled = binding.keyCode != 0,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 3.dp),
                            modifier = Modifier.height(30.dp)
                        )
                    }
                }
            }
        }
    }

    // Conflict Warning Dialog
    conflictWarning?.let { conflict ->
        Dialog(onDismissRequest = onDismissConflict) {
            Surface(
                color = WinPalette.ClientBg,
                border = BorderStroke(1.dp, WinPalette.TableOuterBorder)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.shortcuts_conflict_title),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = WinPalette.RecordRed
                    )
                    Text(
                        text = stringResource(
                            R.string.shortcuts_conflict_body,
                            conflict.displayText,
                            conflict.conflictingAction.localizedTitle(),
                            conflict.targetAction.localizedTitle()
                        ),
                        fontSize = 12.5.sp,
                        color = WinPalette.TextPrimary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        WindowsButton(
                            text = stringResource(R.string.action_reassign),
                            isPrimary = true,
                            onClick = onConfirmConflictOverwrite
                        )
                        WindowsButton(
                            text = stringResource(R.string.action_cancel),
                            onClick = onDismissConflict
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TesterRow(label: String, value: String, highlight: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, fontSize = 12.sp, color = WinPalette.TextSecondary)
        Text(
            text = value,
            fontSize = 12.sp,
            fontWeight = if (highlight) FontWeight.Bold else FontWeight.Medium,
            color = if (highlight) WinPalette.AccentBlue else WinPalette.TextPrimary
        )
    }
}
