package com.example.engine

import android.view.KeyEvent
import com.example.data.model.KeyActionType
import com.example.data.model.KeyboardCommand

/**
 * Intermediate representation of decoded events from a Windows recording
 * prior to filtering out mouse events and mapping into Android KeyboardCommands.
 */
sealed interface WindowsDecodedEvent {
    data class MouseEvent(
        val actionKind: String,
        val x: Int,
        val y: Int,
        val delayMs: Long
    ) : WindowsDecodedEvent

    data class KeyEventRecord(
        val virtualKeyCode: Int,
        val unicodeChar: Char? = null,
        val isKeyUp: Boolean = false,
        val ctrl: Boolean = false,
        val alt: Boolean = false,
        val shift: Boolean = false,
        val delayMs: Long = 0L
    ) : WindowsDecodedEvent

    data class DelayRecord(val delayMs: Long) : WindowsDecodedEvent
}

data class WindowsVkMappingTarget(
    val vk: Int,
    val shift: Boolean = false,
    val ctrl: Boolean = false,
    val alt: Boolean = false
)

/**
 * Maps Windows Virtual-Key codes (VK_*) to Android KeyEvent keycodes and
 * converts decoded Windows keyboard sequences into Android KeyboardCommands
 * while strictly discarding all mouse events and preserving original delays.
 */
object WindowsVirtualKeyMapper {

    fun toAndroidCommands(events: List<WindowsDecodedEvent>): List<KeyboardCommand> {
        val result = mutableListOf<KeyboardCommand>()
        var accumulatedSkippedDelayMs = 0L
        var runningTimestampMs = 0L

        for (ev in events) {
            when (ev) {
                is WindowsDecodedEvent.MouseEvent -> {
                    // Discard mouse events completely while preserving timeline spacing
                    accumulatedSkippedDelayMs += ev.delayMs.coerceAtLeast(0L)
                }
                is WindowsDecodedEvent.DelayRecord -> {
                    accumulatedSkippedDelayMs += ev.delayMs.coerceAtLeast(0L)
                }
                is WindowsDecodedEvent.KeyEventRecord -> {
                    if (ev.isKeyUp) {
                        accumulatedSkippedDelayMs += ev.delayMs.coerceAtLeast(0L)
                        continue
                    }
                    val totalDelay = ev.delayMs.coerceAtLeast(0L) + accumulatedSkippedDelayMs
                    accumulatedSkippedDelayMs = 0L
                    runningTimestampMs += totalDelay

                    val cmd = convertKeyRecord(ev, totalDelay, runningTimestampMs)
                    if (cmd != null) {
                        result.add(cmd)
                    }
                }
            }
        }
        return result
    }

    private fun convertKeyRecord(
        ev: WindowsDecodedEvent.KeyEventRecord,
        delayMs: Long,
        timestampMs: Long
    ): KeyboardCommand? {
        var mods = 0
        if (ev.ctrl) mods = mods or KeyboardKeyMapper.MOD_CTRL
        if (ev.alt) mods = mods or KeyboardKeyMapper.MOD_ALT
        if (ev.shift) mods = mods or KeyboardKeyMapper.MOD_SHIFT

        val androidCode = mapWindowsVkToAndroidKeyCode(ev.virtualKeyCode)

        if (ev.unicodeChar != null && !ev.unicodeChar.isISOControl() &&
            (mods and (KeyboardKeyMapper.MOD_CTRL or KeyboardKeyMapper.MOD_ALT)) == 0
        ) {
            val ch = ev.unicodeChar
            return when (ch) {
                ' ' -> KeyboardCommand(
                    type = KeyActionType.SPECIAL_KEY,
                    keyCode = KeyEvent.KEYCODE_SPACE,
                    keyLabel = "Space",
                    textValue = " ",
                    delayBeforeMs = delayMs,
                    timestampMs = timestampMs
                )
                '\n', '\r' -> KeyboardCommand(
                    type = KeyActionType.SPECIAL_KEY,
                    keyCode = KeyEvent.KEYCODE_ENTER,
                    keyLabel = "Enter",
                    textValue = "\n",
                    delayBeforeMs = delayMs,
                    timestampMs = timestampMs
                )
                '\t' -> KeyboardCommand(
                    type = KeyActionType.SPECIAL_KEY,
                    keyCode = KeyEvent.KEYCODE_TAB,
                    keyLabel = "Tab",
                    textValue = "\t",
                    delayBeforeMs = delayMs,
                    timestampMs = timestampMs
                )
                else -> KeyboardCommand(
                    type = KeyActionType.TEXT_CHAR,
                    keyCode = androidCode,
                    keyLabel = ch.toString(),
                    textValue = ch.toString(),
                    delayBeforeMs = delayMs,
                    timestampMs = timestampMs
                )
            }
        }

        if (androidCode == 0) return null

        val hasCtrlOrAlt = (mods and (KeyboardKeyMapper.MOD_CTRL or KeyboardKeyMapper.MOD_ALT)) != 0
        val isFunctionKeyWithMods = androidCode in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12 && mods != 0
        if (hasCtrlOrAlt || isFunctionKeyWithMods) {
            return KeyboardCommand(
                type = KeyActionType.SHORTCUT,
                keyCode = androidCode,
                keyLabel = KeyboardKeyMapper.formatCombo(mods, androidCode),
                modifiers = mods,
                delayBeforeMs = delayMs,
                timestampMs = timestampMs
            )
        }

        // Printable OEM punctuation on standard US layout when Ctrl/Alt are not held
        val oemPrintable = mapOemOrDigitVkToPrintableChar(ev.virtualKeyCode, ev.shift)
        if (oemPrintable != null) {
            return KeyboardCommand(
                type = KeyActionType.TEXT_CHAR,
                keyCode = androidCode,
                keyLabel = oemPrintable.toString(),
                textValue = oemPrintable.toString(),
                delayBeforeMs = delayMs,
                timestampMs = timestampMs
            )
        }

        return when (androidCode) {
            KeyEvent.KEYCODE_ENTER -> KeyboardCommand(
                type = KeyActionType.SPECIAL_KEY,
                keyCode = androidCode,
                keyLabel = "Enter",
                textValue = "\n",
                modifiers = mods,
                delayBeforeMs = delayMs,
                timestampMs = timestampMs
            )
            KeyEvent.KEYCODE_SPACE -> KeyboardCommand(
                type = KeyActionType.SPECIAL_KEY,
                keyCode = androidCode,
                keyLabel = "Space",
                textValue = " ",
                modifiers = mods,
                delayBeforeMs = delayMs,
                timestampMs = timestampMs
            )
            KeyEvent.KEYCODE_TAB -> KeyboardCommand(
                type = KeyActionType.SPECIAL_KEY,
                keyCode = androidCode,
                keyLabel = "Tab",
                textValue = "\t",
                modifiers = mods,
                delayBeforeMs = delayMs,
                timestampMs = timestampMs
            )
            in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z -> {
                val base = 'a' + (androidCode - KeyEvent.KEYCODE_A)
                val finalChar = if (ev.shift) base.uppercaseChar() else base
                KeyboardCommand(
                    type = KeyActionType.TEXT_CHAR,
                    keyCode = androidCode,
                    keyLabel = finalChar.toString(),
                    textValue = finalChar.toString(),
                    delayBeforeMs = delayMs,
                    timestampMs = timestampMs
                )
            }
            else -> KeyboardCommand(
                type = KeyActionType.SPECIAL_KEY,
                keyCode = androidCode,
                keyLabel = KeyboardKeyMapper.keyCodeToLabel(androidCode),
                modifiers = mods,
                delayBeforeMs = delayMs,
                timestampMs = timestampMs
            )
        }
    }

    private fun mapOemOrDigitVkToPrintableChar(vk: Int, shift: Boolean): Char? {
        return when (vk) {
            in 0x30..0x39 -> {
                val idx = vk - 0x30
                if (!shift) ('0' + idx) else ")!@#$%^&*("[idx]
            }
            in 0x60..0x69 -> ('0' + (vk - 0x60))
            0x6A -> '*'
            0x6B -> '+'
            0x6D -> '-'
            0x6E -> '.'
            0x6F -> '/'
            0xBA -> if (shift) ':' else ';'
            0xBB -> if (shift) '+' else '='
            0xBC -> if (shift) '<' else ','
            0xBD -> if (shift) '_' else '-'
            0xBE -> if (shift) '>' else '.'
            0xBF -> if (shift) '?' else '/'
            0xC0 -> if (shift) '~' else '`'
            0xDB -> if (shift) '{' else '['
            0xDC -> if (shift) '|' else '\\'
            0xDD -> if (shift) '}' else ']'
            0xDE -> if (shift) '"' else '\''
            else -> null
        }
    }

    fun isModifierVirtualKey(vk: Int): Boolean {
        return vk in setOf(
            0x10, 0x11, 0x12,       // VK_SHIFT, VK_CONTROL, VK_MENU
            0x5B, 0x5C,             // VK_LWIN, VK_RWIN
            0xA0, 0xA1,             // VK_LSHIFT, VK_RSHIFT
            0xA2, 0xA3,             // VK_LCONTROL, VK_RCONTROL
            0xA4, 0xA5              // VK_LMENU, VK_RMENU
        )
    }

    fun isCtrlVirtualKey(vk: Int): Boolean = vk == 0x11 || vk == 0xA2 || vk == 0xA3
    fun isAltVirtualKey(vk: Int): Boolean = vk == 0x12 || vk == 0xA4 || vk == 0xA5
    fun isShiftVirtualKey(vk: Int): Boolean = vk == 0x10 || vk == 0xA0 || vk == 0xA1

    fun mapWindowsVkToAndroidKeyCode(vk: Int): Int {
        return when (vk) {
            0x08 -> KeyEvent.KEYCODE_DEL
            0x09 -> KeyEvent.KEYCODE_TAB
            0x0D -> KeyEvent.KEYCODE_ENTER
            0x13 -> KeyEvent.KEYCODE_BREAK
            0x14 -> KeyEvent.KEYCODE_CAPS_LOCK
            0x1B -> KeyEvent.KEYCODE_ESCAPE
            0x20 -> KeyEvent.KEYCODE_SPACE
            0x21 -> KeyEvent.KEYCODE_PAGE_UP
            0x22 -> KeyEvent.KEYCODE_PAGE_DOWN
            0x23 -> KeyEvent.KEYCODE_MOVE_END
            0x24 -> KeyEvent.KEYCODE_MOVE_HOME
            0x25 -> KeyEvent.KEYCODE_DPAD_LEFT
            0x26 -> KeyEvent.KEYCODE_DPAD_UP
            0x27 -> KeyEvent.KEYCODE_DPAD_RIGHT
            0x28 -> KeyEvent.KEYCODE_DPAD_DOWN
            0x2C -> KeyEvent.KEYCODE_SYSRQ
            0x2D -> KeyEvent.KEYCODE_INSERT
            0x2E -> KeyEvent.KEYCODE_FORWARD_DEL
            in 0x30..0x39 -> KeyEvent.KEYCODE_0 + (vk - 0x30)
            in 0x41..0x5A -> KeyEvent.KEYCODE_A + (vk - 0x41)
            0x5D -> KeyEvent.KEYCODE_MENU
            in 0x60..0x69 -> KeyEvent.KEYCODE_NUMPAD_0 + (vk - 0x60)
            0x6A -> KeyEvent.KEYCODE_NUMPAD_MULTIPLY
            0x6B -> KeyEvent.KEYCODE_NUMPAD_ADD
            0x6D -> KeyEvent.KEYCODE_NUMPAD_SUBTRACT
            0x6E -> KeyEvent.KEYCODE_NUMPAD_DOT
            0x6F -> KeyEvent.KEYCODE_NUMPAD_DIVIDE
            in 0x70..0x7B -> KeyEvent.KEYCODE_F1 + (vk - 0x70)
            0x90 -> KeyEvent.KEYCODE_NUM_LOCK
            0x91 -> KeyEvent.KEYCODE_SCROLL_LOCK
            0xBA -> KeyEvent.KEYCODE_SEMICOLON
            0xBB -> KeyEvent.KEYCODE_EQUALS
            0xBC -> KeyEvent.KEYCODE_COMMA
            0xBD -> KeyEvent.KEYCODE_MINUS
            0xBE -> KeyEvent.KEYCODE_PERIOD
            0xBF -> KeyEvent.KEYCODE_SLASH
            0xC0 -> KeyEvent.KEYCODE_GRAVE
            0xDB -> KeyEvent.KEYCODE_LEFT_BRACKET
            0xDC -> KeyEvent.KEYCODE_BACKSLASH
            0xDD -> KeyEvent.KEYCODE_RIGHT_BRACKET
            0xDE -> KeyEvent.KEYCODE_APOSTROPHE
            else -> 0
        }
    }

    fun mapAndroidCommandToWindowsVk(cmd: KeyboardCommand): WindowsVkMappingTarget? {
        if (cmd.type == KeyActionType.DELAY) return null

        val ctrl = (cmd.modifiers and KeyboardKeyMapper.MOD_CTRL) != 0
        val alt = (cmd.modifiers and KeyboardKeyMapper.MOD_ALT) != 0
        val shift = (cmd.modifiers and KeyboardKeyMapper.MOD_SHIFT) != 0

        if (cmd.type == KeyActionType.SHORTCUT || cmd.type == KeyActionType.SPECIAL_KEY) {
            val vk = mapAndroidKeyCodeToWindowsVk(cmd.keyCode)
            if (vk != 0) {
                return WindowsVkMappingTarget(vk = vk, shift = shift, ctrl = ctrl, alt = alt)
            }
        }

        if (cmd.textValue.length == 1) {
            val ch = cmd.textValue[0]
            mapCharToWindowsVk(ch)?.let { return it }
        }

        if (cmd.keyCode != 0) {
            val vk = mapAndroidKeyCodeToWindowsVk(cmd.keyCode)
            if (vk != 0) {
                return WindowsVkMappingTarget(vk = vk, shift = shift, ctrl = ctrl, alt = alt)
            }
        }
        return null
    }

    fun mapAndroidKeyCodeToWindowsVk(keyCode: Int): Int {
        return when (keyCode) {
            KeyEvent.KEYCODE_DEL -> 0x08
            KeyEvent.KEYCODE_TAB -> 0x09
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> 0x0D
            KeyEvent.KEYCODE_CAPS_LOCK -> 0x14
            KeyEvent.KEYCODE_ESCAPE -> 0x1B
            KeyEvent.KEYCODE_SPACE -> 0x20
            KeyEvent.KEYCODE_PAGE_UP -> 0x21
            KeyEvent.KEYCODE_PAGE_DOWN -> 0x22
            KeyEvent.KEYCODE_MOVE_END -> 0x23
            KeyEvent.KEYCODE_MOVE_HOME -> 0x24
            KeyEvent.KEYCODE_DPAD_LEFT -> 0x25
            KeyEvent.KEYCODE_DPAD_UP -> 0x26
            KeyEvent.KEYCODE_DPAD_RIGHT -> 0x27
            KeyEvent.KEYCODE_DPAD_DOWN -> 0x28
            KeyEvent.KEYCODE_SYSRQ -> 0x2C
            KeyEvent.KEYCODE_INSERT -> 0x2D
            KeyEvent.KEYCODE_FORWARD_DEL -> 0x2E
            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> 0x30 + (keyCode - KeyEvent.KEYCODE_0)
            in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z -> 0x41 + (keyCode - KeyEvent.KEYCODE_A)
            in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> 0x60 + (keyCode - KeyEvent.KEYCODE_NUMPAD_0)
            in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12 -> 0x70 + (keyCode - KeyEvent.KEYCODE_F1)
            KeyEvent.KEYCODE_SEMICOLON -> 0xBA
            KeyEvent.KEYCODE_EQUALS -> 0xBB
            KeyEvent.KEYCODE_COMMA -> 0xBC
            KeyEvent.KEYCODE_MINUS -> 0xBD
            KeyEvent.KEYCODE_PERIOD -> 0xBE
            KeyEvent.KEYCODE_SLASH -> 0xBF
            KeyEvent.KEYCODE_GRAVE -> 0xC0
            KeyEvent.KEYCODE_LEFT_BRACKET -> 0xDB
            KeyEvent.KEYCODE_BACKSLASH -> 0xDC
            KeyEvent.KEYCODE_RIGHT_BRACKET -> 0xDD
            KeyEvent.KEYCODE_APOSTROPHE -> 0xDE
            else -> 0
        }
    }

    private fun mapCharToWindowsVk(ch: Char): WindowsVkMappingTarget? {
        return when (ch) {
            ' ' -> WindowsVkMappingTarget(0x20)
            '\n', '\r' -> WindowsVkMappingTarget(0x0D)
            '\t' -> WindowsVkMappingTarget(0x09)
            in 'a'..'z' -> WindowsVkMappingTarget(0x41 + (ch - 'a'), shift = false)
            in 'A'..'Z' -> WindowsVkMappingTarget(0x41 + (ch - 'A'), shift = true)
            in '0'..'9' -> WindowsVkMappingTarget(0x30 + (ch - '0'), shift = false)
            ')' -> WindowsVkMappingTarget(0x30, shift = true)
            '!' -> WindowsVkMappingTarget(0x31, shift = true)
            '@' -> WindowsVkMappingTarget(0x32, shift = true)
            '#' -> WindowsVkMappingTarget(0x33, shift = true)
            '$' -> WindowsVkMappingTarget(0x34, shift = true)
            '%' -> WindowsVkMappingTarget(0x35, shift = true)
            '^' -> WindowsVkMappingTarget(0x36, shift = true)
            '&' -> WindowsVkMappingTarget(0x37, shift = true)
            '*' -> WindowsVkMappingTarget(0x38, shift = true)
            '(' -> WindowsVkMappingTarget(0x39, shift = true)
            ';' -> WindowsVkMappingTarget(0xBA, shift = false)
            ':' -> WindowsVkMappingTarget(0xBA, shift = true)
            '=' -> WindowsVkMappingTarget(0xBB, shift = false)
            '+' -> WindowsVkMappingTarget(0xBB, shift = true)
            ',' -> WindowsVkMappingTarget(0xBC, shift = false)
            '<' -> WindowsVkMappingTarget(0xBC, shift = true)
            '-' -> WindowsVkMappingTarget(0xBD, shift = false)
            '_' -> WindowsVkMappingTarget(0xBD, shift = true)
            '.' -> WindowsVkMappingTarget(0xBE, shift = false)
            '>' -> WindowsVkMappingTarget(0xBE, shift = true)
            '/' -> WindowsVkMappingTarget(0xBF, shift = false)
            '?' -> WindowsVkMappingTarget(0xBF, shift = true)
            '`' -> WindowsVkMappingTarget(0xC0, shift = false)
            '~' -> WindowsVkMappingTarget(0xC0, shift = true)
            '[' -> WindowsVkMappingTarget(0xDB, shift = false)
            '{' -> WindowsVkMappingTarget(0xDB, shift = true)
            '\\' -> WindowsVkMappingTarget(0xDC, shift = false)
            '|' -> WindowsVkMappingTarget(0xDC, shift = true)
            ']' -> WindowsVkMappingTarget(0xDD, shift = false)
            '}' -> WindowsVkMappingTarget(0xDD, shift = true)
            '\'' -> WindowsVkMappingTarget(0xDE, shift = false)
            '"' -> WindowsVkMappingTarget(0xDE, shift = true)
            // Standard Windows Arabic-101 physical key positions
            'ض' -> WindowsVkMappingTarget(0x51)
            'ص' -> WindowsVkMappingTarget(0x57)
            'ث' -> WindowsVkMappingTarget(0x45)
            'ق' -> WindowsVkMappingTarget(0x52)
            'ف' -> WindowsVkMappingTarget(0x54)
            'غ' -> WindowsVkMappingTarget(0x59)
            'ع' -> WindowsVkMappingTarget(0x55)
            'ه' -> WindowsVkMappingTarget(0x49)
            'خ' -> WindowsVkMappingTarget(0x4F)
            'ح' -> WindowsVkMappingTarget(0x50)
            'ج' -> WindowsVkMappingTarget(0xDB)
            'د' -> WindowsVkMappingTarget(0xDD)
            'ش' -> WindowsVkMappingTarget(0x41)
            'س' -> WindowsVkMappingTarget(0x53)
            'ي' -> WindowsVkMappingTarget(0x44)
            'ب' -> WindowsVkMappingTarget(0x46)
            'ل' -> WindowsVkMappingTarget(0x47)
            'ا' -> WindowsVkMappingTarget(0x48)
            'ت' -> WindowsVkMappingTarget(0x4A)
            'ن' -> WindowsVkMappingTarget(0x4B)
            'م' -> WindowsVkMappingTarget(0x4C)
            'ك' -> WindowsVkMappingTarget(0xBA)
            'ط' -> WindowsVkMappingTarget(0xDE)
            'ئ' -> WindowsVkMappingTarget(0x5A)
            'ء' -> WindowsVkMappingTarget(0x58)
            'ؤ' -> WindowsVkMappingTarget(0x43)
            'ر' -> WindowsVkMappingTarget(0x56)
            'ى' -> WindowsVkMappingTarget(0x4E)
            'ة' -> WindowsVkMappingTarget(0x4D)
            'و' -> WindowsVkMappingTarget(0xBC)
            'ز' -> WindowsVkMappingTarget(0xBE)
            'ظ' -> WindowsVkMappingTarget(0xBF)
            'ذ' -> WindowsVkMappingTarget(0xC0)
            else -> null
        }
    }
}
