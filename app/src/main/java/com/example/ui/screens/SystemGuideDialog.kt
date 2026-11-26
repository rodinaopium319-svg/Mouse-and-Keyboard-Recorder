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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.data.model.KeyActionType
import com.example.data.model.WindowsKeyboardLayout
import com.example.engine.ImportFileOutcome
import com.example.ui.components.WindowsButton
import com.example.ui.components.WindowsGroupBox
import com.example.ui.components.WindowsRadioButton
import com.example.ui.components.WindowsTextBox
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
                    Text("Permissions & Android Setup Guide", fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Box(
                        modifier = Modifier.size(34.dp).clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Close, "Close", modifier = Modifier.size(15.dp))
                    }
                }
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    WindowsGroupBox(title = "1. Required Permissions") {
                        Text(
                            text = "• Display over other apps (SYSTEM_ALERT_WINDOW): Required for Floating Window & Mini Mode.\n" +
                                "• Accessibility Service (BIND_ACCESSIBILITY_SERVICE): Required for external USB OTG / Bluetooth hotkeys across apps and automated text/key playback in WhatsApp, Telegram, and other apps.\n" +
                                "• Foreground Service + Notifications: Keeps Floating Window & Mini Mode active over other apps.\n" +
                                "• Storage Access Framework (SAF): Used for Import/Export without broad storage permissions.",
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            color = WinPalette.TextPrimary
                        )
                    }

                    WindowsGroupBox(title = "2. Android System Boundaries & Privacy") {
                        Text(
                            text = "• External USB OTG / Bluetooth Keyboards: Hardware KeyEvents & compound hotkeys (e.g. Ctrl+1, Ctrl+F1) are captured across apps when Accessibility is enabled.\n" +
                                "• OS-Reserved Shortcuts: Combos like Alt+Tab, Meta/Win keys, Power, and Volume are intercepted by Android OS before any app.\n" +
                                "• On-Screen Soft Keyboard (IME): Android blocks background apps from keylogging Gboard/IME taps in other apps. Use the app's Capture Pad or Floating Input Pad for soft keyboard recording.\n" +
                                "• WhatsApp & Telegram Playback: Uses Accessibility ACTION_SET_TEXT & ACTION_IME_ENTER (no password fields are ever accessed or recorded).",
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            color = WinPalette.TextPrimary
                        )
                    }

                    WindowsGroupBox(title = "3. Quick Activation Status") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Accessibility Service: ${if (accessibilityConnected) "ENABLED" else "DISABLED"}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (accessibilityConnected) WinPalette.PlayGreen else WinPalette.RecordRed
                            )
                            WindowsButton("Open Settings", onClick = onOpenAccessibilitySettings)
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Display Over Apps: ${if (overlayPermissionGranted) "GRANTED" else "NOT GRANTED"}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (overlayPermissionGranted) WinPalette.PlayGreen else WinPalette.RecordRed
                            )
                            WindowsButton("Grant Overlay", onClick = onOpenOverlaySettings)
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = when {
                                    fastImeSelected -> "Fast Macro IME: ACTIVE"
                                    fastImeEnabled -> "Fast Macro IME: ENABLED"
                                    else -> "Fast Macro IME: DISABLED"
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
                                    WindowsButton("Enable IME", onClick = onOpenImeSettings)
                                } else {
                                    WindowsButton("Switch Keyboard", onClick = onShowImePicker)
                                }
                            }
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        WindowsButton("Close", onClick = onDismiss, isPrimary = true, modifier = Modifier.width(90.dp))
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
                    Text("Windows .rsmk Binary Inspector", fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Box(
                        modifier = Modifier.size(34.dp).clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Close, "Close", modifier = Modifier.size(15.dp))
                    }
                }
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (detectedFile != null) {
                        WindowsGroupBox(title = "Read-Only File Analysis (Original Unmodified)") {
                            Text(
                                text = "File: ${detectedFile.fileName} (${detectedFile.byteSize} bytes)",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = WinPalette.AccentBlue
                            )
                            Text(
                                text = "Structure: ${detectedFile.structuralHint}",
                                fontSize = 11.5.sp,
                                color = WinPalette.TextPrimary
                            )
                            Spacer(Modifier.height(4.dp))
                            Text("Hex Dump (up to 2KB):", fontSize = 11.sp, color = WinPalette.TextSecondary)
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
                                    text = if (copiedBanner) "Copied Hex Report!" else "Copy Hex Report",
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

                    WindowsGroupBox(title = "Unrecognized Binary Variant (No Guessing)") {
                        Text(
                            text = "This file did not match a valid RobotSoft .rsmk (v1/v2) binary, Android JSON, ZIP archive, Base64 .txt, or HEX dump. " +
                                "No fake extension-only conversion was performed and your original file was not altered.\n\n" +
                                "• Supported formats: Windows .rsmk (v1 and v2), .zip archives containing .rsmk, Base64-encoded .txt files, or HEX text dumps.",
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            color = WinPalette.TextPrimary
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                    ) {
                        WindowsButton("Import Another...", onClick = onSelectSampleFile)
                        WindowsButton("Close", onClick = onDismiss, isPrimary = true, modifier = Modifier.width(86.dp))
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
                    Text("Windows .rsmk Imported (Read-Only)", fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Box(
                        modifier = Modifier.size(34.dp).clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Close, "Close", modifier = Modifier.size(15.dp))
                    }
                }
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    WindowsGroupBox(title = "Binary Analysis Summary") {
                        val containerText = report.sourceContainer ?: "Direct Binary .rsmk"
                        val durationSec = "%.2f".format(report.totalOriginalDurationMs / 1000.0)
                        Text(
                            text = "Recording: ${imported.recording.name}\n" +
                                "Source: $containerText (${report.fileName})\n" +
                                "Format: RobotSoft RSMK v${report.formatVersion} (${report.recordStrideBytes}B records @ 0x${report.recordsStartOffset.toString(16).uppercase()}, ${report.actualByteSize} bytes)\n" +
                                "Keyboard Layout: ${report.detectedKeyboardLayout.label}\n" +
                                "Raw Records: ${report.totalRawRecords} (KeyDown=${report.keyDownCount}, KeyUp=${report.keyUpCount})\n" +
                                "Converted Commands: ${report.convertedCommandCount} (Shortcuts=${report.shortcutCount})\n" +
                                "Mouse / Non-Keyboard Skipped: ${report.mouseOrNonKeyboardSkippedCount}\n" +
                                "Original Duration Preserved: ${durationSec}s (${report.totalOriginalDurationMs} ms)",
                            fontSize = 11.5.sp,
                            lineHeight = 17.sp,
                            color = WinPalette.TextPrimary
                        )
                        if (report.unmappedVirtualKeys.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            val unmappedList = report.unmappedVirtualKeys.joinToString(", ") { "0x${it.toString(16).uppercase()}" }
                            Text(
                                text = "Unmapped Windows VK codes skipped: $unmappedList",
                                fontSize = 11.sp,
                                color = WinPalette.RecordRed
                            )
                        }
                    }

                    if (imported.rawBinaryBytes.isNotEmpty()) {
                        WindowsGroupBox(title = "VK Keymap Layout & Decoded Preview") {
                            Text(
                                text = ".rsmk files store Windows physical VK_* codes. Select layout to re-map Arabic or English cleanly:",
                                fontSize = 11.sp,
                                color = WinPalette.TextSecondary
                            )
                            WindowsRadioButton(
                                selected = report.detectedKeyboardLayout == WindowsKeyboardLayout.ARABIC_101,
                                label = "Arabic (101) — العربية",
                                onClick = { onChangeLayout(WindowsKeyboardLayout.ARABIC_101) }
                            )
                            WindowsRadioButton(
                                selected = report.detectedKeyboardLayout == WindowsKeyboardLayout.ENGLISH_US,
                                label = "English (US)",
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
                        WindowsButton("Edit Commands", onClick = {
                            onDismiss()
                            onOpenEditor()
                        })
                        WindowsButton("Ready / OK", onClick = onDismiss, isPrimary = true)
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
                Text("Rename Recording", fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                WindowsTextBox(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = "Recording name...",
                    modifier = Modifier.fillMaxWidth().height(34.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    WindowsButton(
                        text = "Save",
                        isPrimary = true,
                        onClick = { if (name.isNotBlank()) onConfirm(name.trim()) }
                    )
                    WindowsButton("Cancel", onClick = onDismiss)
                }
            }
        }
    }
}
