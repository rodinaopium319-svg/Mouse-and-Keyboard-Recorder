package com.example.service

import android.accessibilityservice.AccessibilityService
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.MacroRecorderApplication
import com.example.data.model.KeyActionType
import com.example.data.model.KeyboardCommand
import com.example.engine.KeyboardKeyMapper

class KeyboardMacroAccessibilityService : AccessibilityService() {

    private var lastObservedNodeHash: Int = 0
    private var lastObservedText: String = ""

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        MacroRecorderApplication.engine.setAccessibilityConnected(true)
    }

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) {
            instance = null
        }
        MacroRecorderApplication.engine.setAccessibilityConnected(false)
    }

    override fun onInterrupt() {
        // No-op
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        return MacroRecorderApplication.engine.handleKeyEvent(
            event = event,
            fromAccessibilityService = true
        )
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        // Strictly ignore password or sensitive fields
        if (event.isPassword) return
        val source = event.source
        if (source != null && source.isPassword) {
            source.recycle()
            return
        }
        source?.recycle()

        if (event.packageName?.toString() == packageName) return

        // Reset tracking when focus changes across external fields
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_FOCUSED ||
            event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        ) {
            lastObservedNodeHash = event.source?.hashCode() ?: 0
            lastObservedText = event.text.joinToString("")
        }
    }

    fun executeCommand(cmd: KeyboardCommand): Boolean {
        val focusedNode = findExternalFocusedInputNode() ?: return false

        if (focusedNode.isPassword) {
            return false
        }

        return when (cmd.type) {
            KeyActionType.TEXT_CHAR -> insertTextIntoNode(focusedNode, cmd.textValue)
            KeyActionType.SPECIAL_KEY -> executeSpecialKeyOnNode(focusedNode, cmd)
            KeyActionType.SHORTCUT -> executeShortcutOnNode(focusedNode, cmd)
            KeyActionType.DELAY -> true
        }
    }

    private fun findExternalFocusedInputNode(): AccessibilityNodeInfo? {
        val activeRoot = rootInActiveWindow
        val directFocus = activeRoot?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (directFocus != null && directFocus.packageName?.toString() != packageName) {
            return directFocus
        }
        for (window in windows) {
            val root = window.root ?: continue
            if (root.packageName?.toString() == packageName) continue
            val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            if (focused != null && focused.packageName?.toString() != packageName) {
                return focused
            }
        }
        return null
    }

    private fun insertTextIntoNode(node: AccessibilityNodeInfo, text: String): Boolean {
        if (text.isEmpty()) return true
        val existing = node.text?.toString() ?: ""
        val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) node.hintText?.toString() else null
        val safeExisting = if (hint != null && existing == hint && node.isShowingHintText) "" else existing

        val selStart = node.textSelectionStart.coerceIn(0, safeExisting.length)
        val selEnd = node.textSelectionEnd.coerceIn(0, safeExisting.length)
        val minIdx = minOf(selStart, selEnd)
        val maxIdx = maxOf(selStart, selEnd)

        val updated = safeExisting.substring(0, minIdx) + text + safeExisting.substring(maxIdx)
        val bundle = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, updated)
        }
        val ok = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, bundle)
        if (ok) {
            val newCursor = minIdx + text.length
            val selBundle = Bundle().apply {
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, newCursor)
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, newCursor)
            }
            node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selBundle)
        }
        return ok
    }

    private fun executeSpecialKeyOnNode(node: AccessibilityNodeInfo, cmd: KeyboardCommand): Boolean {
        return when (cmd.keyCode) {
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (node.isMultiLine) {
                    insertTextIntoNode(node, "\n")
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
                } else {
                    insertTextIntoNode(node, "\n")
                }
            }
            KeyEvent.KEYCODE_SPACE -> insertTextIntoNode(node, " ")
            KeyEvent.KEYCODE_TAB -> insertTextIntoNode(node, "\t")
            KeyEvent.KEYCODE_DEL -> {
                val existing = node.text?.toString() ?: return true
                if (existing.isEmpty()) return true
                val selStart = node.textSelectionStart.coerceIn(0, existing.length)
                val selEnd = node.textSelectionEnd.coerceIn(0, existing.length)
                val (newText, newCursor) = if (selStart != selEnd) {
                    val min = minOf(selStart, selEnd)
                    val max = maxOf(selStart, selEnd)
                    existing.removeRange(min, max) to min
                } else if (selStart > 0) {
                    existing.removeRange(selStart - 1, selStart) to (selStart - 1)
                } else {
                    existing.dropLast(1) to (existing.length - 1).coerceAtLeast(0)
                }
                val bundle = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, newText)
                }
                val ok = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, bundle)
                if (ok) {
                    val selBundle = Bundle().apply {
                        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, newCursor)
                        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, newCursor)
                    }
                    node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selBundle)
                }
                ok
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> moveCursorBy(node, -1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> moveCursorBy(node, 1)
            KeyEvent.KEYCODE_MOVE_HOME -> moveCursorAbsolute(node, 0)
            KeyEvent.KEYCODE_MOVE_END -> moveCursorAbsolute(node, node.text?.length ?: 0)
            KeyEvent.KEYCODE_ESCAPE -> performGlobalAction(GLOBAL_ACTION_BACK)
            else -> true
        }
    }

    private fun executeShortcutOnNode(node: AccessibilityNodeInfo, cmd: KeyboardCommand): Boolean {
        val hasCtrl = (cmd.modifiers and KeyboardKeyMapper.MOD_CTRL) != 0
        if (hasCtrl) {
            return when (cmd.keyCode) {
                KeyEvent.KEYCODE_A -> {
                    val len = node.text?.length ?: 0
                    val b = Bundle().apply {
                        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
                        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, len)
                    }
                    node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, b)
                }
                KeyEvent.KEYCODE_C -> node.performAction(AccessibilityNodeInfo.ACTION_COPY)
                KeyEvent.KEYCODE_V -> node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
                KeyEvent.KEYCODE_X -> node.performAction(AccessibilityNodeInfo.ACTION_CUT)
                else -> false
            }
        }
        return false
    }

    private fun moveCursorBy(node: AccessibilityNodeInfo, delta: Int): Boolean {
        val len = node.text?.length ?: 0
        val current = node.textSelectionEnd.coerceIn(0, len)
        return moveCursorAbsolute(node, (current + delta).coerceIn(0, len))
    }

    private fun moveCursorAbsolute(node: AccessibilityNodeInfo, pos: Int): Boolean {
        val b = Bundle().apply {
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, pos)
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, pos)
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, b)
    }

    companion object {
        @Volatile
        var instance: KeyboardMacroAccessibilityService? = null
            private set

        fun isRunning(): Boolean = instance != null
    }
}
