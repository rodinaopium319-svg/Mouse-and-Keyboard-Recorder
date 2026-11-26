package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.R
import com.example.data.model.KeyActionType
import com.example.data.model.WindowsKeyboardLayout
import com.example.engine.ImportFileOutcome
import com.example.ui.components.WindowsButton
import com.example.ui.components.WindowsGroupBox
import com.example.ui.components.WindowsRadioButton
import com.example.ui.components.WindowsTextBox
import com.example.ui.localizedLabel
import com.example.ui.localizedRsmkErrorOrHint
import com.example.ui.localizedSourceContainer
import com.example.ui.theme.WinPalette

@Composable
fun SystemGuideDialog(
    accessibilityConnected: Boolean,
    overlayPermissionGranted: Boolean,
    fastImeEnabled: Boolean = false,
    fastImeSelected: Boolean = false,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenImeSettings: () -> Unit = {},
    onShowImePicker: () -> Unit = {},
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = WinPalette.ClientBg,
            border = BorderStroke(1.dp, WinPalette.TableOuterBorder)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .background(WinPalette.TitleBarBg)
                        .padding(start = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(stringResource(R.string.guide_title), fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Box(
                        modifier = Modifier.size(34.dp).clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Close, stringResource(R.string.action_close), modifier = Modifier.size(15.dp))
                    }
                }
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    WindowsGroupBox(title = stringResource(R.string.guide_sec1_title)) {
                        Text(
                            text = stringResource(R.string.guide_sec1_body),
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            color = WinPalette.TextPrimary
                        )
                    }

                    WindowsGroupBox(title = stringResource(R.string.guide_sec2_title)) {
                        Text(
                            text = stringResource(R.string.guide_sec2_body),
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            color = WinPalette.TextPrimary
                        )
                    }

                    WindowsGroupBox(title = stringResource(R.string.guide_sec3_title)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            val accState = if (accessibilityConnected) {
                                stringResource(R.string.state_enabled_upper)
                            } else {
                                stringResource(R.string.state_disabled_upper)
                            }
                            Text(
                                text = stringResource(R.string.guide_acc_status, accState),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (accessibilityConnected) WinPalette.PlayGreen else WinPalette.RecordRed
                            )
                            WindowsButton(stringResource(R.string.btn_open_settings), onClick = onOpenAccessibilitySettings)
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            val overlayState = if (overlayPermissionGranted) {
                                stringResource(R.string.state_granted_upper)
                            } else {
                                stringResource(R.string.state_not_granted_upper)
                            }
                            Text(
                                text = stringResource(R.string.guide_overlay_status, overlayState),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (overlayPermissionGranted) WinPalette.PlayGreen else WinPalette.RecordRed
                            )
                            WindowsButton(stringResource(R.string.btn_grant_overlay), onClick = onOpenOverlaySettings)
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = when {
                                    fastImeSelected -> stringResource(R.string.guide_ime_active)
                                    fastImeEnabled -> stringResource(R.string.guide_ime_enabled)
                                    else -> stringResource(R.string.guide_ime_disabled)
                                },
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = when {
                                    fastImeSelected -> WinPalette.PlayGreen
                                    fastImeEnabled -> WinPalette.PauseAmber
                                    else -> WinPalette.TextSecondary
                                }
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (!fastImeEnabled) {
                                    WindowsButton(stringResource(R.string.btn_enable_ime), onClick = onOpenImeSettings)
                                } else {
                                    WindowsButton(stringResource(R.string.btn_switch_keyboard), onClick = onShowImePicker)
                                }
                            }
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        WindowsButton(stringResource(R.string.action_close), onClick = onDismiss, isPrimary = true, modifier = Modifier.width(90.dp))
                    }
                }
            }
        }
    }
}

@Composable
fun WindowsRsmkCompatibilityDialog(
    detectedFile: ImportFileOutcome.WindowsNativeRsmkDetected?,
    onSelectSampleFile: () -> Unit,
    onDismiss: () -> Unit
) {
    val clipboardManager = androidx.compose.ui.platform.LocalClipboardManager.current
    var copiedBanner by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = WinPalette.ClientBg,
            border = BorderStroke(1.dp, WinPalette.TableOuterBorder)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .background(WinPalette.TitleBarBg)
                        .padding(start = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(stringResource(R.string.rsmk_inspector_title), fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Box(
                        modifier = Modifier.size(34.dp).clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Close, stringResource(R.string.action_close), modifier = Modifier.size(15.dp))
                    }
                }
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (detectedFile != null) {
                        val localizedHint = localizedRsmkErrorOrHint(detectedFile.structuralHint)
                        WindowsGroupBox(title = stringResource(R.string.rsmk_inspector_readonly_group)) {
                            Text(
                                text = stringResource(R.string.rsmk_inspector_file, detectedFile.fileName, detectedFile.byteSize),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = WinPalette.AccentBlue
                            )
                            Text(
                                text = stringResource(R.string.rsmk_inspector_structure, localizedHint),
                                fontSize = 11.5.sp,
                                color = WinPalette.TextPrimary
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(stringResource(R.string.rsmk_inspector_hex_label), fontSize = 11.sp, color = WinPalette.TextSecondary)
                            Text(
                                text = detectedFile.fullHexDump.ifEmpty { detectedFile.hexHeader },
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                color = WinPalette.TextPrimary,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color.White)
                                    .border(1.dp, WinPalette.InputBorder)
                                    .padding(6.dp)
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                WindowsButton(
                                    text = if (copiedBanner) stringResource(R.string.rsmk_inspector_copied) else stringResource(R.string.rsmk_inspector_copy),
                                    onClick = {
                                        val report = buildString {
                                            appendLine("File: ${detectedFile.fileName}")
                                            appendLine("Size: ${detectedFile.byteSize} bytes")
                                            appendLine("Hint: ${detectedFile.structuralHint}")
                                            appendLine(detectedFile.fullHexDump)
                                        }
                                        clipboardManager.setText(androidx.compose.ui.text.AnnotatedString(report))
                                        copiedBanner = true
                                    }
                                )
                            }
                        }
                    }

                    WindowsGroupBox(title = stringResource(R.string.rsmk_inspector_unrecognized_group)) {
                        Text(
                            text = stringResource(R.string.rsmk_inspector_unrecognized_body),
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            color = WinPalette.TextPrimary
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                    ) {
                        WindowsButton(stringResource(R.string.btn_import_another), onClick = onSelectSampleFile)
                        WindowsButton(stringResource(R.string.action_close), onClick = onDismiss, isPrimary = true, modifier = Modifier.width(86.dp))
                    }
                }
            }
        }
    }
}

@Composable
fun WindowsRsmkImportSuccessDialog(
    imported: ImportFileOutcome.WindowsBinaryImported,
    onChangeLayout: (WindowsKeyboardLayout) -> Unit,
    onOpenEditor: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val report = imported.report
    val decodedPreview = remember(imported.recording.commands) {
        buildString {
            for (cmd in imported.recording.commands.take(120)) {
                when (cmd.type) {
                    KeyActionType.TEXT_CHAR -> append(cmd.textValue)
                    KeyActionType.SPECIAL_KEY -> when (cmd.keyCode) {
                        android.view.KeyEvent.KEYCODE_SPACE -> append(' ')
                        android.view.KeyEvent.KEYCODE_ENTER -> append("\n[Enter] ")
                        android.view.KeyEvent.KEYCODE_DEL -> append("[BS]")
                        else -> append("[${cmd.keyLabel}]")
                    }
                    KeyActionType.SHORTCUT -> append("[${cmd.keyLabel}]")
                    KeyActionType.DELAY -> Unit
                }
            }
        }.trim()
    }
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = WinPalette.ClientBg,
            border = BorderStroke(1.dp, WinPalette.TableOuterBorder)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .background(WinPalette.TitleBarBg)
                        .padding(start = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(stringResource(R.string.rsmk_import_title), fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Box(
                        modifier = Modifier.size(34.dp).clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Close, stringResource(R.string.action_close), modifier = Modifier.size(15.dp))
                    }
                }
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    WindowsGroupBox(title = stringResource(R.string.rsmk_import_summary_group)) {
                        val containerText = report.sourceContainer?.let { localizedSourceContainer(context, it) }
                            ?: stringResource(R.string.rsmk_import_direct_binary)
                        val durationSec = String.format(java.util.Locale.US, "%.2f", report.totalOriginalDurationMs / 1000.0)
                        val offsetHex = report.recordsStartOffset.toString(16).uppercase()
                        Text(
                            text = stringResource(
                                R.string.rsmk_import_summary_body,
                                imported.recording.name,
                                containerText,
                                report.fileName,
                                report.formatVersion,
                                report.recordStrideBytes,
                                offsetHex,
                                report.actualByteSize,
                                report.detectedKeyboardLayout.localizedLabel(),
                                report.totalRawRecords,
                                report.keyDownCount,
                                report.keyUpCount,
                                report.convertedCommandCount,
                                report.shortcutCount,
                                report.mouseOrNonKeyboardSkippedCount,
                                durationSec,
                                report.totalOriginalDurationMs
                            ),
                            fontSize = 11.5.sp,
                            lineHeight = 17.sp,
                            color = WinPalette.TextPrimary
                        )
                        if (report.unmappedVirtualKeys.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            val unmappedList = report.unmappedVirtualKeys.joinToString(", ") { "0x${it.toString(16).uppercase()}" }
                            Text(
                                text = stringResource(R.string.rsmk_import_unmapped_vk, unmappedList),
                                fontSize = 11.sp,
                                color = WinPalette.RecordRed
                            )
                        }
                    }

                    if (imported.rawBinaryBytes.isNotEmpty()) {
                        WindowsGroupBox(title = stringResource(R.string.rsmk_import_layout_group)) {
                            Text(
                                text = stringResource(R.string.rsmk_import_layout_hint),
                                fontSize = 11.sp,
                                color = WinPalette.TextSecondary
                            )
                            WindowsRadioButton(
                                selected = report.detectedKeyboardLayout == WindowsKeyboardLayout.ARABIC_101,
                                label = stringResource(R.string.layout_arabic_101),
                                onClick = { onChangeLayout(WindowsKeyboardLayout.ARABIC_101) }
                            )
                            WindowsRadioButton(
                                selected = report.detectedKeyboardLayout == WindowsKeyboardLayout.ENGLISH_US,
                                label = stringResource(R.string.layout_english_us),
                                onClick = { onChangeLayout(WindowsKeyboardLayout.ENGLISH_US) }
                            )
                            if (decodedPreview.isNotEmpty()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = decodedPreview,
                                    fontSize = 12.sp,
                                    color = WinPalette.TextPrimary,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(Color.White)
                                        .border(1.dp, WinPalette.InputBorder)
                                        .padding(6.dp)
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                    ) {
                        WindowsButton(stringResource(R.string.btn_edit_commands), onClick = {
                            onDismiss()
                            onOpenEditor()
                        })
                        WindowsButton(stringResource(R.string.btn_ready_ok), onClick = onDismiss, isPrimary = true)
                    }
                }
            }
        }
    }
}

@Composable
fun RenameRecordingDialog(
    initialName: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = WinPalette.ClientBg,
            border = BorderStroke(1.dp, WinPalette.TableOuterBorder)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.rename_dialog_title), fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                WindowsTextBox(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = stringResource(R.string.rename_dialog_placeholder),
                    modifier = Modifier.fillMaxWidth().height(34.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    WindowsButton(
                        text = stringResource(R.string.action_save),
                        isPrimary = true,
                        onClick = { if (name.isNotBlank()) onConfirm(name.trim()) }
                    )
                    WindowsButton(stringResource(R.string.action_cancel), onClick = onDismiss)
                }
            }
        }
    }
}
