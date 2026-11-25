package com.example.engine

import android.view.InputDevice
import android.view.KeyEvent
import com.example.data.db.MacroRepository
import com.example.data.model.KeyShortcutBinding
import com.example.data.model.KeyTestReport
import com.example.data.model.ShortcutAction
import com.example.data.model.ShortcutCompatibility
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class ShortcutManager(
    private val repository: MacroRepository,
    val inputMonitor: InputDeviceMonitor
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _bindings = MutableStateFlow(defaultBindings())
    val bindings: StateFlow<Map<ShortcutAction, KeyShortcutBinding>> = _bindings.asStateFlow()

    private val _capturingAction = MutableStateFlow<ShortcutAction?>(null)
    val capturingAction: StateFlow<ShortcutAction?> = _capturingAction.asStateFlow()

    private val _pendingCapturedCombo = MutableStateFlow<Pair<Int, Int>?>(null)
    val pendingCapturedCombo: StateFlow<Pair<Int, Int>?> = _pendingCapturedCombo.asStateFlow()

    private val _conflictWarning = MutableStateFlow<ShortcutConflict?>(null)
    val conflictWarning: StateFlow<ShortcutConflict?> = _conflictWarning.asStateFlow()

    private val _testerReport = MutableStateFlow(KeyTestReport())
    val testerReport: StateFlow<KeyTestReport> = _testerReport.asStateFlow()

    data class ShortcutConflict(
        val targetAction: ShortcutAction,
        val conflictingAction: ShortcutAction,
        val keyCode: Int,
        val modifiers: Int,
        val displayText: String
    )

    init {
        scope.launch {
            val saved = repository.loadShortcuts()
            if (!saved.isNullOrEmpty()) {
                val merged = defaultBindings().toMutableMap()
                saved.forEach { (action, binding) ->
                    merged[action] = binding
                }
                _bindings.value = merged
            }
        }
    }

    fun startCapturingFor(action: ShortcutAction) {
        _conflictWarning.value = null
        _pendingCapturedCombo.value = null
        _capturingAction.value = action
    }

    fun cancelCapturing() {
        _capturingAction.value = null
        _pendingCapturedCombo.value = null
    }

    fun dismissConflict() {
        _conflictWarning.value = null
    }

    fun confirmOverwriteConflict() {
        val conflict = _conflictWarning.value ?: return
        val updated = _bindings.value.toMutableMap()
        // Clear old conflicting action
        updated[conflict.conflictingAction] = KeyShortcutBinding(
            action = conflict.conflictingAction,
            keyCode = 0,
            modifiers = 0,
            displayText = "Unassigned",
            compatibility = ShortcutCompatibility.UNASSIGNED,
            compatibilityNote = ""
        )
        assignDirect(updated, conflict.targetAction, conflict.modifiers, conflict.keyCode)
        _conflictWarning.value = null
        _capturingAction.value = null
    }

    fun clearShortcut(action: ShortcutAction) {
        val updated = _bindings.value.toMutableMap()
        updated[action] = KeyShortcutBinding(
            action = action,
            keyCode = 0,
            modifiers = 0,
            displayText = "Unassigned",
            compatibility = ShortcutCompatibility.UNASSIGNED,
            compatibilityNote = ""
        )
        _bindings.value = updated
        persist(updated)
    }

    fun restoreDefaults() {
        val defaults = defaultBindings()
        _bindings.value = defaults
        _conflictWarning.value = null
        _capturingAction.value = null
        persist(defaults)
    }

    fun assignShortcut(action: ShortcutAction, modifiers: Int, keyCode: Int) {
        if (keyCode == 0 || KeyboardKeyMapper.isModifierOnlyKey(keyCode)) return
        val conflictAction = findConflict(action, modifiers, keyCode)
        if (conflictAction != null) {
            _conflictWarning.value = ShortcutConflict(
                targetAction = action,
                conflictingAction = conflictAction,
                keyCode = keyCode,
                modifiers = modifiers,
                displayText = KeyboardKeyMapper.formatCombo(modifiers, keyCode)
            )
            return
        }
        val updated = _bindings.value.toMutableMap()
        assignDirect(updated, action, modifiers, keyCode)
        _capturingAction.value = null
    }

    fun findConflict(targetAction: ShortcutAction, modifiers: Int, keyCode: Int): ShortcutAction? {
        return _bindings.value.entries.firstOrNull { (act, binding) ->
            act != targetAction && binding.keyCode == keyCode && binding.modifiers == modifiers && keyCode != 0
        }?.key
    }

    fun matchAction(event: KeyEvent): ShortcutAction? {
        if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount > 0) return null
        if (KeyboardKeyMapper.isModifierOnlyKey(event.keyCode)) return null
        val mods = KeyboardKeyMapper.extractModifiers(event)
        return _bindings.value.values.firstOrNull { binding ->
            binding.keyCode == event.keyCode && binding.modifiers == mods && binding.keyCode != 0
        }?.action
    }

    fun reportKeyEventForTesterAndCapture(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return false

        val device = InputDevice.getDevice(event.deviceId)
        val deviceName = device?.name ?: inputMonitor.connectedKeyboards.value.firstOrNull()?.name ?: "Hardware / System Keyboard"
        val connType = inputMonitor.connectedKeyboards.value.firstOrNull { it.deviceId == event.deviceId }?.connectionType
            ?: if (device?.isVirtual == false) "External / Hardware" else "Virtual / In-App"

        val mods = KeyboardKeyMapper.extractModifiers(event)
        val isModOnly = KeyboardKeyMapper.isModifierOnlyKey(event.keyCode)
        val keyLabel = KeyboardKeyMapper.keyCodeToLabel(event.keyCode)
        val comboText = if (isModOnly) KeyboardKeyMapper.formatModifiers(mods) else KeyboardKeyMapper.formatCombo(mods, event.keyCode)
        val matched = if (!isModOnly) matchAction(event) else null
        val (_, note) = if (!isModOnly) KeyboardKeyMapper.evaluateCompatibility(mods, event.keyCode) else ShortcutCompatibility.SUPPORTED to "Press another key alongside modifier..."

        _testerReport.value = KeyTestReport(
            keyboardName = deviceName,
            connectionType = connType,
            lastKeyLabel = keyLabel,
            lastKeyCode = event.keyCode,
            activeModifiersText = KeyboardKeyMapper.formatModifiers(mods),
            detectedComboText = comboText,
            matchedAction = matched,
            compatibilityNote = note
        )

        val target = _capturingAction.value
        if (target != null && !isModOnly && event.repeatCount == 0) {
            _pendingCapturedCombo.value = mods to event.keyCode
            assignShortcut(target, mods, event.keyCode)
            return true
        }
        return false
    }

    fun displayFor(action: ShortcutAction): String {
        return _bindings.value[action]?.displayText ?: "Unassigned"
    }

    private fun assignDirect(
        map: MutableMap<ShortcutAction, KeyShortcutBinding>,
        action: ShortcutAction,
        modifiers: Int,
        keyCode: Int
    ) {
        val (compat, note) = KeyboardKeyMapper.evaluateCompatibility(modifiers, keyCode)
        map[action] = KeyShortcutBinding(
            action = action,
            keyCode = keyCode,
            modifiers = modifiers,
            displayText = KeyboardKeyMapper.formatCombo(modifiers, keyCode),
            compatibility = compat,
            compatibilityNote = note
        )
        _bindings.value = map
        persist(map)
    }

    private fun persist(map: Map<ShortcutAction, KeyShortcutBinding>) {
        scope.launch {
            repository.saveShortcuts(map)
        }
    }

    companion object {
        fun defaultBindings(): Map<ShortcutAction, KeyShortcutBinding> {
            fun make(action: ShortcutAction, mods: Int, key: Int): Pair<ShortcutAction, KeyShortcutBinding> {
                val (compat, note) = KeyboardKeyMapper.evaluateCompatibility(mods, key)
                return action to KeyShortcutBinding(
                    action = action,
                    keyCode = key,
                    modifiers = mods,
                    displayText = KeyboardKeyMapper.formatCombo(mods, key),
                    compatibility = compat,
                    compatibilityNote = note
                )
            }
            return mapOf(
                make(ShortcutAction.START_RECORDING, KeyboardKeyMapper.MOD_CTRL, KeyEvent.KEYCODE_F1),
                make(ShortcutAction.PAUSE_RECORDING, KeyboardKeyMapper.MOD_CTRL, KeyEvent.KEYCODE_F2),
                make(ShortcutAction.RESUME_RECORDING, KeyboardKeyMapper.MOD_CTRL, KeyEvent.KEYCODE_F3),
                make(ShortcutAction.STOP_RECORDING, KeyboardKeyMapper.MOD_CTRL, KeyEvent.KEYCODE_F4),
                make(ShortcutAction.START_PLAYBACK, KeyboardKeyMapper.MOD_CTRL, KeyEvent.KEYCODE_F5),
                make(ShortcutAction.PAUSE_PLAYBACK, KeyboardKeyMapper.MOD_CTRL, KeyEvent.KEYCODE_F6),
                make(ShortcutAction.RESUME_PLAYBACK, KeyboardKeyMapper.MOD_CTRL or KeyboardKeyMapper.MOD_SHIFT, KeyEvent.KEYCODE_F6),
                make(ShortcutAction.STOP_PLAYBACK, KeyboardKeyMapper.MOD_CTRL, KeyEvent.KEYCODE_F7),
                make(ShortcutAction.REPEAT_PLAYBACK, KeyboardKeyMapper.MOD_ALT, KeyEvent.KEYCODE_F3),
                make(ShortcutAction.TOGGLE_FLOATING_WINDOW, KeyboardKeyMapper.MOD_CTRL, KeyEvent.KEYCODE_F8),
                make(ShortcutAction.MINIMIZE_WINDOW, KeyboardKeyMapper.MOD_CTRL, KeyEvent.KEYCODE_F9),
                make(ShortcutAction.RESTORE_WINDOW, KeyboardKeyMapper.MOD_CTRL, KeyEvent.KEYCODE_F10)
            )
        }
    }
}
