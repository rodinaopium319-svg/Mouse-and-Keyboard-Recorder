package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.view.KeyEvent
import com.example.data.model.ConnectedKeyboardInfo
import com.example.data.model.DurationUnit
import com.example.data.model.KeyShortcutBinding
import com.example.data.model.MacroPlaybackSettings
import com.example.data.model.MacroRecording
import com.example.data.model.PlaybackBenchmarkMetrics
import com.example.data.model.PlaybackStatus
import com.example.data.model.RecorderStatus
import com.example.data.model.RepeatMode
import com.example.data.model.ShortcutAction
import com.example.data.model.TimingMode
import com.example.engine.KeyboardKeyMapper
import com.example.ui.components.WindowsButton
import com.example.ui.components.WindowsCheckbox
import com.example.ui.components.WindowsDropdownBox
import com.example.ui.components.WindowsGroupBox
import com.example.ui.components.WindowsNumericUpDown
import com.example.ui.components.WindowsRadioButton
import com.example.ui.components.WindowsTextBox
import com.example.ui.components.WindowsTitleBar
import com.example.ui.components.WindowsTrackBar
import com.example.ui.theme.WinPalette

@Composable
fun MainRecorderScreen(
    recordings: List<MacroRecording>,
    selectedRecordingId: String?,
    activeRecording: MacroRecording,
    settings: MacroPlaybackSettings,
    recorderStatus: RecorderStatus,
    playbackStatus: PlaybackStatus,
    statusText: String,
    benchmarkMetrics: PlaybackBenchmarkMetrics = PlaybackBenchmarkMetrics(),
    shortcuts: Map<ShortcutAction, KeyShortcutBinding>,
    connectedKeyboards: List<ConnectedKeyboardInfo>,
    accessibilityConnected: Boolean,
    overlayPermissionGranted: Boolean,
    fastImeEnabled: Boolean = false,
    fastImeSelected: Boolean = false,
    inAppCaptureText: String,
    inAppPlaybackPreviewText: String,
    onSelectRecording: (String) -> Unit,
    onCreateNew: () -> Unit,
    onSaveRecording: () -> Unit,
    onRenameRecording: (MacroRecording) -> Unit,
    onDeleteRecording: (MacroRecording) -> Unit,
    onImportRecording: () -> Unit,
    onExportRecording: () -> Unit,
    onExportWindowsBinary: (Int) -> Unit,
    onOpenEditor: () -> Unit,
    onOpenOptions: () -> Unit,
    onOpenShortcuts: () -> Unit,
    onOpenSystemGuide: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenImeSettings: () -> Unit = {},
    onShowImePicker: () -> Unit = {},
    onRecordToggle: () -> Unit,
    onPauseResumeRecord: () -> Unit,
    onStopAll: () -> Unit,
    onPlayOnce: () -> Unit,
    onPauseResumePlay: () -> Unit,
    onRepeatClick: () -> Unit,
    onUpdateSettings: ((MacroPlaybackSettings) -> MacroPlaybackSettings) -> Unit,
    onUpdateTimingMode: (TimingMode) -> Unit,
    onUpdateSpeedSlider: (Float) -> Unit,
    onUpdateSpeedMultiplierX: (Float?) -> Unit = {},
    onUpdateCustomSpeedMs: (Long?) -> Unit,
    onUpdateSpeedRange: (Long, Long, Long) -> Unit,
    onOpenFloatingExpanded: () -> Unit,
    onOpenFloatingMini: () -> Unit,
    onInAppCaptureTextChange: (String) -> Unit,
    onQuickSpecialKey: (Int, String, String, Int) -> Unit,
    onClearInAppTests: () -> Unit,
    onExitApp: () -> Unit
) {
    var openMenu by remember { mutableStateOf<String?>(null) }
    var unitDropdownExpanded by remember { mutableStateOf(false) }
    var showCapturePad by remember { mutableStateOf(false) }
    var customMsInput by remember(settings.customStepDelayMs, settings.timingMode) {
        mutableStateOf(settings.customStepDelayMs?.toString() ?: "")
    }
    var multiplierInput by remember(settings.speedMultiplierX, settings.timingMode) {
        val m = settings.speedMultiplier()
        val rounded = kotlin.math.round(m).toInt()
        mutableStateOf(
            if (kotlin.math.abs(m - rounded) < 0.05f) rounded.toString()
            else String.format(java.util.Locale.US, "%.1f", m)
        )
    }
    var minMsInput by remember(settings.speedMinMs) { mutableStateOf(settings.speedMinMs.toString()) }
    var maxMsInput by remember(settings.speedMaxMs) { mutableStateOf(settings.speedMaxMs.toString()) }
    var stepMsInput by remember(settings.speedStepMs) { mutableStateOf(settings.speedStepMs.toString()) }

    val recHotkey = shortcuts[ShortcutAction.START_RECORDING]?.displayText ?: "Ctrl + F1"
    val repeatHotkey = shortcuts[ShortcutAction.REPEAT_PLAYBACK]?.displayText ?: "Alt + F3"

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WinPalette.ClientBg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // 1. Classic Windows Title Bar
        WindowsTitleBar(
            title = "Mouse and Keyboard Recorder",
            onMinimizeToMini = onOpenFloatingMini,
            onToggleFloat = onOpenFloatingExpanded,
            onCloseOrExit = onExitApp
        )

        // 2. Classic Windows Top Menu Bar: File | Edit | Tools | Help
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp)
                .background(WinPalette.MenuBarBg)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MenuBarItem(
                label = "File",
                expanded = openMenu == "File",
                onOpen = { openMenu = "File" },
                onDismiss = { openMenu = null }
            ) {
                DropdownMenuItem(text = { Text("New Recording", fontSize = 13.sp) }, onClick = {
                    openMenu = null; onCreateNew()
                })
                DropdownMenuItem(text = { Text("Save Recording", fontSize = 13.sp) }, onClick = {
                    openMenu = null; onSaveRecording()
                })
                DropdownMenuItem(text = { Text("Rename Selected...", fontSize = 13.sp) }, onClick = {
                    openMenu = null; onRenameRecording(activeRecording)
                })
                DropdownMenuItem(text = { Text("Delete Selected", fontSize = 13.sp) }, onClick = {
                    openMenu = null; onDeleteRecording(activeRecording)
                })
                HorizontalDivider()
                DropdownMenuItem(text = { Text("Import Recording (.rsmk / .zip / Base64 / .hex / .json)...", fontSize = 13.sp) }, onClick = {
                    openMenu = null; onImportRecording()
                })
                DropdownMenuItem(text = { Text("Import Windows Recording (.rsmk / .zip / .txt)...", fontSize = 13.sp) }, onClick = {
                    openMenu = null; onImportRecording()
                })
                DropdownMenuItem(text = { Text("Export Android Recording (.rsmk / .json)...", fontSize = 13.sp) }, onClick = {
                    openMenu = null; onExportRecording()
                })
                DropdownMenuItem(text = { Text("Export Windows Binary (.rsmk v2)...", fontSize = 13.sp) }, onClick = {
                    openMenu = null; onExportWindowsBinary(2)
                })
                DropdownMenuItem(text = { Text("Export Windows Binary (.rsmk v1)...", fontSize = 13.sp) }, onClick = {
                    openMenu = null; onExportWindowsBinary(1)
                })
                HorizontalDivider()
                DropdownMenuItem(text = { Text("Exit", fontSize = 13.sp) }, onClick = {
                    openMenu = null; onExitApp()
                })
            }

            MenuBarItem(
                label = "Edit",
                expanded = openMenu == "Edit",
                onOpen = { openMenu = "Edit" },
                onDismiss = { openMenu = null }
            ) {
                DropdownMenuItem(text = { Text("Open Recording Editor", fontSize = 13.sp) }, onClick = {
                    openMenu = null; onOpenEditor()
                })
                DropdownMenuItem(text = { Text("Toggle Keyboard Capture Pad", fontSize = 13.sp) }, onClick = {
                    openMenu = null; showCapturePad = !showCapturePad
                })
                DropdownMenuItem(text = { Text("Clear Capture & Preview Pads", fontSize = 13.sp) }, onClick = {
                    openMenu = null; onClearInAppTests()
                })
            }

            MenuBarItem(
                label = "Tools",
                expanded = openMenu == "Tools",
                onOpen = { openMenu = "Tools" },
                onDismiss = { openMenu = null }
            ) {
                DropdownMenuItem(text = { Text("Options...", fontSize = 13.sp) }, onClick = {
                    openMenu = null; onOpenOptions()
                })
                DropdownMenuItem(text = { Text("Keyboard Shortcuts Settings (OTG)...", fontSize = 13.sp) }, onClick = {
                    openMenu = null; onOpenShortcuts()
                })
                HorizontalDivider()
                DropdownMenuItem(text = { Text("Open Floating Window", fontSize = 13.sp) }, onClick = {
                    openMenu = null; onOpenFloatingExpanded()
                })
                DropdownMenuItem(text = { Text("Switch to Mini Mode", fontSize = 13.sp) }, onClick = {
                    openMenu = null; onOpenFloatingMini()
                })
            }

            MenuBarItem(
                label = "Help",
                expanded = openMenu == "Help",
                onOpen = { openMenu = "Help" },
                onDismiss = { openMenu = null }
            ) {
                DropdownMenuItem(text = { Text("Android Keyboard Permissions & Limits...", fontSize = 13.sp) }, onClick = {
                    openMenu = null; onOpenSystemGuide()
                })
                DropdownMenuItem(text = { Text("Enable Accessibility Service", fontSize = 13.sp) }, onClick = {
                    openMenu = null; onOpenAccessibilitySettings()
                })
                DropdownMenuItem(text = { Text("Grant Overlay Permission", fontSize = 13.sp) }, onClick = {
                    openMenu = null; onOpenOverlaySettings()
                })
            }

            Spacer(Modifier.weight(1f))

            // Quick utility indicators on menu bar right
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(end = 6.dp)
            ) {
                val kbCount = connectedKeyboards.count { it.isExternal }
                if (kbCount > 0) {
                    Row(
                        modifier = Modifier
                            .background(WinPalette.SuccessBg)
                            .border(1.dp, WinPalette.SuccessBorder)
                            .clickable(onClick = onOpenShortcuts)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Keyboard, null, tint = WinPalette.PlayGreen, modifier = Modifier.size(13.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("OTG ($kbCount)", fontSize = 11.sp, color = WinPalette.PlayGreen)
                    }
                }
            }
        }

        HorizontalDivider(color = WinPalette.MenuBorder, thickness = 1.dp)

        // 3. Main Scrollable Windows Client Area
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Permission prompt strip if Accessibility or Overlay is not yet active
            if (!accessibilityConnected || !overlayPermissionGranted) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(WinPalette.WarningBg)
                        .border(1.dp, WinPalette.WarningBorder)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = buildString {
                            if (!accessibilityConnected) append("Enable Accessibility for cross-app typing & OTG hotkeys. ")
                            if (!overlayPermissionGranted) append("Allow Overlay for Floating Window.")
                        }.trim(),
                        fontSize = 11.5.sp,
                        color = WinPalette.TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    if (!accessibilityConnected) {
                        WindowsButton(
                            text = "Accessibility",
                            onClick = onOpenAccessibilitySettings,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 3.dp),
                            modifier = Modifier.height(28.dp)
                        )
                    }
                    if (!overlayPermissionGranted) {
                        WindowsButton(
                            text = "Overlay",
                            onClick = onOpenOverlaySettings,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 3.dp),
                            modifier = Modifier.height(28.dp)
                        )
                    }
                }
            }

            // Top Two-Column Control Section (faithful to Screenshots 1 & 3)
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val isWide = maxWidth >= 480.dp
                if (isWide) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        RepeatOptionsColumn(
                            settings = settings,
                            unitDropdownExpanded = unitDropdownExpanded,
                            onUnitDropdownChange = { unitDropdownExpanded = it },
                            onUpdateSettings = onUpdateSettings,
                            modifier = Modifier.weight(1f)
                        )
                        ActionButtonsColumn(
                            recorderStatus = recorderStatus,
                            playbackStatus = playbackStatus,
                            recHotkey = recHotkey,
                            repeatHotkey = repeatHotkey,
                            onRecordToggle = onRecordToggle,
                            onPauseResumeRecord = onPauseResumeRecord,
                            onStopAll = onStopAll,
                            onPlayOnce = onPlayOnce,
                            onPauseResumePlay = onPauseResumePlay,
                            onRepeatClick = onRepeatClick,
                            onOpenFloatingExpanded = onOpenFloatingExpanded,
                            onOpenFloatingMini = onOpenFloatingMini,
                            modifier = Modifier.width(196.dp)
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            RepeatOptionsColumn(
                                settings = settings,
                                unitDropdownExpanded = unitDropdownExpanded,
                                onUnitDropdownChange = { unitDropdownExpanded = it },
                                onUpdateSettings = onUpdateSettings,
                                modifier = Modifier.weight(1f)
                            )
                            Column(
                                modifier = Modifier.width(142.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                WindowsButton(
                                    text = when (recorderStatus) {
                                        RecorderStatus.IDLE -> "Record ($recHotkey)"
                                        RecorderStatus.RECORDING -> "Stop Rec"
                                        RecorderStatus.RECORDING_PAUSED -> "Resume Rec"
                                    },
                                    onClick = {
                                        if (recorderStatus == RecorderStatus.RECORDING) onStopAll() else onRecordToggle()
                                    },
                                    isPrimary = recorderStatus != RecorderStatus.IDLE,
                                    accentColor = if (recorderStatus != RecorderStatus.IDLE) WinPalette.RecordRed else null,
                                    testTag = "record_button",
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                                    modifier = Modifier.fillMaxWidth().height(38.dp)
                                )
                                WindowsButton(
                                    text = if (playbackStatus != PlaybackStatus.IDLE) "Stop" else "Repeat ($repeatHotkey)",
                                    onClick = {
                                        if (playbackStatus != PlaybackStatus.IDLE) onStopAll() else onRepeatClick()
                                    },
                                    isPrimary = playbackStatus != PlaybackStatus.IDLE,
                                    testTag = "repeat_button",
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                                    modifier = Modifier.fillMaxWidth().height(38.dp)
                                )
                            }
                        }

                        // Compact Windows Transport & Window Bar for Phone Screens
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            WindowsButton(
                                text = "Play",
                                onClick = onPlayOnce,
                                accentColor = WinPalette.PlayGreen,
                                testTag = "play_button",
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            )
                            WindowsButton(
                                text = when {
                                    playbackStatus == PlaybackStatus.PAUSED -> "Resume"
                                    playbackStatus == PlaybackStatus.PLAYING -> "Pause"
                                    recorderStatus == RecorderStatus.RECORDING -> "Pause Rec"
                                    recorderStatus == RecorderStatus.RECORDING_PAUSED -> "Resume Rec"
                                    else -> "Pause"
                                },
                                onClick = {
                                    if (recorderStatus != RecorderStatus.IDLE) onPauseResumeRecord()
                                    else onPauseResumePlay()
                                },
                                enabled = recorderStatus != RecorderStatus.IDLE || playbackStatus != PlaybackStatus.IDLE,
                                testTag = "pause_resume_button",
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            )
                            WindowsButton(
                                text = "Stop",
                                onClick = onStopAll,
                                enabled = recorderStatus != RecorderStatus.IDLE || playbackStatus != PlaybackStatus.IDLE,
                                testTag = "stop_button",
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            )
                            WindowsButton(
                                text = "Float",
                                onClick = onOpenFloatingExpanded,
                                testTag = "float_button",
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            )
                            WindowsButton(
                                text = "Mini",
                                onClick = onOpenFloatingMini,
                                testTag = "mini_button",
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            )
                            WindowsButton(
                                text = "Shortcuts",
                                onClick = onOpenShortcuts,
                                testTag = "shortcuts_button",
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            // Middle GroupBox 1: Delay time between two repeat
            WindowsGroupBox(title = "Delay time between two repeat") {
                WindowsCheckbox(
                    checked = settings.delayBetweenRepeatsEnabled,
                    label = "Set delay time between two repeat",
                    onCheckedChange = { checked ->
                        onUpdateSettings { it.copy(delayBetweenRepeatsEnabled = checked) }
                    },
                    testTag = "delay_between_repeat_checkbox"
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    WindowsNumericUpDown(
                        value = settings.delayHours,
                        onValueChange = { v -> onUpdateSettings { it.copy(delayHours = v) } },
                        range = 0..99,
                        enabled = settings.delayBetweenRepeatsEnabled,
                        width = 64.dp
                    )
                    Text(
                        "hour",
                        fontSize = 13.sp,
                        color = if (settings.delayBetweenRepeatsEnabled) WinPalette.TextPrimary else WinPalette.TextDisabled
                    )
                    WindowsNumericUpDown(
                        value = settings.delayMinutes,
                        onValueChange = { v -> onUpdateSettings { it.copy(delayMinutes = v) } },
                        range = 0..59,
                        enabled = settings.delayBetweenRepeatsEnabled,
                        width = 64.dp
                    )
                    Text(
                        "minute",
                        fontSize = 13.sp,
                        color = if (settings.delayBetweenRepeatsEnabled) WinPalette.TextPrimary else WinPalette.TextDisabled
                    )
                    WindowsNumericUpDown(
                        value = settings.delaySeconds,
                        onValueChange = { v -> onUpdateSettings { it.copy(delaySeconds = v) } },
                        range = 0..59,
                        enabled = settings.delayBetweenRepeatsEnabled,
                        width = 64.dp
                    )
                    Text(
                        "second",
                        fontSize = 13.sp,
                        color = if (settings.delayBetweenRepeatsEnabled) WinPalette.TextPrimary else WinPalette.TextDisabled
                    )
                }
                Spacer(Modifier.height(4.dp))
                WindowsCheckbox(
                    checked = settings.randomDelayEnabled,
                    label = "Delay a random time (delay 0 to the above time)",
                    enabled = settings.delayBetweenRepeatsEnabled,
                    onCheckedChange = { checked ->
                        onUpdateSettings { it.copy(randomDelayEnabled = checked) }
                    }
                )
            }

            // Middle GroupBox 2: Repeat Speed Setting (1X..50X Multiplier + Custom ms)
            WindowsGroupBox(title = "Repeat Speed Setting") {
                val isCustomMode = settings.timingMode == TimingMode.CUSTOM_SPEED || settings.customStepDelayMs != null
                val (normMin, normMax, normStep) = settings.normalizedSpeedRange()
                val stepTicks = ((normMax - normMin) / normStep).toInt().coerceIn(2, 24)
                val midMs = (normMin + normMax) / 2L

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    WindowsRadioButton(
                        selected = !isCustomMode,
                        label = "Multiplier (1X – 50X)",
                        onClick = { onUpdateTimingMode(TimingMode.ORIGINAL_TIMING) },
                        testTag = "timing_original_radio"
                    )
                    WindowsRadioButton(
                        selected = isCustomMode,
                        label = "Custom Speed (ms)",
                        onClick = { onUpdateTimingMode(TimingMode.CUSTOM_SPEED) },
                        testTag = "timing_custom_radio"
                    )
                }

                WindowsTrackBar(
                    value = settings.effectiveSliderPosition(),
                    onValueChange = onUpdateSpeedSlider,
                    leftLabel = if (isCustomMode) "${normMin} ms" else "1X (Tasker)",
                    centerLabel = if (isCustomMode) "${midMs} ms" else "25X",
                    rightLabel = if (isCustomMode) "${normMax} ms" else "50X",
                    tickCount = if (isCustomMode) stepTicks else 24,
                    testTag = "speed_slider"
                )
                Spacer(Modifier.height(6.dp))

                if (!isCustomMode) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Requested: ${settings.speedDisplayLabel()}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = WinPalette.AccentBlue,
                            modifier = Modifier.weight(1f)
                        )
                        Text("Speed X (1-50):", fontSize = 11.sp, color = WinPalette.TextSecondary)
                        WindowsTextBox(
                            value = multiplierInput,
                            onValueChange = { raw ->
                                val clean = raw.filter { it.isDigit() || it == '.' }.take(5)
                                multiplierInput = clean
                                val parsed = clean.toFloatOrNull()
                                if (parsed != null && parsed >= 1.0f) {
                                    onUpdateSpeedMultiplierX(parsed.coerceIn(1.0f, 50.0f))
                                } else if (clean.isEmpty()) {
                                    onUpdateSpeedMultiplierX(1.0f)
                                }
                            },
                            placeholder = "1-50",
                            modifier = Modifier.width(60.dp).height(28.dp),
                            testTag = "speed_multiplier_x_input"
                        )
                        WindowsButton(
                            text = "1X",
                            onClick = {
                                multiplierInput = "1"
                                onUpdateSpeedMultiplierX(1.0f)
                            },
                            enabled = kotlin.math.abs(settings.speedMultiplier() - 1.0f) > 0.05f,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.height(28.dp)
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    // 1X..50X Quick Presets (1X, 2X, 5X, 10X, 20X, 30X, 40X, 48X, 50X)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Presets:", fontSize = 11.sp, color = WinPalette.TextSecondary)
                        MacroPlaybackSettings.SPEED_MULTIPLIER_PRESETS_X.forEach { presetX ->
                            val label = "${presetX.toInt()}X"
                            val active = kotlin.math.abs(settings.speedMultiplier() - presetX) < 0.05f
                            WindowsButton(
                                text = label,
                                onClick = {
                                    multiplierInput = presetX.toInt().toString()
                                    onUpdateSpeedMultiplierX(presetX)
                                },
                                isPrimary = active,
                                contentPadding = PaddingValues(horizontal = 7.dp, vertical = 2.dp),
                                modifier = Modifier.height(26.dp),
                                testTag = "speed_preset_${presetX.toInt()}x"
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Active: ${settings.speedDisplayLabel()}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = WinPalette.AccentBlue,
                            modifier = Modifier.weight(1f)
                        )
                        Text("Custom ms:", fontSize = 11.5.sp, color = WinPalette.TextSecondary)
                        WindowsTextBox(
                            value = customMsInput,
                            onValueChange = { raw ->
                                val clean = raw.filter { it.isDigit() }.take(5)
                                customMsInput = clean
                                val parsed = clean.toLongOrNull()
                                if (parsed != null) {
                                    onUpdateCustomSpeedMs(parsed)
                                } else if (clean.isEmpty()) {
                                    onUpdateCustomSpeedMs(null)
                                }
                            },
                            placeholder = "auto",
                            modifier = Modifier.width(64.dp).height(28.dp),
                            testTag = "custom_speed_ms_input"
                        )
                        WindowsButton(
                            text = "1X Ref",
                            onClick = {
                                customMsInput = ""
                                onUpdateCustomSpeedMs(null)
                            },
                            enabled = true,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.height(28.dp)
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    // Quick Speed Presets (0ms, 1ms, 2ms, 5ms, 10ms, 20ms, 30ms, 50ms, 100ms)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Presets:", fontSize = 11.sp, color = WinPalette.TextSecondary)
                        listOf(0L, 1L, 2L, 5L, 10L, 20L, 30L, 50L, 100L).forEach { preset ->
                            val active = isCustomMode && settings.effectiveCustomDelayMs() == preset
                            WindowsButton(
                                text = "${preset}ms",
                                onClick = {
                                    customMsInput = preset.toString()
                                    onUpdateCustomSpeedMs(preset)
                                },
                                isPrimary = active,
                                contentPadding = PaddingValues(horizontal = 7.dp, vertical = 2.dp),
                                modifier = Modifier.height(26.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    // Customizable TrackBar Range (Start ms, End ms, Step ms)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Range Start:", fontSize = 11.sp, color = WinPalette.TextSecondary)
                        WindowsTextBox(
                            value = minMsInput,
                            onValueChange = { raw ->
                                val clean = raw.filter { it.isDigit() }.take(5)
                                minMsInput = clean
                                clean.toLongOrNull()?.let { startVal ->
                                    onUpdateSpeedRange(startVal, settings.speedMaxMs, settings.speedStepMs)
                                }
                            },
                            modifier = Modifier.width(50.dp).height(26.dp),
                            testTag = "trackbar_start_ms_input"
                        )
                        Text("End:", fontSize = 11.sp, color = WinPalette.TextSecondary)
                        WindowsTextBox(
                            value = maxMsInput,
                            onValueChange = { raw ->
                                val clean = raw.filter { it.isDigit() }.take(5)
                                maxMsInput = clean
                                clean.toLongOrNull()?.let { endVal ->
                                    onUpdateSpeedRange(settings.speedMinMs, endVal, settings.speedStepMs)
                                }
                            },
                            modifier = Modifier.width(56.dp).height(26.dp),
                            testTag = "trackbar_end_ms_input"
                        )
                        Text("Step:", fontSize = 11.sp, color = WinPalette.TextSecondary)
                        WindowsTextBox(
                            value = stepMsInput,
                            onValueChange = { raw ->
                                val clean = raw.filter { it.isDigit() }.take(4)
                                stepMsInput = clean
                                clean.toLongOrNull()?.let { stepVal ->
                                    onUpdateSpeedRange(settings.speedMinMs, settings.speedMaxMs, stepVal)
                                }
                            },
                            modifier = Modifier.width(46.dp).height(26.dp),
                            testTag = "trackbar_step_ms_input"
                        )
                    }
                    if (settings.effectiveCustomDelayMs() == 0L) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "0ms skips software wait completely and dispatches character-by-character at max Android IPC speed.",
                            fontSize = 10.5.sp,
                            color = WinPalette.TextSecondary
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                }

                // Unified Requested vs Measured Speed & Duration Telemetry Box (1-by-1 mode)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.White)
                        .border(1.dp, WinPalette.GroupBoxBorder)
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    val reqText = if (isCustomMode) {
                        settings.speedDisplayLabel()
                    } else {
                        settings.formatMultiplierLabel(
                            if (benchmarkMetrics.isRunning || benchmarkMetrics.lastPassTimestampMs > 0L)
                                benchmarkMetrics.requestedMultiplierX
                            else settings.speedMultiplier()
                        )
                    }
                    val measText = if (benchmarkMetrics.actualAchievedMultiplierX > 0f || benchmarkMetrics.avgMsPerKey > 0f) {
                        String.format(
                            java.util.Locale.US,
                            "%.2fX (%.2fms/key)",
                            benchmarkMetrics.actualAchievedMultiplierX,
                            benchmarkMetrics.avgMsPerKey
                        )
                    } else {
                        "— (Run Play to measure)"
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Requested: $reqText",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = WinPalette.AccentBlue
                        )
                        Text(
                            text = "Measured: $measText",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = WinPalette.PlayGreen
                        )
                    }
                    if (benchmarkMetrics.lastPassTimestampMs > 0L || benchmarkMetrics.isRunning) {
                        Text(
                            text = "Actual: ${benchmarkMetrics.actualElapsedMs}ms | Target: ${benchmarkMetrics.expectedTargetDurationMs}ms | 1X Ref: ${benchmarkMetrics.reference1xDurationMs}ms (${benchmarkMetrics.completedCommands}/${benchmarkMetrics.totalCommands} keys)",
                            fontSize = 10.5.sp,
                            color = WinPalette.TextSecondary
                        )
                        Text(
                            text = "Path: ${benchmarkMetrics.executionPathLabel} • Graphemes: ${benchmarkMetrics.graphemeUnitsExecuted} • Sent: ${benchmarkMetrics.messagesSentCount} • IME IPCs: ${benchmarkMetrics.imeCallCount} | Acc IPCs: ${benchmarkMetrics.accessibilityCallCount}",
                            fontSize = 10.5.sp,
                            color = WinPalette.TextPrimary
                        )
                        benchmarkMetrics.stoppedReason?.let { stopMsg ->
                            Text(
                                text = stopMsg,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = WinPalette.RecordRed
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = when {
                                fastImeSelected -> "Headless Fast IME: ACTIVE (Zero-UI 1-by-1 keystrokes)"
                                fastImeEnabled -> "Headless Fast IME: Enabled (Switch keyboard for max 1-by-1 speed)"
                                else -> "Optional: Enable Headless Fast IME for max 1-by-1 speed"
                            },
                            fontSize = 10.sp,
                            color = if (fastImeSelected) WinPalette.PlayGreen else WinPalette.TextSecondary,
                            modifier = Modifier.weight(1f)
                        )
                        if (!fastImeSelected) {
                            WindowsButton(
                                text = if (fastImeEnabled) "Switch IME" else "Enable IME",
                                onClick = if (fastImeEnabled) onShowImePicker else onOpenImeSettings,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 1.dp),
                                modifier = Modifier.height(22.dp)
                            )
                        }
                    }
                }
            }

            // Keyboard Capture & Live Test Pad (auto-opens during recording or via toggle)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                WindowsButton(
                    text = if (showCapturePad || recorderStatus != RecorderStatus.IDLE) "Hide Keyboard Pad" else "Keyboard Capture & Test Pad",
                    onClick = { showCapturePad = !showCapturePad },
                    testTag = "toggle_capture_pad_btn",
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(32.dp)
                )
                WindowsButton(
                    text = "Edit Commands (${activeRecording.commands.size})",
                    onClick = onOpenEditor,
                    isPrimary = true,
                    testTag = "open_editor_btn",
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(32.dp)
                )
                Spacer(Modifier.weight(1f))
                WindowsButton(
                    text = "Options",
                    onClick = onOpenOptions,
                    testTag = "options_btn",
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(32.dp)
                )
            }

            if (showCapturePad || recorderStatus != RecorderStatus.IDLE) {
                WindowsGroupBox(title = "Keyboard Recording & Live Playback Pad (Arabic / English / Symbols)") {
                    Text(
                        text = if (recorderStatus == RecorderStatus.RECORDING) {
                            "Type below using soft keyboard or external OTG/Bluetooth keyboard to record keystrokes & timings:"
                        } else {
                            "Press Record to capture typing below, or press Play/Repeat to test output:"
                        },
                        fontSize = 11.5.sp,
                        color = WinPalette.TextSecondary
                    )
                    Spacer(Modifier.height(4.dp))
                    WindowsTextBox(
                        value = inAppCaptureText,
                        onValueChange = onInAppCaptureTextChange,
                        singleLine = false,
                        placeholder = "Type English, العربية, numbers, or symbols here...",
                        modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
                        testTag = "in_app_capture_input"
                    )
                    Spacer(Modifier.height(6.dp))
                    // Quick Special Keys bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val quickKeys = listOf(
                            Triple(KeyEvent.KEYCODE_ENTER, "Enter", "\n"),
                            Triple(KeyEvent.KEYCODE_SPACE, "Space", " "),
                            Triple(KeyEvent.KEYCODE_TAB, "Tab", "\t"),
                            Triple(KeyEvent.KEYCODE_DEL, "Backspace", ""),
                            Triple(KeyEvent.KEYCODE_DPAD_LEFT, "←", ""),
                            Triple(KeyEvent.KEYCODE_DPAD_UP, "↑", ""),
                            Triple(KeyEvent.KEYCODE_DPAD_DOWN, "↓", ""),
                            Triple(KeyEvent.KEYCODE_DPAD_RIGHT, "→", ""),
                            Triple(KeyEvent.KEYCODE_MOVE_HOME, "Home", ""),
                            Triple(KeyEvent.KEYCODE_MOVE_END, "End", "")
                        )
                        quickKeys.forEach { (code, label, textVal) ->
                            WindowsButton(
                                text = label,
                                onClick = { onQuickSpecialKey(code, label, textVal, 0) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 3.dp),
                                modifier = Modifier.height(28.dp)
                            )
                        }
                        WindowsButton(
                            text = "Ctrl+C",
                            onClick = { onQuickSpecialKey(KeyEvent.KEYCODE_C, "Ctrl + C", "", KeyboardKeyMapper.MOD_CTRL) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 3.dp),
                            modifier = Modifier.height(28.dp)
                        )
                        WindowsButton(
                            text = "Ctrl+V",
                            onClick = { onQuickSpecialKey(KeyEvent.KEYCODE_V, "Ctrl + V", "", KeyboardKeyMapper.MOD_CTRL) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 3.dp),
                            modifier = Modifier.height(28.dp)
                        )
                    }
                    if (inAppPlaybackPreviewText.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text("Live Playback Output:", fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = WinPalette.PlayGreen)
                        Text(
                            text = inAppPlaybackPreviewText,
                            fontSize = 12.5.sp,
                            color = WinPalette.TextPrimary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(WinPalette.SuccessBg)
                                .border(1.dp, WinPalette.SuccessBorder)
                                .padding(6.dp)
                        )
                    }
                }
            }

            // Bottom DataGrid Table (matching Screenshot 3: Record Name | Record Location)
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    WindowsButton(
                        text = "New",
                        onClick = onCreateNew,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.height(28.dp)
                    )
                    WindowsButton(
                        text = "Save",
                        onClick = onSaveRecording,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.height(28.dp)
                    )
                    WindowsButton(
                        text = "Rename",
                        onClick = { onRenameRecording(activeRecording) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.height(28.dp)
                    )
                    WindowsButton(
                        text = "Delete",
                        onClick = { onDeleteRecording(activeRecording) },
                        enabled = recordings.isNotEmpty(),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.height(28.dp)
                    )
                    Spacer(Modifier.weight(1f))
                    WindowsButton(
                        text = "Import",
                        onClick = onImportRecording,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.height(28.dp)
                    )
                    WindowsButton(
                        text = "Export",
                        onClick = onExportRecording,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.height(28.dp)
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(176.dp)
                        .background(WinPalette.InputBg)
                        .border(1.dp, WinPalette.TableOuterBorder)
                ) {
                    // Table Header
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(26.dp)
                            .background(WinPalette.TableHeaderBg)
                            .border(width = 0.5.dp, color = WinPalette.TableHeaderBorder),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Record Name",
                            fontSize = 12.sp,
                            color = WinPalette.TextPrimary,
                            modifier = Modifier.weight(0.38f).padding(horizontal = 8.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Box(Modifier.width(1.dp).fillMaxHeight().background(WinPalette.TableHeaderBorder))
                        Text(
                            text = "Record Location",
                            fontSize = 12.sp,
                            color = WinPalette.TextPrimary,
                            modifier = Modifier.weight(0.62f).padding(horizontal = 8.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (recordings.isEmpty()) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "No recordings yet. Tap Record or New.",
                                fontSize = 12.5.sp,
                                color = WinPalette.TextDisabled
                            )
                        }
                    } else {
                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                            items(recordings, key = { it.id }) { rec ->
                                val isSelected = rec.id == selectedRecordingId
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(if (isSelected) WinPalette.AccentBlue else Color.White)
                                        .clickable { onSelectRecording(rec.id) }
                                        .padding(vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${rec.name} (${rec.commands.size})",
                                        fontSize = 12.5.sp,
                                        color = if (isSelected) Color.White else WinPalette.TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(0.38f).padding(horizontal = 8.dp)
                                    )
                                    Text(
                                        text = rec.locationPath,
                                        fontSize = 12.sp,
                                        color = if (isSelected) Color.White else WinPalette.TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(0.62f).padding(horizontal = 8.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. Classic Windows Status Bar at Bottom
        HorizontalDivider(color = WinPalette.GroupBoxBorder)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(WinPalette.ClientBg)
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val ledColor = when {
                recorderStatus == RecorderStatus.RECORDING -> WinPalette.RecordRed
                recorderStatus == RecorderStatus.RECORDING_PAUSED -> WinPalette.PauseAmber
                playbackStatus == PlaybackStatus.PLAYING -> WinPalette.PlayGreen
                playbackStatus == PlaybackStatus.PAUSED -> WinPalette.PauseAmber
                else -> WinPalette.AccentBlue
            }
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(ledColor)
            )
            Text(
                text = statusText,
                fontSize = 11.5.sp,
                color = WinPalette.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = when {
                    fastImeSelected -> "IME: ACTIVE"
                    fastImeEnabled -> "IME: READY"
                    else -> "IME: OFF"
                },
                fontSize = 11.sp,
                color = when {
                    fastImeSelected -> WinPalette.PlayGreen
                    fastImeEnabled -> WinPalette.PauseAmber
                    else -> WinPalette.TextSecondary
                },
                fontWeight = FontWeight.Medium,
                modifier = Modifier.clickable(
                    onClick = if (fastImeEnabled) onShowImePicker else onOpenImeSettings
                )
            )
            Text(
                text = if (accessibilityConnected) "Service: ON" else "Service: OFF",
                fontSize = 11.sp,
                color = if (accessibilityConnected) WinPalette.PlayGreen else WinPalette.RecordRed,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.clickable(onClick = onOpenAccessibilitySettings)
            )
        }
    }
}

@Composable
private fun MenuBarItem(
    label: String,
    expanded: Boolean,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    Box {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .background(if (expanded) WinPalette.ButtonHoverBg else Color.Transparent)
                .clickable(onClick = onOpen)
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                fontSize = 13.sp,
                color = WinPalette.TextPrimary
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismiss,
            modifier = Modifier.background(Color.White)
        ) {
            content()
        }
    }
}

@Composable
private fun RepeatOptionsColumn(
    settings: MacroPlaybackSettings,
    unitDropdownExpanded: Boolean,
    onUnitDropdownChange: (Boolean) -> Unit,
    onUpdateSettings: ((MacroPlaybackSettings) -> MacroPlaybackSettings) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        WindowsRadioButton(
            selected = settings.repeatMode == RepeatMode.ONCE,
            label = "Repeat once",
            onClick = { onUpdateSettings { it.copy(repeatMode = RepeatMode.ONCE) } },
            testTag = "repeat_once_radio"
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            WindowsRadioButton(
                selected = settings.repeatMode == RepeatMode.COUNT,
                label = "Repeat",
                onClick = { onUpdateSettings { it.copy(repeatMode = RepeatMode.COUNT) } },
                testTag = "repeat_count_radio"
            )
            WindowsNumericUpDown(
                value = settings.repeatCount,
                onValueChange = { v -> onUpdateSettings { it.copy(repeatCount = v) } },
                range = 1..9999,
                enabled = settings.repeatMode == RepeatMode.COUNT,
                width = 66.dp
            )
            Text("times", fontSize = 13.sp, color = WinPalette.TextPrimary)
        }

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            WindowsRadioButton(
                selected = settings.repeatMode == RepeatMode.DURATION,
                label = "Repeat for",
                onClick = { onUpdateSettings { it.copy(repeatMode = RepeatMode.DURATION) } },
                testTag = "repeat_duration_radio"
            )
            WindowsNumericUpDown(
                value = settings.repeatDurationValue,
                onValueChange = { v -> onUpdateSettings { it.copy(repeatDurationValue = v) } },
                range = 1..9999,
                enabled = settings.repeatMode == RepeatMode.DURATION,
                width = 62.dp
            )
            WindowsDropdownBox(
                selectedLabel = settings.repeatDurationUnit.label,
                options = DurationUnit.entries.map { it.label },
                onSelect = { idx ->
                    val unit = DurationUnit.entries[idx]
                    onUpdateSettings { it.copy(repeatDurationUnit = unit) }
                },
                expanded = unitDropdownExpanded,
                onExpandedChange = onUnitDropdownChange,
                enabled = settings.repeatMode == RepeatMode.DURATION,
                width = 86.dp
            )
            Text("time", fontSize = 13.sp, color = WinPalette.TextPrimary)
        }

        WindowsRadioButton(
            selected = settings.repeatMode == RepeatMode.CONTINUOUS,
            label = "Repeat continuously (until Stop)",
            onClick = { onUpdateSettings { it.copy(repeatMode = RepeatMode.CONTINUOUS) } },
            testTag = "repeat_continuous_radio"
        )

        Spacer(Modifier.height(2.dp))

        WindowsCheckbox(
            checked = settings.optimizeSpeed,
            label = "Optimize repeating speed",
            onCheckedChange = { checked -> onUpdateSettings { it.copy(optimizeSpeed = checked) } }
        )
        WindowsCheckbox(
            checked = settings.stopPlaybackWhenFinished,
            label = "Stop playback when repeating finished",
            onCheckedChange = { checked -> onUpdateSettings { it.copy(stopPlaybackWhenFinished = checked) } }
        )
        WindowsCheckbox(
            checked = settings.doNotActivateWindowWhenStopped,
            label = "Do not activate this window when repeating stopped",
            onCheckedChange = { checked -> onUpdateSettings { it.copy(doNotActivateWindowWhenStopped = checked) } }
        )
    }
}

@Composable
private fun ActionButtonsColumn(
    recorderStatus: RecorderStatus,
    playbackStatus: PlaybackStatus,
    recHotkey: String,
    repeatHotkey: String,
    onRecordToggle: () -> Unit,
    onPauseResumeRecord: () -> Unit,
    onStopAll: () -> Unit,
    onPlayOnce: () -> Unit,
    onPauseResumePlay: () -> Unit,
    onRepeatClick: () -> Unit,
    onOpenFloatingExpanded: () -> Unit,
    onOpenFloatingMini: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        WindowsButton(
            text = when (recorderStatus) {
                RecorderStatus.IDLE -> "Record ($recHotkey)"
                RecorderStatus.RECORDING -> "Stop Recording"
                RecorderStatus.RECORDING_PAUSED -> "Resume Recording"
            },
            onClick = {
                if (recorderStatus == RecorderStatus.RECORDING) onStopAll() else onRecordToggle()
            },
            isPrimary = true,
            accentColor = if (recorderStatus != RecorderStatus.IDLE) WinPalette.RecordRed else null,
            testTag = "record_button_wide",
            modifier = Modifier.fillMaxWidth().height(42.dp)
        )
        WindowsButton(
            text = if (playbackStatus != PlaybackStatus.IDLE) "Stop Playback" else "Repeat ($repeatHotkey)",
            onClick = {
                if (playbackStatus != PlaybackStatus.IDLE) onStopAll() else onRepeatClick()
            },
            testTag = "repeat_button_wide",
            modifier = Modifier.fillMaxWidth().height(42.dp)
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            WindowsButton(
                text = "Play",
                onClick = onPlayOnce,
                accentColor = WinPalette.PlayGreen,
                modifier = Modifier.weight(1f)
            )
            WindowsButton(
                text = when {
                    playbackStatus == PlaybackStatus.PAUSED -> "Resume"
                    playbackStatus == PlaybackStatus.PLAYING -> "Pause"
                    recorderStatus == RecorderStatus.RECORDING -> "Pause"
                    recorderStatus == RecorderStatus.RECORDING_PAUSED -> "Resume"
                    else -> "Pause"
                },
                onClick = {
                    if (recorderStatus != RecorderStatus.IDLE) onPauseResumeRecord() else onPauseResumePlay()
                },
                enabled = recorderStatus != RecorderStatus.IDLE || playbackStatus != PlaybackStatus.IDLE,
                modifier = Modifier.weight(1f)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            WindowsButton(
                text = "Floating",
                onClick = onOpenFloatingExpanded,
                modifier = Modifier.weight(1f)
            )
            WindowsButton(
                text = "Mini Mode",
                onClick = onOpenFloatingMini,
                modifier = Modifier.weight(1f)
            )
        }
    }
}
