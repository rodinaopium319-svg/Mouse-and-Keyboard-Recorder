package com.example.engine

import android.content.Context
import android.hardware.input.InputManager
import android.os.Build
import android.view.InputDevice
import android.view.KeyEvent
import com.example.data.model.ConnectedKeyboardInfo
import com.example.data.model.ShortcutCompatibility
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object KeyboardKeyMapper {
    const val MOD_CTRL = 1
    const val MOD_ALT = 2
    const val MOD_SHIFT = 4
    const val MOD_META = 8

    fun extractModifiers(event: KeyEvent): Int {
        var mask = 0
        if (event.isCtrlPressed) mask = mask or MOD_CTRL
        if (event.isAltPressed) mask = mask or MOD_ALT
        if (event.isShiftPressed) mask = mask or MOD_SHIFT
        if (event.isMetaPressed) mask = mask or MOD_META
        return mask
    }

    fun isModifierOnlyKey(keyCode: Int): Boolean {
        return keyCode == KeyEvent.KEYCODE_CTRL_LEFT ||
            keyCode == KeyEvent.KEYCODE_CTRL_RIGHT ||
            keyCode == KeyEvent.KEYCODE_ALT_LEFT ||
            keyCode == KeyEvent.KEYCODE_ALT_RIGHT ||
            keyCode == KeyEvent.KEYCODE_SHIFT_LEFT ||
            keyCode == KeyEvent.KEYCODE_SHIFT_RIGHT ||
            keyCode == KeyEvent.KEYCODE_META_LEFT ||
            keyCode == KeyEvent.KEYCODE_META_RIGHT ||
            keyCode == KeyEvent.KEYCODE_CAPS_LOCK ||
            keyCode == KeyEvent.KEYCODE_NUM_LOCK ||
            keyCode == KeyEvent.KEYCODE_SCROLL_LOCK
    }

    fun formatModifiers(modifiers: Int): String {
        if (modifiers == 0) return "None"
        val parts = mutableListOf<String>()
        if ((modifiers and MOD_CTRL) != 0) parts.add("Ctrl")
        if ((modifiers and MOD_ALT) != 0) parts.add("Alt")
        if ((modifiers and MOD_SHIFT) != 0) parts.add("Shift")
        if ((modifiers and MOD_META) != 0) parts.add("Meta")
        return parts.joinToString(" + ")
    }

    fun formatCombo(modifiers: Int, keyCode: Int): String {
        if (keyCode == 0) return "Unassigned"
        val keyName = keyCodeToLabel(keyCode)
        val parts = mutableListOf<String>()
        if ((modifiers and MOD_CTRL) != 0) parts.add("Ctrl")
        if ((modifiers and MOD_ALT) != 0) parts.add("Alt")
        if ((modifiers and MOD_SHIFT) != 0) parts.add("Shift")
        if ((modifiers and MOD_META) != 0) parts.add("Meta")
        parts.add(keyName)
        return parts.joinToString(" + ")
    }

    fun keyCodeToLabel(keyCode: Int): String {
        return when (keyCode) {
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> "Enter"
            KeyEvent.KEYCODE_SPACE -> "Space"
            KeyEvent.KEYCODE_TAB -> "Tab"
            KeyEvent.KEYCODE_ESCAPE -> "Escape"
            KeyEvent.KEYCODE_DEL -> "Backspace"
            KeyEvent.KEYCODE_FORWARD_DEL -> "Delete"
            KeyEvent.KEYCODE_INSERT -> "Insert"
            KeyEvent.KEYCODE_MOVE_HOME -> "Home"
            KeyEvent.KEYCODE_MOVE_END -> "End"
            KeyEvent.KEYCODE_PAGE_UP -> "Page Up"
            KeyEvent.KEYCODE_PAGE_DOWN -> "Page Down"
            KeyEvent.KEYCODE_DPAD_UP -> "Arrow Up"
            KeyEvent.KEYCODE_DPAD_DOWN -> "Arrow Down"
            KeyEvent.KEYCODE_DPAD_LEFT -> "Arrow Left"
            KeyEvent.KEYCODE_DPAD_RIGHT -> "Arrow Right"
            KeyEvent.KEYCODE_F1 -> "F1"
            KeyEvent.KEYCODE_F2 -> "F2"
            KeyEvent.KEYCODE_F3 -> "F3"
            KeyEvent.KEYCODE_F4 -> "F4"
            KeyEvent.KEYCODE_F5 -> "F5"
            KeyEvent.KEYCODE_F6 -> "F6"
            KeyEvent.KEYCODE_F7 -> "F7"
            KeyEvent.KEYCODE_F8 -> "F8"
            KeyEvent.KEYCODE_F9 -> "F9"
            KeyEvent.KEYCODE_F10 -> "F10"
            KeyEvent.KEYCODE_F11 -> "F11"
            KeyEvent.KEYCODE_F12 -> "F12"
            in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z -> {
                ('A' + (keyCode - KeyEvent.KEYCODE_A)).toString()
            }
            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> {
                ('0' + (keyCode - KeyEvent.KEYCODE_0)).toString()
            }
            in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> {
                "Num ${keyCode - KeyEvent.KEYCODE_NUMPAD_0}"
            }
            KeyEvent.KEYCODE_COMMA -> ","
            KeyEvent.KEYCODE_PERIOD -> "."
            KeyEvent.KEYCODE_SLASH -> "/"
            KeyEvent.KEYCODE_BACKSLASH -> "\\"
            KeyEvent.KEYCODE_SEMICOLON -> ";"
            KeyEvent.KEYCODE_APOSTROPHE -> "'"
            KeyEvent.KEYCODE_LEFT_BRACKET -> "["
            KeyEvent.KEYCODE_RIGHT_BRACKET -> "]"
            KeyEvent.KEYCODE_MINUS -> "-"
            KeyEvent.KEYCODE_EQUALS -> "="
            KeyEvent.KEYCODE_GRAVE -> "`"
            else -> KeyEvent.keyCodeToString(keyCode)
                .removePrefix("KEYCODE_")
                .replace('_', ' ')
        }
    }

    fun evaluateCompatibility(modifiers: Int, keyCode: Int): Pair<ShortcutCompatibility, String> {
        if (keyCode == 0) {
            return ShortcutCompatibility.UNASSIGNED to "No shortcut assigned"
        }
        val hasAlt = (modifiers and MOD_ALT) != 0
        val hasMeta = (modifiers and MOD_META) != 0
        val hasCtrl = (modifiers and MOD_CTRL) != 0

        return when {
            hasMeta -> ShortcutCompatibility.SYSTEM_RESERVED_WARNING to
                "Android OS often intercepts Meta/Win/Cmd keys at system level."
            hasAlt && keyCode == KeyEvent.KEYCODE_TAB -> ShortcutCompatibility.SYSTEM_RESERVED_WARNING to
                "Alt + Tab is reserved by Android for app switching."
            hasCtrl && hasAlt && keyCode == KeyEvent.KEYCODE_FORWARD_DEL -> ShortcutCompatibility.SYSTEM_RESERVED_WARNING to
                "Ctrl + Alt + Delete may be intercepted by OS."
            keyCode == KeyEvent.KEYCODE_HOME || keyCode == KeyEvent.KEYCODE_BACK ||
                keyCode == KeyEvent.KEYCODE_POWER || keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
                keyCode == KeyEvent.KEYCODE_VOLUME_DOWN -> ShortcutCompatibility.SYSTEM_RESERVED_WARNING to
                "System hardware navigation/power keys cannot be reliably overridden."
            modifiers == 0 && (keyCode in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z ||
                keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 ||
                keyCode == KeyEvent.KEYCODE_SPACE || keyCode == KeyEvent.KEYCODE_ENTER) ->
                ShortcutCompatibility.SYSTEM_RESERVED_WARNING to
                    "Single printable key without Ctrl/Alt/Shift will block normal typing when active."
            else -> ShortcutCompatibility.SUPPORTED to
                "Supported via USB OTG / Bluetooth with Accessibility Service enabled."
        }
    }

    fun isPrintableKey(event: KeyEvent): Boolean {
        val unicode = event.unicodeChar
        return unicode != 0 && !Character.isISOControl(unicode) && (extractModifiers(event) and (MOD_CTRL or MOD_ALT or MOD_META)) == 0
    }
}

class InputDeviceMonitor(context: Context) {
    private val inputManager = context.getSystemService(Context.INPUT_SERVICE) as InputManager

    private val _connectedKeyboards = MutableStateFlow<List<ConnectedKeyboardInfo>>(emptyList())
    val connectedKeyboards: StateFlow<List<ConnectedKeyboardInfo>> = _connectedKeyboards.asStateFlow()

    private val listener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = refreshDevices()
        override fun onInputDeviceRemoved(deviceId: Int) = refreshDevices()
        override fun onInputDeviceChanged(deviceId: Int) = refreshDevices()
    }

    init {
        refreshDevices()
        inputManager.registerInputDeviceListener(listener, null)
    }

    fun refreshDevices() {
        val result = mutableListOf<ConnectedKeyboardInfo>()
        for (id in inputManager.inputDeviceIds) {
            if (id <= 0) continue
            val device = inputManager.getInputDevice(id) ?: continue
            val isKeyboard = (device.sources and InputDevice.SOURCE_KEYBOARD) == InputDevice.SOURCE_KEYBOARD
            if (!isKeyboard || device.isVirtual) continue

            val isExternal = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                device.isExternal
            } else {
                device.vendorId != 0
            }
            val isAlphabetic = device.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC
            // Skip internal non-alphabetic GPIO/volume/power button devices
            if (!isAlphabetic && !isExternal) continue

            val connType = when {
                device.name.contains("bluetooth", ignoreCase = true) ||
                    device.descriptor.contains("bluetooth", ignoreCase = true) -> "Bluetooth"
                isExternal -> "USB OTG / External"
                else -> "Built-in Hardware"
            }
            result.add(
                ConnectedKeyboardInfo(
                    deviceId = device.id,
                    name = device.name.ifBlank { "External Keyboard #$id" },
                    connectionType = connType,
                    vendorId = device.vendorId,
                    productId = device.productId,
                    isExternal = isExternal
                )
            )
        }
        _connectedKeyboards.value = result
    }
}
