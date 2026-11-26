package com.example.engine

import android.os.SystemClock
import android.text.InputType
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import com.example.data.model.EnterKeyBehavior
import com.example.data.model.KeyActionType
import com.example.data.model.KeyboardCommand
import com.example.data.model.MacroPlaybackSettings
import com.example.service.KeyboardMacroAccessibilityService

/**
 * Abstraction over Android InputConnection + EditorInfo adapted from Arabic SwiftKey Auto Typer's
 * ImeEditorTarget, enabling fast direct InputConnection typing, field-lock safety, and JVM testing.
 */
interface ImeTextTarget {
    val packageName: String
    val fieldId: Int
    val inputType: Int
    val sessionToken: Long
    val imeOptions: Int

    fun isConnectionActive(): Boolean
    fun isPasswordField(): Boolean
    fun commitText(text: String, newCursorPosition: Int = 1): Boolean
    fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean
    fun getSelectedText(flags: Int = 0): CharSequence?
    fun performEditorAction(actionId: Int): Boolean
    fun performContextMenuAction(actionId: Int): Boolean
    fun sendKeyEvent(event: KeyEvent): Boolean
    fun sendKeyDownUp(keyCode: Int, metaState: Int = 0): Boolean
    fun readComposerText(): String?

    fun matchesSameField(lockedPkg: String, lockedFieldId: Int): Boolean {
        if (lockedPkg.isNotEmpty() && packageName.isNotEmpty() && lockedPkg != packageName) {
            return false
        }
        if (lockedFieldId != 0 && fieldId != 0 && lockedFieldId != fieldId) {
            return false
        }
        return true
    }
}

class InputConnectionTextTarget(
    private val inputConnectionProvider: () -> InputConnection?,
    private val editorInfoProvider: () -> EditorInfo?,
    private val sessionTokenProvider: () -> Long
) : ImeTextTarget {

    override val packageName: String
        get() = editorInfoProvider()?.packageName.orEmpty()

    override val fieldId: Int
        get() = editorInfoProvider()?.fieldId ?: 0

    override val inputType: Int
        get() = editorInfoProvider()?.inputType ?: 0

    override val sessionToken: Long
        get() = sessionTokenProvider()

    override val imeOptions: Int
        get() = editorInfoProvider()?.imeOptions ?: 0

    override fun isConnectionActive(): Boolean = inputConnectionProvider() != null

    override fun isPasswordField(): Boolean {
        val info = editorInfoProvider() ?: return false
        return isPasswordInputType(info.inputType)
    }

    override fun commitText(text: String, newCursorPosition: Int): Boolean {
        val ic = inputConnectionProvider() ?: return false
        return runCatching { ic.commitText(text, newCursorPosition) }.getOrDefault(false)
    }

    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
        val ic = inputConnectionProvider() ?: return false
        return runCatching { ic.deleteSurroundingText(beforeLength, afterLength) }.getOrDefault(false)
    }

    override fun getSelectedText(flags: Int): CharSequence? {
        val ic = inputConnectionProvider() ?: return null
        return runCatching { ic.getSelectedText(flags) }.getOrNull()
    }

    override fun performEditorAction(actionId: Int): Boolean {
        val ic = inputConnectionProvider() ?: return false
        return runCatching { ic.performEditorAction(actionId) }.getOrDefault(false)
    }

    override fun performContextMenuAction(actionId: Int): Boolean {
        val ic = inputConnectionProvider() ?: return false
        return runCatching { ic.performContextMenuAction(actionId) }.getOrDefault(false)
    }

    override fun sendKeyEvent(event: KeyEvent): Boolean {
        val ic = inputConnectionProvider() ?: return false
        return runCatching { ic.sendKeyEvent(event) }.getOrDefault(false)
    }

    override fun sendKeyDownUp(keyCode: Int, metaState: Int): Boolean {
        val ic = inputConnectionProvider() ?: return false
        val now = runCatching { SystemClock.uptimeMillis() }.getOrDefault(0L)
        val down = KeyEvent(
            now, now, KeyEvent.ACTION_DOWN, keyCode, 0, metaState,
            KeyCharacterMap.VIRTUAL_KEYBOARD, 0,
            KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE
        )
        val up = KeyEvent(
            now, now, KeyEvent.ACTION_UP, keyCode, 0, metaState,
            KeyCharacterMap.VIRTUAL_KEYBOARD, 0,
            KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE
        )
        return runCatching { ic.sendKeyEvent(down) && ic.sendKeyEvent(up) }.getOrDefault(false)
    }

    override fun readComposerText(): String? {
        val ic = inputConnectionProvider() ?: return null
        return runCatching {
            val extracted = ic.getExtractedText(ExtractedTextRequest(), 0)
            if (extracted?.text != null) {
                extracted.text.toString()
            } else {
                val before = ic.getTextBeforeCursor(256, 0)?.toString() ?: return@runCatching null
                val after = ic.getTextAfterCursor(64, 0)?.toString().orEmpty()
                before + after
            }
        }.getOrNull()
    }

    companion object {
        fun isPasswordInputType(inputType: Int): Boolean {
            val cls = inputType and InputType.TYPE_MASK_CLASS
            val variation = inputType and InputType.TYPE_MASK_VARIATION
            return when (cls) {
                InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
                else -> false
            }
        }
    }
}

/**
 * Separated bridge for UI-level Accessibility actions (e.g., clicking Send icon in chat apps or
 * fallback execution when InputConnection is inactive).
 * Never invoked per typed character when IME is active.
 */
interface AccessibilityEventBridge {
    fun executeCommand(cmd: KeyboardCommand, settings: MacroPlaybackSettings): Boolean
    fun dispatchVerifiedSend(): Boolean
    fun performBackAction(): Boolean
    fun isWaitingForPostSendClear(): Boolean
}

class LiveAccessibilityEventBridge(
    private val serviceProvider: () -> KeyboardMacroAccessibilityService? = {
        KeyboardMacroAccessibilityService.instance
    }
) : AccessibilityEventBridge {

    override fun executeCommand(cmd: KeyboardCommand, settings: MacroPlaybackSettings): Boolean {
        return serviceProvider()?.executeCommand(cmd, settings) ?: false
    }

    override fun dispatchVerifiedSend(): Boolean {
        return serviceProvider()?.dispatchSendOrImeEnterFromExternal() ?: false
    }

    override fun performBackAction(): Boolean {
        return serviceProvider()?.performBackAction() ?: false
    }

    override fun isWaitingForPostSendClear(): Boolean {
        return serviceProvider()?.isWaitingForPostSendClear() ?: false
    }
}

data class DispatchStepOutcome(
    val success: Boolean,
    val pathLabel: String,
    val usedImeCalls: Int = 0,
    val usedAccessibilityCalls: Int = 0,
    val isSendAction: Boolean = false
)

/**
 * Handles message sending and non-text special/shortcut key events separately from character typing,
 * preserving RSMK's Enter vs Shift+Enter, Ctrl/Alt/Shift shortcuts, and WhatsApp/Telegram compatibility.
 */
object RsmkEditorSendHandler {

    fun isSendActionCommand(
        cmd: KeyboardCommand,
        settings: MacroPlaybackSettings
    ): Boolean {
        if (cmd.keyCode != KeyEvent.KEYCODE_ENTER && cmd.keyCode != KeyEvent.KEYCODE_NUMPAD_ENTER) {
            return false
        }
        val hasShift = (cmd.modifiers and KeyboardKeyMapper.MOD_SHIFT) != 0
        val hasCtrl = (cmd.modifiers and KeyboardKeyMapper.MOD_CTRL) != 0
        return when (cmd.type) {
            KeyActionType.SPECIAL_KEY -> when (settings.enterKeyBehavior) {
                EnterKeyBehavior.SEND_MESSAGE -> !hasShift
                EnterKeyBehavior.INSERT_NEWLINE -> hasCtrl
            }
            KeyActionType.SHORTCUT -> hasCtrl
            else -> false
        }
    }

    fun dispatchSendViaHybridPath(
        imeTarget: ImeTextTarget?,
        accBridge: AccessibilityEventBridge?
    ): DispatchStepOutcome {
        // 1. Prefer Accessibility verified Send button click (clicks Send icon in WhatsApp/Telegram)
        if (accBridge != null && accBridge.dispatchVerifiedSend()) {
            return DispatchStepOutcome(
                success = true,
                pathLabel = if (imeTarget != null) "RSMKFastIME (1-by-1)" else "Acc (1-by-1)",
                usedImeCalls = 0,
                usedAccessibilityCalls = 1,
                isSendAction = true
            )
        }

        // 2. Direct IME EditorAction (IME_ACTION_SEND / GO / SEARCH / DONE) or Enter key fallback
        if (imeTarget != null && imeTarget.isConnectionActive()) {
            val action = imeTarget.imeOptions and EditorInfo.IME_MASK_ACTION
            val hasNoEnter = (imeTarget.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
            val sendable = action == EditorInfo.IME_ACTION_SEND ||
                action == EditorInfo.IME_ACTION_GO ||
                action == EditorInfo.IME_ACTION_SEARCH ||
                action == EditorInfo.IME_ACTION_DONE
            if (sendable && !hasNoEnter && imeTarget.performEditorAction(action)) {
                return DispatchStepOutcome(
                    success = true,
                    pathLabel = "RSMKFastIME (1-by-1)",
                    usedImeCalls = 1,
                    usedAccessibilityCalls = 0,
                    isSendAction = true
                )
            }
            if (imeTarget.performEditorAction(EditorInfo.IME_ACTION_SEND)) {
                return DispatchStepOutcome(
                    success = true,
                    pathLabel = "RSMKFastIME (1-by-1)",
                    usedImeCalls = 1,
                    usedAccessibilityCalls = 0,
                    isSendAction = true
                )
            }
            if (sendDownUpKey(imeTarget, KeyEvent.KEYCODE_ENTER)) {
                return DispatchStepOutcome(
                    success = true,
                    pathLabel = "RSMKFastIME (1-by-1)",
                    usedImeCalls = 2,
                    usedAccessibilityCalls = 0,
                    isSendAction = true
                )
            }
        }

        return DispatchStepOutcome(
            success = false,
            pathLabel = "Idle",
            usedImeCalls = 0,
            usedAccessibilityCalls = if (accBridge != null) 1 else 0,
            isSendAction = true
        )
    }

    suspend fun awaitPostSendClear(
        imeTargetProvider: () -> ImeTextTarget?,
        accBridge: AccessibilityEventBridge?,
        preSendText: String?,
        delayProvider: suspend (Long) -> Unit,
        isPlaying: () -> Boolean
    ) {
        // Fast path: check InputConnection composer text when readable (zero Accessibility scanning!)
        val imeTarget = imeTargetProvider()
        if (imeTarget != null && imeTarget.isConnectionActive() && !preSendText.isNullOrEmpty()) {
            for (poll in 0 until 8) {
                if (!isPlaying()) return
                val current = imeTarget.readComposerText() ?: break
                if (current.isEmpty() || !current.contains(preSendText)) {
                    return
                }
                if (poll < 7) {
                    delayProvider(5L)
                }
            }
        }

        // Accessibility fallback clear check only if Send was clicked via Accessibility
        if (accBridge != null) {
            var loops = 0
            while (accBridge.isWaitingForPostSendClear() && loops < 10) {
                if (!isPlaying()) return
                delayProvider(5L)
                loops++
            }
        }
    }

    fun dispatchGeneralCommandOnIme(
        cmd: KeyboardCommand,
        settings: MacroPlaybackSettings,
        imeTarget: ImeTextTarget,
        accBridge: AccessibilityEventBridge?
    ): DispatchStepOutcome {
        return when (cmd.type) {
            KeyActionType.SPECIAL_KEY -> dispatchSpecialKey(cmd, settings, imeTarget, accBridge)
            KeyActionType.SHORTCUT -> dispatchShortcut(cmd, imeTarget, accBridge)
            KeyActionType.DELAY -> DispatchStepOutcome(true, "Delay")
            KeyActionType.TEXT_CHAR -> {
                val ok = imeTarget.commitText(cmd.textValue, 1)
                DispatchStepOutcome(ok, "RSMKFastIME (1-by-1)", usedImeCalls = 1)
            }
        }
    }

    private fun dispatchSpecialKey(
        cmd: KeyboardCommand,
        settings: MacroPlaybackSettings,
        imeTarget: ImeTextTarget,
        accBridge: AccessibilityEventBridge?
    ): DispatchStepOutcome {
        return when (cmd.keyCode) {
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (isSendActionCommand(cmd, settings)) {
                    dispatchSendViaHybridPath(imeTarget, accBridge)
                } else {
                    val ok = imeTarget.commitText("\n", 1)
                    DispatchStepOutcome(ok, "RSMKFastIME (1-by-1)", usedImeCalls = 1, isSendAction = false)
                }
            }
            KeyEvent.KEYCODE_SPACE -> {
                if (cmd.modifiers == 0) {
                    val ok = imeTarget.commitText(" ", 1)
                    DispatchStepOutcome(ok, "RSMKFastIME (1-by-1)", usedImeCalls = 1)
                } else {
                    val ok = sendDownUpKey(imeTarget, KeyEvent.KEYCODE_SPACE, toAndroidMetaState(cmd.modifiers))
                    DispatchStepOutcome(ok, "RSMKFastIME (1-by-1)", usedImeCalls = 2)
                }
            }
            KeyEvent.KEYCODE_TAB -> {
                val ok = sendDownUpKey(imeTarget, KeyEvent.KEYCODE_TAB) || imeTarget.commitText("\t", 1)
                DispatchStepOutcome(ok, "RSMKFastIME (1-by-1)", usedImeCalls = 1)
            }
            KeyEvent.KEYCODE_DEL -> {
                val selected = imeTarget.getSelectedText(0)
                val ok = if (!selected.isNullOrEmpty()) {
                    imeTarget.commitText("", 1)
                } else {
                    imeTarget.deleteSurroundingText(1, 0) || sendDownUpKey(imeTarget, KeyEvent.KEYCODE_DEL)
                }
                DispatchStepOutcome(ok, "RSMKFastIME (1-by-1)", usedImeCalls = 1)
            }
            KeyEvent.KEYCODE_FORWARD_DEL -> {
                val selected = imeTarget.getSelectedText(0)
                val ok = if (!selected.isNullOrEmpty()) {
                    imeTarget.commitText("", 1)
                } else {
                    imeTarget.deleteSurroundingText(0, 1) || sendDownUpKey(imeTarget, KeyEvent.KEYCODE_FORWARD_DEL)
                }
                DispatchStepOutcome(ok, "RSMKFastIME (1-by-1)", usedImeCalls = 1)
            }
            KeyEvent.KEYCODE_ESCAPE -> {
                if (accBridge != null && accBridge.performBackAction()) {
                    DispatchStepOutcome(true, "RSMKFastIME (1-by-1)", usedAccessibilityCalls = 1)
                } else {
                    val ok = sendDownUpKey(imeTarget, KeyEvent.KEYCODE_ESCAPE)
                    DispatchStepOutcome(ok, "RSMKFastIME (1-by-1)", usedImeCalls = 2)
                }
            }
            else -> {
                val ok = if (cmd.keyCode > 0) {
                    sendDownUpKey(imeTarget, cmd.keyCode, toAndroidMetaState(cmd.modifiers))
                } else true
                DispatchStepOutcome(ok, "RSMKFastIME (1-by-1)", usedImeCalls = if (cmd.keyCode > 0) 2 else 0)
            }
        }
    }

    private fun dispatchShortcut(
        cmd: KeyboardCommand,
        imeTarget: ImeTextTarget,
        accBridge: AccessibilityEventBridge?
    ): DispatchStepOutcome {
        val hasCtrl = (cmd.modifiers and KeyboardKeyMapper.MOD_CTRL) != 0
        if (!hasCtrl) {
            val ok = if (cmd.keyCode > 0) sendDownUpKey(imeTarget, cmd.keyCode, toAndroidMetaState(cmd.modifiers)) else false
            return DispatchStepOutcome(ok, "RSMKFastIME (1-by-1)", usedImeCalls = 2)
        }
        return when (cmd.keyCode) {
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER ->
                dispatchSendViaHybridPath(imeTarget, accBridge)
            KeyEvent.KEYCODE_A -> DispatchStepOutcome(imeTarget.performContextMenuAction(android.R.id.selectAll), "RSMKFastIME (1-by-1)", usedImeCalls = 1)
            KeyEvent.KEYCODE_C -> DispatchStepOutcome(imeTarget.performContextMenuAction(android.R.id.copy), "RSMKFastIME (1-by-1)", usedImeCalls = 1)
            KeyEvent.KEYCODE_V -> DispatchStepOutcome(imeTarget.performContextMenuAction(android.R.id.paste), "RSMKFastIME (1-by-1)", usedImeCalls = 1)
            KeyEvent.KEYCODE_X -> DispatchStepOutcome(imeTarget.performContextMenuAction(android.R.id.cut), "RSMKFastIME (1-by-1)", usedImeCalls = 1)
            else -> {
                val ok = if (cmd.keyCode > 0) sendDownUpKey(imeTarget, cmd.keyCode, toAndroidMetaState(cmd.modifiers)) else false
                DispatchStepOutcome(ok, "RSMKFastIME (1-by-1)", usedImeCalls = 2)
            }
        }
    }

    private fun toAndroidMetaState(mods: Int): Int {
        var meta = 0
        if ((mods and KeyboardKeyMapper.MOD_CTRL) != 0) meta = meta or KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
        if ((mods and KeyboardKeyMapper.MOD_ALT) != 0) meta = meta or KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON
        if ((mods and KeyboardKeyMapper.MOD_SHIFT) != 0) meta = meta or KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
        if ((mods and KeyboardKeyMapper.MOD_META) != 0) meta = meta or KeyEvent.META_META_ON or KeyEvent.META_META_LEFT_ON
        return meta
    }

    private fun sendDownUpKey(target: ImeTextTarget, keyCode: Int, metaState: Int = 0): Boolean {
        return target.sendKeyDownUp(keyCode, metaState)
    }
}
