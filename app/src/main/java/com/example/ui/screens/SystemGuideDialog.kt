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
import com.example.engine.ImportFileOutcome
import com.example.ui.components.WindowsButton
import com.example.ui.components.WindowsGroupBox
import com.example.ui.components.WindowsTextBox
import com.example.ui.theme.WinPalette

@Composable
fun SystemGuideDialog(
    accessibilityConnected: Boolean,
    overlayPermissionGranted: Boolean,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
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
                    Text("Windows .rsmk Binary Compatibility", fontSize = 13.sp, modifier = Modifier.weight(1f))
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
                        WindowsGroupBox(title = "Detected Native Windows .rsmk File") {
                            Text(
                                text = "File: ${detectedFile.fileName} (${detectedFile.byteSize} bytes)",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = WinPalette.AccentBlue
                            )
                            Spacer(Modifier.height(4.dp))
                            Text("Header Hex (first 32 bytes):", fontSize = 11.sp, color = WinPalette.TextSecondary)
                            Text(
                                text = detectedFile.hexHeader,
                                fontSize = 10.5.sp,
                                fontFamily = FontFamily.Monospace,
                                color = WinPalette.TextPrimary,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color.White)
                                    .border(1.dp, WinPalette.InputBorder)
                                    .padding(6.dp)
                            )
                            Spacer(Modifier.height(4.dp))
                            Text("ASCII Preview:", fontSize = 11.sp, color = WinPalette.TextSecondary)
                            Text(
                                text = detectedFile.printableSample,
                                fontSize = 10.5.sp,
                                fontFamily = FontFamily.Monospace,
                                color = WinPalette.TextPrimary,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color.White)
                                    .border(1.dp, WinPalette.InputBorder)
                                    .padding(6.dp)
                            )
                        }
                    }

                    WindowsGroupBox(title = "Format Status (No Guessing Policy)") {
                        Text(
                            text = "RobotSoft's native Windows .rsmk format is a closed, undocumented proprietary binary format.\n\n" +
                                "• Android Recordings (.json / Android .rsmk): Fully supported for Import, Edit, Playback, and Export without data loss.\n" +
                                "• Native Windows .rsmk Binary Parser & Exporter: To implement exact, verified binary decoding (stripping mouse events and extracting Windows virtual key codes + millisecond delays) and binary export back to Windows, please upload a real sample .rsmk file created on Windows (e.g. typing 'abc' + Enter).",
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            color = WinPalette.TextPrimary
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                    ) {
                        WindowsButton("Inspect .rsmk File...", onClick = onSelectSampleFile)
                        WindowsButton("Close", onClick = onDismiss, isPrimary = true, modifier = Modifier.width(86.dp))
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
