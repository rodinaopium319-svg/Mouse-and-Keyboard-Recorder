package com.example.data.model

import com.squareup.moshi.JsonClass
import java.util.UUID

enum class KeyActionType {
    TEXT_CHAR,
    SPECIAL_KEY,
    SHORTCUT,
    DELAY
}

@JsonClass(generateAdapter = true)
data class KeyboardCommand(
    val id: String = UUID.randomUUID().toString(),
    val type: KeyActionType = KeyActionType.TEXT_CHAR,
    val keyCode: Int = 0,
    val keyLabel: String = "",
    val textValue: String = "",
    val modifiers: Int = 0,
    val delayBeforeMs: Long = 100L,
    val timestampMs: Long = 0L
)

enum class RepeatMode {
    ONCE,
    COUNT,
    DURATION,
    CONTINUOUS
}

enum class DurationUnit(val label: String, val millisMultiplier: Long) {
    SECOND("second", 1_000L),
    MINUTE("minute", 60_000L),
    HOUR("hour", 3_600_000L)
}

enum class TimingMode {
    ORIGINAL_TIMING,
    CUSTOM_SPEED
}

enum class EnterKeyBehavior(val label: String) {
    SEND_MESSAGE("Send Message (Shift+Enter = Newline)"),
    INSERT_NEWLINE("Insert Newline (Ctrl+Enter = Send)")
}

enum class WindowsKeyboardLayout(val label: String) {
    AUTO_DETECT("Auto Detect (AR / EN)"),
    ARABIC_101("Arabic (101) — العربية"),
    ENGLISH_US("English (US)")
}

@JsonClass(generateAdapter = true)
data class MacroPlaybackSettings(
    val repeatMode: RepeatMode = RepeatMode.ONCE,
    val repeatCount: Int = 1,
    val repeatDurationValue: Int = 1,
    val repeatDurationUnit: DurationUnit = DurationUnit.MINUTE,
    val optimizeSpeed: Boolean = false,
    val stopPlaybackWhenFinished: Boolean = true,
    val doNotActivateWindowWhenStopped: Boolean = false,
    val delayBetweenRepeatsEnabled: Boolean = false,
    val delayHours: Int = 0,
    val delayMinutes: Int = 0,
    val delaySeconds: Int = 0,
    val randomDelayEnabled: Boolean = false,
    val preStartDelayMs: Long = 0L,
    val speedSliderPosition: Float = 0.0f,
    val speedMultiplierX: Float = 1.0f,
    val customStepDelayMs: Long? = null,
    val timingMode: TimingMode = TimingMode.ORIGINAL_TIMING,
    val speedMinMs: Long = 0L,
    val speedMaxMs: Long = 500L,
    val speedStepMs: Long = 5L,
    val enterKeyBehavior: EnterKeyBehavior = EnterKeyBehavior.SEND_MESSAGE,
    val defaultWindowsLayout: WindowsKeyboardLayout = WindowsKeyboardLayout.AUTO_DETECT,
    val doNotStopOnManualKey: Boolean = false,
    val doNotShowProgressWindow: Boolean = false,
    val smartBatchText: Boolean = true,
    val recordDirectoryLabel: String = "Documents/MouseAndKeyboardRecorder/Records"
) {
    fun normalizedSpeedRange(): Triple<Long, Long, Long> {
        val minMs = speedMinMs.coerceIn(0L, 10_000L)
        val maxMs = speedMaxMs.coerceIn(minMs + 1L, 60_000L)
        val stepMs = speedStepMs.coerceIn(1L, (maxMs - minMs).coerceAtLeast(1L))
        return Triple(minMs, maxMs, stepMs)
    }

    fun speedMultiplier(): Float {
        return speedMultiplierX.coerceIn(MIN_SPEED_MULTIPLIER_X, MAX_SPEED_MULTIPLIER_X)
    }

    fun multiplierToSliderPosition(multiplier: Float = speedMultiplier()): Float {
        val clamped = multiplier.coerceIn(MIN_SPEED_MULTIPLIER_X, MAX_SPEED_MULTIPLIER_X)
        return ((clamped - MIN_SPEED_MULTIPLIER_X) / (MAX_SPEED_MULTIPLIER_X - MIN_SPEED_MULTIPLIER_X)).coerceIn(0f, 1f)
    }

    fun sliderPositionToMultiplier(position: Float): Float {
        val raw = MIN_SPEED_MULTIPLIER_X + position.coerceIn(0f, 1f) * (MAX_SPEED_MULTIPLIER_X - MIN_SPEED_MULTIPLIER_X)
        return kotlin.math.round(raw).coerceIn(MIN_SPEED_MULTIPLIER_X, MAX_SPEED_MULTIPLIER_X)
    }

    fun effectiveSliderPosition(): Float {
        return if (timingMode == TimingMode.CUSTOM_SPEED || customStepDelayMs != null) {
            speedSliderPosition.coerceIn(0f, 1f)
        } else {
            multiplierToSliderPosition(speedMultiplier())
        }
    }

    fun sliderPositionToCustomMs(position: Float): Long {
        val (minMs, maxMs, stepMs) = normalizedSpeedRange()
        val raw = minMs + ((maxMs - minMs) * position.coerceIn(0f, 1f))
        val snappedSteps = kotlin.math.round((raw - minMs) / stepMs.toDouble()).toLong()
        return (minMs + snappedSteps * stepMs).coerceIn(minMs, maxMs)
    }

    fun customMsToSliderPosition(ms: Long): Float {
        val (minMs, maxMs, _) = normalizedSpeedRange()
        val span = (maxMs - minMs).coerceAtLeast(1L).toFloat()
        return ((ms.coerceIn(minMs, maxMs) - minMs).toFloat() / span).coerceIn(0f, 1f)
    }

    fun effectiveCustomDelayMs(): Long {
        return (customStepDelayMs ?: sliderPositionToCustomMs(speedSliderPosition)).coerceIn(0L, 60_000L)
    }

    fun effectiveBaseDelayMs(originalCmdDelayMs: Long): Long {
        val safeOriginal = originalCmdDelayMs.coerceAtLeast(0L)
        return if (optimizeSpeed) safeOriginal.coerceAtMost(280L) else safeOriginal
    }

    fun computeStepDelayDoubleMs(originalCmdDelayMs: Long): Double {
        if (timingMode == TimingMode.CUSTOM_SPEED || customStepDelayMs != null) {
            return effectiveCustomDelayMs().toDouble()
        }
        val base = effectiveBaseDelayMs(originalCmdDelayMs).toDouble()
        val mult = speedMultiplier().toDouble().coerceAtLeast(1.0)
        return (base / mult).coerceAtLeast(0.0)
    }

    fun computeStepDelayMs(originalCmdDelayMs: Long): Long {
        if (timingMode == TimingMode.CUSTOM_SPEED || customStepDelayMs != null) {
            return effectiveCustomDelayMs()
        }
        val base = effectiveBaseDelayMs(originalCmdDelayMs)
        val mult = speedMultiplier()
        if (kotlin.math.abs(mult - 1.0f) < 0.01f) {
            return base
        }
        return (base / mult.toDouble()).toLong().coerceAtLeast(0L)
    }

    fun formatMultiplierLabel(multiplier: Float = speedMultiplier()): String {
        val clamped = multiplier.coerceIn(MIN_SPEED_MULTIPLIER_X, MAX_SPEED_MULTIPLIER_X)
        val roundedInt = kotlin.math.round(clamped).toInt()
        return if (kotlin.math.abs(clamped - roundedInt) < 0.05f) {
            "${roundedInt}X"
        } else {
            String.format(java.util.Locale.US, "%.1fX", clamped)
        }
    }

    fun speedDisplayLabel(): String {
        return if (timingMode == TimingMode.CUSTOM_SPEED || customStepDelayMs != null) {
            val ms = effectiveCustomDelayMs()
            if (ms == 0L) "0ms (Max OS Speed)" else "${ms}ms / step"
        } else {
            val label = formatMultiplierLabel()
            if (label == "1X") "1X (Tasker Ref Speed)" else "$label Speed"
        }
    }

    fun effectiveMaxBatchChars(): Int {
        if (!smartBatchText) return 1
        if (timingMode == TimingMode.CUSTOM_SPEED || customStepDelayMs != null) {
            val ms = effectiveCustomDelayMs()
            return when {
                ms <= 5L -> 200
                ms <= 20L -> 48
                ms <= 50L -> 12
                else -> 1
            }
        }
        val mult = speedMultiplier()
        return when {
            mult < 1.5f -> 1
            mult < 5.0f -> 4
            mult < 15.0f -> 16
            mult < 30.0f -> 48
            else -> 200
        }
    }

    fun repeatGapTotalMs(): Long {
        if (!delayBetweenRepeatsEnabled) return 0L
        return ((delayHours * 3600L) + (delayMinutes * 60L) + delaySeconds) * 1000L
    }

    companion object {
        const val MIN_SPEED_MULTIPLIER_X: Float = 1.0f
        const val MAX_SPEED_MULTIPLIER_X: Float = 50.0f
        val SPEED_MULTIPLIER_PRESETS_X: List<Float> = listOf(1f, 2f, 5f, 10f, 20f, 30f, 40f, 48f, 50f)
    }
}

data class PlaybackBenchmarkMetrics(
    val requestedMultiplierX: Float = 1.0f,
    val isCustomDelayMode: Boolean = false,
    val reference1xDurationMs: Long = 0L,
    val expectedTargetDurationMs: Long = 0L,
    val actualElapsedMs: Long = 0L,
    val actualAchievedMultiplierX: Float = 0f,
    val completedCommands: Int = 0,
    val totalCommands: Int = 0,
    val dispatchedBatches: Int = 0,
    val executionPathLabel: String = "Idle",
    val isRunning: Boolean = false,
    val lastPassTimestampMs: Long = 0L
)


@JsonClass(generateAdapter = true)
data class MacroRecording(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "New Recording",
    val locationPath: String = "Documents/MouseAndKeyboardRecorder/Records/New Recording.rsmk",
    val commands: List<KeyboardCommand> = emptyList(),
    val settings: MacroPlaybackSettings = MacroPlaybackSettings(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@JsonClass(generateAdapter = true)
data class RsmkExportFile(
    val formatVersion: Int = 1,
    val appName: String = "Mouse and Keyboard Recorder",
    val keyboardOnly: Boolean = true,
    val recording: MacroRecording
)

enum class ShortcutAction(val title: String, val description: String) {
    START_RECORDING("Start Recording", "Begin capturing keyboard actions"),
    PAUSE_RECORDING("Pause Recording", "Temporarily pause keyboard capture"),
    RESUME_RECORDING("Resume Recording", "Resume paused keyboard capture"),
    STOP_RECORDING("Stop Recording", "Finish and save current recording"),
    START_PLAYBACK("Start Playback", "Play selected recording once"),
    PAUSE_PLAYBACK("Pause Playback", "Temporarily pause running playback"),
    RESUME_PLAYBACK("Resume Playback", "Continue paused playback"),
    STOP_PLAYBACK("Stop Playback", "Stop active playback immediately"),
    REPEAT_PLAYBACK("Repeat Playback", "Start automated repeat playback"),
    TOGGLE_FLOATING_WINDOW("Show / Hide Floating Window", "Toggle floating overlay window"),
    MINIMIZE_WINDOW("Minimize Window", "Switch floating window to Mini Mode"),
    RESTORE_WINDOW("Restore Window", "Expand Mini Mode or bring main window up")
}

enum class ShortcutCompatibility {
    SUPPORTED,
    SYSTEM_RESERVED_WARNING,
    UNASSIGNED
}

@JsonClass(generateAdapter = true)
data class KeyShortcutBinding(
    val action: ShortcutAction,
    val keyCode: Int = 0,
    val modifiers: Int = 0,
    val displayText: String = "Unassigned",
    val compatibility: ShortcutCompatibility = ShortcutCompatibility.UNASSIGNED,
    val compatibilityNote: String = ""
)

data class ConnectedKeyboardInfo(
    val deviceId: Int,
    val name: String,
    val connectionType: String,
    val vendorId: Int,
    val productId: Int,
    val isExternal: Boolean
)

data class KeyTestReport(
    val keyboardName: String = "None detected",
    val connectionType: String = "-",
    val lastKeyLabel: String = "-",
    val lastKeyCode: Int = 0,
    val activeModifiersText: String = "None",
    val detectedComboText: String = "-",
    val matchedAction: ShortcutAction? = null,
    val compatibilityNote: String = ""
)

enum class RecorderStatus {
    IDLE,
    RECORDING,
    RECORDING_PAUSED
}

enum class PlaybackStatus {
    IDLE,
    PLAYING,
    PAUSED
}

enum class FloatingMode {
    HIDDEN,
    EXPANDED,
    MINI
}
