package com.example.engine

import com.example.data.model.KeyboardCommand
import com.example.data.model.MacroPlaybackSettings
import kotlin.math.floor

/**
 * High-precision timing & speed controller adapted from Arabic SwiftKey Auto Typer's SpeedManager,
 * unified with RSMK's Original Timing (1X), Multiplier (1X..50X), and Custom Speed (ms).
 *
 * - Supports live mid-playback speed updates on every grapheme/command.
 * - Uses nanosecond deadline tracking (System.nanoTime()) so timing drift never accumulates
 *   and OS/IPC delays do not trigger artificial extra sleep penalties.
 * - Enforces zero arbitrary minimum ms clamp and zero fixed inter-sentence pauses.
 */
class RsmkSpeedManager {

    fun computeStepDelayDoubleMs(cmd: KeyboardCommand, settings: MacroPlaybackSettings): Double {
        if (isCustomDelayMode(settings)) {
            return settings.effectiveCustomDelayMs().toDouble().coerceAtLeast(0.0)
        }
        val base = settings.effectiveBaseDelayMs(cmd.delayBeforeMs).toDouble()
        val mult = settings.speedMultiplier().toDouble().coerceAtLeast(1.0)
        return (base / mult).coerceAtLeast(0.0)
    }

    fun isCustomDelayMode(settings: MacroPlaybackSettings): Boolean {
        return settings.isCustomSpeedMode()
    }

    fun computeReference1xMs(commands: List<KeyboardCommand>, settings: MacroPlaybackSettings): Long {
        var total = 0L
        for (c in commands) {
            total += settings.effectiveBaseDelayMs(c.delayBeforeMs)
        }
        return total
    }

    fun computeExpectedTargetMs(commands: List<KeyboardCommand>, settings: MacroPlaybackSettings): Long {
        var total = 0.0
        for (c in commands) {
            total += computeStepDelayDoubleMs(c, settings)
        }
        return kotlin.math.round(total).toLong()
    }

    /**
     * Stateful nanosecond deadline tracker for a single playback pass.
     */
    class DeadlineClock(
        private val passStartNs: Long,
        private val lagRebaseThresholdNs: Double = 50_000_000.0
    ) {
        var pausedTotalNs: Long = 0L
            private set
        var targetDeadlineNs: Double = 0.0
            private set
        var expectedTargetAccumMs: Double = 0.0
            private set

        fun addPausedNanos(deltaNs: Long) {
            if (deltaNs > 0L) {
                pausedTotalNs += deltaNs
            }
        }

        fun scheduleNextStep(delayMs: Double, currentNanoTime: Long): Long {
            val safeDelay = delayMs.coerceAtLeast(0.0)
            expectedTargetAccumMs += safeDelay
            targetDeadlineNs += safeDelay * 1_000_000.0
            val activeElapsedNs = (currentNanoTime - passStartNs - pausedTotalNs).coerceAtLeast(0L)
            val waitNsNeeded = (targetDeadlineNs - activeElapsedNs.toDouble()).coerceAtLeast(0.0)
            return floor(waitNsNeeded / 1_000_000.0).toLong().coerceAtLeast(0L)
        }

        fun onPostDispatch(currentNanoTime: Long): Long {
            val activeElapsedNs = (currentNanoTime - passStartNs - pausedTotalNs).coerceAtLeast(0L)
            // If actual IPC execution slipped beyond threshold behind deadline, rebase smoothly
            // without compounding penalty waits on subsequent characters.
            if (activeElapsedNs.toDouble() - targetDeadlineNs > lagRebaseThresholdNs) {
                targetDeadlineNs = activeElapsedNs.toDouble()
            }
            return activeElapsedNs
        }
    }
}
