package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.FloatingMode
import com.example.data.model.MacroRecording
import com.example.data.model.PlaybackBenchmarkMetrics
import com.example.data.model.PlaybackStatus
import com.example.data.model.RecorderStatus
import com.example.engine.EngineUiEvent
import com.example.engine.ImportFileOutcome
import com.example.ui.localizedRsmkErrorOrHint
import com.example.ui.screens.MainRecorderScreen
import com.example.ui.screens.OptionsDialog
import com.example.ui.screens.RecordingEditorScreen
import com.example.ui.screens.RenameRecordingDialog
import com.example.ui.screens.ShortcutsSettingsScreen
import com.example.ui.screens.SystemGuideDialog
import com.example.ui.screens.WindowsRsmkCompatibilityDialog
import com.example.ui.screens.WindowsRsmkImportSuccessDialog
import com.example.ui.theme.MyApplicationTheme

private enum class ActiveScreen {
    MAIN,
    EDITOR,
    SHORTCUTS
}

class MainActivity : ComponentActivity() {

    private var pendingWindowsRsmkState = mutableStateOf<ImportFileOutcome.WindowsNativeRsmkDetected?>(null)
    private var showWindowsCompatDialogState = mutableStateOf(false)
    private var importedWindowsResultState = mutableStateOf<ImportFileOutcome.WindowsBinaryImported?>(null)

    private val overlayPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        MacroRecorderApplication.engine.refreshSystemPermissions()
        if (Settings.canDrawOverlays(this)) {
            MacroRecorderApplication.engine.setFloatingMode(FloatingMode.EXPANDED)
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        requestOverlayOrStartFloating(FloatingMode.EXPANDED)
    }

    private val importDocumentLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        runCatching {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val rawFileName = resolveFileName(uri)
        val readResult = runCatching {
            contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error(getString(R.string.err_empty_stream))
        }
        val bytes = readResult.getOrElse { err ->
            Toast.makeText(
                this,
                getString(
                    R.string.toast_file_read_error,
                    rawFileName,
                    err.message ?: getString(R.string.err_permission_denied)
                ),
                Toast.LENGTH_LONG
            ).show()
            return@registerForActivityResult
        }
        if (bytes.isEmpty()) {
            Toast.makeText(this, getString(R.string.toast_file_empty, rawFileName), Toast.LENGTH_LONG).show()
            return@registerForActivityResult
        }
        val effectiveName = normalizeFileNameForBytes(rawFileName, bytes)

        when (val outcome = MacroRecorderApplication.engine.inspectAndImportBytes(bytes, effectiveName)) {
            is ImportFileOutcome.AndroidRecordingImported -> {
                Toast.makeText(
                    this,
                    getString(R.string.toast_imported_android, outcome.recording.name, outcome.recording.commands.size),
                    Toast.LENGTH_SHORT
                ).show()
            }
            is ImportFileOutcome.WindowsBinaryImported -> {
                importedWindowsResultState.value = outcome
                Toast.makeText(
                    this,
                    getString(
                        R.string.toast_imported_windows,
                        outcome.report.formatVersion,
                        outcome.recording.name,
                        outcome.report.convertedCommandCount
                    ),
                    Toast.LENGTH_SHORT
                ).show()
            }
            is ImportFileOutcome.WindowsNativeRsmkDetected -> {
                pendingWindowsRsmkState.value = outcome
                showWindowsCompatDialogState.value = true
            }
            is ImportFileOutcome.UnrecognizedFormat -> {
                Toast.makeText(this, localizedRsmkErrorOrHint(this, outcome.reason), Toast.LENGTH_LONG).show()
            }
        }
    }

    private val exportDocumentLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        runCatching {
            val json = MacroRecorderApplication.engine.exportActiveRecordingJson()
            contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(json) }
            Toast.makeText(this, getString(R.string.toast_exported_json), Toast.LENGTH_SHORT).show()
        }.onFailure {
            Toast.makeText(this, getString(R.string.toast_export_failed, it.message ?: ""), Toast.LENGTH_SHORT).show()
        }
    }

    private var pendingWindowsExportVersion: Int = 2

    private val exportWindowsBinaryLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        runCatching {
            val targetVersion = pendingWindowsExportVersion
            val res = MacroRecorderApplication.engine.exportActiveRecordingWindowsBinary(targetVersion)
            contentResolver.openOutputStream(uri)?.use { it.write(res.bytes) }
            Toast.makeText(
                this,
                getString(R.string.toast_exported_binary, targetVersion, res.exportedCommandCount, res.bytes.size),
                Toast.LENGTH_LONG
            ).show()
        }.onFailure {
            Toast.makeText(this, getString(R.string.toast_binary_export_failed, it.message ?: ""), Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val engine = MacroRecorderApplication.engine

        setContent {
            MyApplicationTheme {
                var currentScreen by remember { mutableStateOf(ActiveScreen.MAIN) }
                var showOptionsDialog by remember { mutableStateOf(false) }
                var showSystemGuideDialog by remember { mutableStateOf(false) }
                var renamingRecording by remember { mutableStateOf<MacroRecording?>(null) }

                val recordings by engine.recordings.collectAsStateWithLifecycle()
                val selectedId by engine.selectedRecordingId.collectAsStateWithLifecycle()
                val activeRecording by engine.activeRecording.collectAsStateWithLifecycle()
                val settings by engine.playbackSettings.collectAsStateWithLifecycle()
                val recorderStatus by engine.recorderStatus.collectAsStateWithLifecycle()
                val playbackStatus by engine.playbackStatus.collectAsStateWithLifecycle()
                val statusText by engine.statusText.collectAsStateWithLifecycle()
                val benchmarkMetrics by engine.benchmarkMetrics.collectAsStateWithLifecycle()
                val shortcuts by engine.shortcutManager.bindings.collectAsStateWithLifecycle()
                val connectedKeyboards by engine.shortcutManager.inputMonitor.connectedKeyboards.collectAsStateWithLifecycle()
                val accessibilityConnected by engine.accessibilityConnected.collectAsStateWithLifecycle()
                val overlayGranted by engine.overlayPermissionGranted.collectAsStateWithLifecycle()
                val fastImeEnabled by engine.fastImeEnabled.collectAsStateWithLifecycle()
                val fastImeSelected by engine.fastImeSelected.collectAsStateWithLifecycle()
                val inAppCaptureText by engine.inAppCaptureText.collectAsStateWithLifecycle()
                val inAppPlaybackPreviewText by engine.inAppPlaybackPreviewText.collectAsStateWithLifecycle()

                val capturingAction by engine.shortcutManager.capturingAction.collectAsStateWithLifecycle()
                val conflictWarning by engine.shortcutManager.conflictWarning.collectAsStateWithLifecycle()
                val testerReport by engine.shortcutManager.testerReport.collectAsStateWithLifecycle()

                LaunchedEffect(Unit) {
                    engine.uiEvents.collect { event ->
                        when (event) {
                            is EngineUiEvent.ToastMessage -> {
                                Toast.makeText(this@MainActivity, event.message, Toast.LENGTH_SHORT).show()
                            }
                            EngineUiEvent.RequestOverlayPermission -> {
                                openOverlayPermissionSettings()
                            }
                            EngineUiEvent.OpenMainWindow -> {
                                engine.openMainWindowFromService()
                            }
                        }
                    }
                }

                when (currentScreen) {
                    ActiveScreen.MAIN -> {
                        MainRecorderScreen(
                            recordings = recordings,
                            selectedRecordingId = selectedId,
                            activeRecording = activeRecording,
                            settings = settings,
                            recorderStatus = recorderStatus,
                            playbackStatus = playbackStatus,
                            statusText = statusText,
                            benchmarkMetrics = benchmarkMetrics,
                            shortcuts = shortcuts,
                            connectedKeyboards = connectedKeyboards,
                            accessibilityConnected = accessibilityConnected,
                            overlayPermissionGranted = overlayGranted,
                            fastImeEnabled = fastImeEnabled,
                            fastImeSelected = fastImeSelected,
                            inAppCaptureText = inAppCaptureText,
                            inAppPlaybackPreviewText = inAppPlaybackPreviewText,
                            onSelectRecording = { engine.selectRecording(it) },
                            onCreateNew = { engine.createNewRecording() },
                            onSaveRecording = { engine.saveActiveRecording() },
                            onRenameRecording = { rec -> renamingRecording = rec },
                            onDeleteRecording = { rec -> engine.deleteRecording(rec.id) },
                            onImportRecording = {
                                importDocumentLauncher.launch(
                                    arrayOf(
                                        "*/*",
                                        "application/octet-stream",
                                        "application/zip",
                                        "application/x-zip-compressed",
                                        "application/json",
                                        "text/plain"
                                    )
                                )
                            },
                            onExportRecording = {
                                val fileName = "${activeRecording.name.ifBlank { "macro" }}.rsmk"
                                exportDocumentLauncher.launch(fileName)
                            },
                            onExportWindowsBinary = { version ->
                                pendingWindowsExportVersion = version
                                val suffix = if (version == 1) "_win_v1.rsmk" else "_win.rsmk"
                                val fileName = "${activeRecording.name.ifBlank { "macro" }}$suffix"
                                exportWindowsBinaryLauncher.launch(fileName)
                            },
                            onOpenEditor = { currentScreen = ActiveScreen.EDITOR },
                            onOpenOptions = { showOptionsDialog = true },
                            onOpenShortcuts = { currentScreen = ActiveScreen.SHORTCUTS },
                            onOpenSystemGuide = { showSystemGuideDialog = true },
                            onOpenAccessibilitySettings = { openAccessibilitySettings() },
                            onOpenOverlaySettings = { openOverlayPermissionSettings() },
                            onOpenImeSettings = { openImeSettings() },
                            onShowImePicker = { showImePicker() },
                            onRecordToggle = {
                                when (recorderStatus) {
                                    RecorderStatus.IDLE -> engine.startRecording()
                                    RecorderStatus.RECORDING -> engine.stopRecording()
                                    RecorderStatus.RECORDING_PAUSED -> engine.resumeRecording()
                                }
                            },
                            onPauseResumeRecord = {
                                when (recorderStatus) {
                                    RecorderStatus.RECORDING -> engine.pauseRecording()
                                    RecorderStatus.RECORDING_PAUSED -> engine.resumeRecording()
                                    RecorderStatus.IDLE -> Unit
                                }
                            },
                            onStopAll = {
                                if (recorderStatus != RecorderStatus.IDLE) engine.stopRecording()
                                if (playbackStatus != PlaybackStatus.IDLE) engine.stopPlayback()
                            },
                            onPlayOnce = { engine.playOnce() },
                            onPauseResumePlay = {
                                when (playbackStatus) {
                                    PlaybackStatus.PLAYING -> engine.pausePlayback()
                                    PlaybackStatus.PAUSED -> engine.resumePlayback()
                                    PlaybackStatus.IDLE -> Unit
                                }
                            },
                            onRepeatClick = { engine.startRepeat() },
                            onUpdateSettings = { transform -> engine.updateSettings(transform) },
                            onUpdateTimingMode = { mode -> engine.updateTimingModeLive(mode) },
                            onUpdateSpeedSlider = { pos -> engine.updateSpeedSliderLive(pos) },
                            onUpdateSpeedMultiplierX = { mult -> engine.updateSpeedMultiplierXLive(mult) },
                            onUpdateCustomSpeedMs = { ms -> engine.updateCustomSpeedMsLive(ms) },
                            onUpdateSpeedRange = { minMs, maxMs, stepMs ->
                                engine.updateSpeedRangeLive(minMs, maxMs, stepMs)
                            },
                            onOpenFloatingExpanded = { launchFloatingWithPermissionCheck(FloatingMode.EXPANDED) },
                            onOpenFloatingMini = { launchFloatingWithPermissionCheck(FloatingMode.MINI) },
                            onInAppCaptureTextChange = { text -> engine.updateInAppCaptureText(text) },
                            onQuickSpecialKey = { code, label, txt, mods ->
                                engine.recordQuickSpecialKey(code, label, txt, mods)
                            },
                            onClearInAppTests = { engine.clearInAppTests() },
                            onExitApp = {
                                engine.setFloatingMode(FloatingMode.HIDDEN)
                                finish()
                            }
                        )
                    }
                    ActiveScreen.EDITOR -> {
                        RecordingEditorScreen(
                            recording = activeRecording,
                            onUpdateCommands = { cmds -> engine.updateCommands(cmds) },
                            onBack = { currentScreen = ActiveScreen.MAIN }
                        )
                    }
                    ActiveScreen.SHORTCUTS -> {
                        ShortcutsSettingsScreen(
                            bindings = shortcuts,
                            connectedKeyboards = connectedKeyboards,
                            capturingAction = capturingAction,
                            conflictWarning = conflictWarning,
                            testerReport = testerReport,
                            accessibilityConnected = accessibilityConnected,
                            onRefreshDevices = { engine.shortcutManager.inputMonitor.refreshDevices() },
                            onStartCapture = { action -> engine.shortcutManager.startCapturingFor(action) },
                            onCancelCapture = { engine.shortcutManager.cancelCapturing() },
                            onClearShortcut = { action -> engine.shortcutManager.clearShortcut(action) },
                            onRestoreDefaults = { engine.shortcutManager.restoreDefaults() },
                            onConfirmConflictOverwrite = { engine.shortcutManager.confirmOverwriteConflict() },
                            onDismissConflict = { engine.shortcutManager.dismissConflict() },
                            onTestExecuteAction = { action -> engine.executeShortcutAction(action) },
                            onOpenAccessibilitySettings = { openAccessibilitySettings() },
                            onBack = {
                                engine.shortcutManager.cancelCapturing()
                                currentScreen = ActiveScreen.MAIN
                            }
                        )
                    }
                }

                if (showOptionsDialog) {
                    OptionsDialog(
                        currentSettings = settings,
                        shortcuts = shortcuts,
                        onDismiss = { showOptionsDialog = false },
                        onSave = { updated ->
                            engine.updateSettings { updated }
                            showOptionsDialog = false
                        },
                        onOpenShortcutsManager = { currentScreen = ActiveScreen.SHORTCUTS }
                    )
                }

                if (showSystemGuideDialog) {
                    SystemGuideDialog(
                        accessibilityConnected = accessibilityConnected,
                        overlayPermissionGranted = overlayGranted,
                        fastImeEnabled = fastImeEnabled,
                        fastImeSelected = fastImeSelected,
                        onOpenAccessibilitySettings = { openAccessibilitySettings() },
                        onOpenOverlaySettings = { openOverlayPermissionSettings() },
                        onOpenImeSettings = { openImeSettings() },
                        onShowImePicker = { showImePicker() },
                        onDismiss = { showSystemGuideDialog = false }
                    )
                }

                if (showWindowsCompatDialogState.value) {
                    WindowsRsmkCompatibilityDialog(
                        detectedFile = pendingWindowsRsmkState.value,
                        onSelectSampleFile = {
                            importDocumentLauncher.launch(arrayOf("*/*"))
                        },
                        onDismiss = {
                            showWindowsCompatDialogState.value = false
                            pendingWindowsRsmkState.value = null
                        }
                    )
                }

                importedWindowsResultState.value?.let { imported ->
                    WindowsRsmkImportSuccessDialog(
                        imported = imported,
                        onChangeLayout = { layout ->
                            val remapped = engine.remapExistingWindowsImport(
                                existingId = imported.recording.id,
                                rawBinaryBytes = imported.rawBinaryBytes,
                                fileName = imported.report.fileName,
                                keyboardLayout = layout
                            )
                            if (remapped != null) {
                                importedWindowsResultState.value = remapped
                            }
                        },
                        onOpenEditor = { currentScreen = ActiveScreen.EDITOR },
                        onDismiss = { importedWindowsResultState.value = null }
                    )
                }

                renamingRecording?.let { rec ->
                    RenameRecordingDialog(
                        initialName = rec.name,
                        onConfirm = { newName ->
                            engine.renameRecording(rec.id, newName)
                            renamingRecording = null
                        },
                        onDismiss = { renamingRecording = null }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val engine = MacroRecorderApplication.engine
        engine.setMainActivityForeground(true)
        engine.refreshSystemPermissions()
        engine.shortcutManager.inputMonitor.refreshDevices()
    }

    override fun onPause() {
        super.onPause()
        MacroRecorderApplication.engine.setMainActivityForeground(false)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val handled = MacroRecorderApplication.engine.handleKeyEvent(
            event = event,
            fromAccessibilityService = false
        )
        return if (handled) true else super.dispatchKeyEvent(event)
    }

    private fun resolveFileName(uri: Uri): String {
        runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = cursor.getString(idx)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        }
        val segment = uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':').orEmpty()
        return segment.ifBlank { "recording.rsmk" }
    }

    private fun normalizeFileNameForBytes(rawName: String, bytes: ByteArray): String {
        val trimmed = rawName.trim().ifBlank { "recording" }
        val hasKnownExt = listOf(".rsmk", ".zip", ".json", ".txt", ".hex").any {
            trimmed.endsWith(it, ignoreCase = true)
        }
        if (hasKnownExt) return trimmed
        if (bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()) {
            return "$trimmed.zip"
        }
        if (bytes.size >= 4 && bytes[0] == 'R'.code.toByte() && bytes[1] == 'S'.code.toByte() &&
            bytes[2] == 'M'.code.toByte() && bytes[3] == 'K'.code.toByte()
        ) {
            return "$trimmed.rsmk"
        }
        return "$trimmed.rsmk"
    }

    private fun launchFloatingWithPermissionCheck(mode: FloatingMode) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        requestOverlayOrStartFloating(mode)
    }

    private fun requestOverlayOrStartFloating(mode: FloatingMode) {
        if (!Settings.canDrawOverlays(this)) {
            openOverlayPermissionSettings()
            return
        }
        MacroRecorderApplication.engine.setFloatingMode(mode)
    }

    private fun openOverlayPermissionSettings() {
        Toast.makeText(
            this,
            getString(R.string.toast_allow_overlay_perm),
            Toast.LENGTH_LONG
        ).show()
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        overlayPermissionLauncher.launch(intent)
    }

    private fun openAccessibilitySettings() {
        Toast.makeText(
            this,
            getString(R.string.toast_enable_accessibility_perm),
            Toast.LENGTH_LONG
        ).show()
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    private fun openImeSettings() {
        Toast.makeText(
            this,
            getString(R.string.toast_enable_ime_perm),
            Toast.LENGTH_LONG
        ).show()
        startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
    }

    private fun showImePicker() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
        if (imm != null) {
            imm.showInputMethodPicker()
        } else {
            openImeSettings()
        }
    }
}
