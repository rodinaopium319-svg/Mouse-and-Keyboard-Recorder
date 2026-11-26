package com.example.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.MacroRecorderApplication
import com.example.data.model.EnterKeyBehavior
import com.example.data.model.KeyActionType
import com.example.data.model.KeyboardCommand
import com.example.data.model.MacroPlaybackSettings
import com.example.engine.KeyboardKeyMapper

class KeyboardMacroAccessibilityService : AccessibilityService() {

    private var lastObservedNodeHash: Int = 0
    private var lastObservedText: String = ""

    @Volatile
    private var pendingClearPackage: String? = null
    @Volatile
    private var pendingClearPreviousText: String? = null
    @Volatile
    private var pendingClearTimestampMs: Long = 0L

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
        if (event.isPassword) return
        val source = event.source
        if (source != null && source.isPassword) {
            source.recycle()
            return
        }
        source?.recycle()

        if (event.packageName?.toString() == packageName) return

        if (event.eventType == AccessibilityEvent.TYPE_VIEW_FOCUSED ||
            event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        ) {
            lastObservedNodeHash = event.source?.hashCode() ?: 0
            lastObservedText = event.text.joinToString("")
            clearPendingSendState()
        }
    }

    fun isWaitingForPostSendClear(): Boolean {
        val pkg = pendingClearPackage ?: return false
        if (System.currentTimeMillis() - pendingClearTimestampMs > 250L) {
            clearPendingSendState()
            return false
        }
        val focused = findExternalFocusedInputNode() ?: run {
            clearPendingSendState()
            return false
        }
        focused.refresh()
        if (focused.packageName?.toString() != pkg) {
            clearPendingSendState()
            return false
        }
        val currentText = extractEditableText(focused)
        val prevText = pendingClearPreviousText ?: ""
        if (currentText.isEmpty() || currentText != prevText) {
            clearPendingSendState()
            return false
        }
        return true
    }

    private fun clearPendingSendState() {
        pendingClearPackage = null
        pendingClearPreviousText = null
        pendingClearTimestampMs = 0L
    }

    fun executeCommand(
        cmd: KeyboardCommand,
        settings: MacroPlaybackSettings = MacroRecorderApplication.engine.playbackSettings.value
    ): Boolean {
        val focusedNode = findExternalFocusedInputNode() ?: return false
        focusedNode.refresh()

        if (focusedNode.isPassword) {
            return false
        }

        return when (cmd.type) {
            KeyActionType.TEXT_CHAR -> insertTextIntoNode(focusedNode, cmd.textValue)
            KeyActionType.SPECIAL_KEY -> executeSpecialKeyOnNode(focusedNode, cmd, settings)
            KeyActionType.SHORTCUT -> executeShortcutOnNode(focusedNode, cmd, settings)
            KeyActionType.DELAY -> true
        }
    }

    private fun findExternalFocusedInputNode(): AccessibilityNodeInfo? {
        val activeRoot = rootInActiveWindow
        val directFocus = activeRoot?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (directFocus != null && directFocus.packageName?.toString() != packageName && directFocus.isEditable) {
            return directFocus
        }
        var fallbackWindowFocus: AccessibilityNodeInfo? = null
        for (window in windows) {
            val root = window.root ?: continue
            if (root.packageName?.toString() == packageName) continue
            val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            if (focused != null && focused.packageName?.toString() != packageName) {
                if (focused.isEditable) return focused
                if (fallbackWindowFocus == null) fallbackWindowFocus = focused
            }
        }
        return directFocus?.takeIf { it.packageName?.toString() != packageName } ?: fallbackWindowFocus
    }

    private fun extractEditableText(node: AccessibilityNodeInfo): String {
        val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) node.hintText else null
        val showingHint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) node.isShowingHintText else false
        val tooltip = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) node.tooltipText else null
        return resolveEditableText(
            rawText = node.text,
            hintText = hint,
            isShowingHintText = showingHint,
            contentDescription = node.contentDescription,
            tooltipText = tooltip,
            extras = node.extras,
            selectionStart = node.textSelectionStart,
            selectionEnd = node.textSelectionEnd
        )
    }

    private fun insertTextIntoNode(node: AccessibilityNodeInfo, text: String): Boolean {
        if (text.isEmpty()) return true
        clearPendingSendState()

        val safeExisting = extractEditableText(node)
        val rawStart = node.textSelectionStart
        val rawEnd = node.textSelectionEnd

        // Never treat unknown (-1) selection as index 0, which causes character reversal/prepending!
        val (insertStart, insertEnd) = if (rawStart < 0 || rawEnd < 0) {
            safeExisting.length to safeExisting.length
        } else {
            val s = rawStart.coerceIn(0, safeExisting.length)
            val e = rawEnd.coerceIn(0, safeExisting.length)
            if (s == e) {
                s to s
            } else {
                // Only collapse to end if selection looks like an active IME span glitch during rapid append
                maxOf(s, e) to maxOf(s, e)
            }
        }

        val updated = safeExisting.substring(0, insertStart) + text + safeExisting.substring(insertEnd)
        val bundle = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, updated)
        }
        val ok = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, bundle)
        if (ok) {
            val newCursor = (insertStart + text.length).coerceIn(0, updated.length)
            val selBundle = Bundle().apply {
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, newCursor)
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, newCursor)
            }
            node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selBundle)
        }
        return ok
    }

    private fun executeSpecialKeyOnNode(
        node: AccessibilityNodeInfo,
        cmd: KeyboardCommand,
        settings: MacroPlaybackSettings
    ): Boolean {
        return when (cmd.keyCode) {
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                val hasShift = (cmd.modifiers and KeyboardKeyMapper.MOD_SHIFT) != 0
                val hasCtrl = (cmd.modifiers and KeyboardKeyMapper.MOD_CTRL) != 0
                val shouldSend = when (settings.enterKeyBehavior) {
                    EnterKeyBehavior.SEND_MESSAGE -> !hasShift
                    EnterKeyBehavior.INSERT_NEWLINE -> hasCtrl
                }
                if (!shouldSend) {
                    insertTextIntoNode(node, "\n")
                } else {
                    dispatchSendOrImeEnter(node)
                }
            }
            KeyEvent.KEYCODE_SPACE -> insertTextIntoNode(node, " ")
            KeyEvent.KEYCODE_TAB -> insertTextIntoNode(node, "\t")
            KeyEvent.KEYCODE_DEL -> {
                clearPendingSendState()
                val existing = extractEditableText(node)
                if (existing.isEmpty()) return true
                val rawStart = node.textSelectionStart
                val rawEnd = node.textSelectionEnd
                val (newText, newCursor) = if (rawStart < 0 || rawEnd < 0) {
                    existing.dropLast(1) to (existing.length - 1).coerceAtLeast(0)
                } else {
                    val selStart = rawStart.coerceIn(0, existing.length)
                    val selEnd = rawEnd.coerceIn(0, existing.length)
                    if (selStart != selEnd) {
                        val min = minOf(selStart, selEnd)
                        val max = maxOf(selStart, selEnd)
                        existing.removeRange(min, max) to min
                    } else if (selStart > 0) {
                        existing.removeRange(selStart - 1, selStart) to (selStart - 1)
                    } else {
                        existing.dropLast(1) to (existing.length - 1).coerceAtLeast(0)
                    }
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
            KeyEvent.KEYCODE_FORWARD_DEL -> {
                clearPendingSendState()
                val existing = extractEditableText(node)
                if (existing.isEmpty()) return true
                val rawStart = node.textSelectionStart
                val pos = if (rawStart < 0) existing.length else rawStart.coerceIn(0, existing.length)
                if (pos >= existing.length) return true
                val newText = existing.removeRange(pos, pos + 1)
                val bundle = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, newText)
                }
                val ok = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, bundle)
                if (ok) moveCursorAbsolute(node, pos.coerceIn(0, newText.length))
                ok
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> moveCursorBy(node, -1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> moveCursorBy(node, 1)
            KeyEvent.KEYCODE_MOVE_HOME -> moveCursorAbsolute(node, 0)
            KeyEvent.KEYCODE_MOVE_END -> moveCursorAbsolute(node, extractEditableText(node).length)
            KeyEvent.KEYCODE_ESCAPE -> performGlobalAction(GLOBAL_ACTION_BACK)
            else -> true
        }
    }

    private fun dispatchSendOrImeEnter(focusedNode: AccessibilityNodeInfo): Boolean {
        val preSendText = extractEditableText(focusedNode)
        val pkg = focusedNode.packageName?.toString()

        // 1. Prefer verified Send button node in chat apps (WhatsApp, Telegram, etc.)
        //    so multi-line chat composers actually SEND instead of inserting a newline!
        val sendBtn = findVerifiedSendButtonNode(focusedNode)
        if (sendBtn != null) {
            val clicked = sendBtn.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            sendBtn.recycle()
            if (clicked) {
                if (preSendText.isNotEmpty() && pkg != null) {
                    pendingClearPackage = pkg
                    pendingClearPreviousText = preSendText
                    pendingClearTimestampMs = System.currentTimeMillis()
                }
                return true
            }
        }

        // 2. Fallback: IME Enter action (search bars, forms, apps with Enter-is-Send enabled)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val imeSent = focusedNode.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
            if (imeSent) {
                if (preSendText.isNotEmpty() && pkg != null) {
                    pendingClearPackage = pkg
                    pendingClearPreviousText = preSendText
                    pendingClearTimestampMs = System.currentTimeMillis()
                }
                return true
            }
        }

        // 3. Final fallback for plain multi-line editors without Send button
        return if (focusedNode.isMultiLine) {
            insertTextIntoNode(focusedNode, "\n")
        } else {
            false
        }
    }

    private fun findVerifiedSendButtonNode(focusedNode: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val targetPkg = focusedNode.packageName?.toString() ?: return null
        val root = findWindowRootForPackage(targetPkg) ?: return null

        val inputRect = Rect()
        focusedNode.getBoundsInScreen(inputRect)

        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var bestMatch: AccessibilityNodeInfo? = null

        while (queue.isNotEmpty()) {
            val candidate = queue.removeFirst()
            if (candidate.packageName?.toString() == targetPkg &&
                candidate.isClickable &&
                candidate.isEnabled &&
                !candidate.isEditable &&
                !candidate.isPassword &&
                isVerifiedSendControl(candidate, inputRect)
            ) {
                bestMatch = candidate
                break
            }
            for (i in 0 until candidate.childCount) {
                candidate.getChild(i)?.let { queue.add(it) }
            }
        }
        return bestMatch
    }

    private fun findWindowRootForPackage(targetPkg: String): AccessibilityNodeInfo? {
        val active = rootInActiveWindow
        if (active != null && active.packageName?.toString() == targetPkg) {
            return active
        }
        for (window in windows) {
            val root = window.root ?: continue
            if (root.packageName?.toString() == targetPkg) return root
        }
        return null
    }

    private fun isVerifiedSendControl(node: AccessibilityNodeInfo, inputRect: Rect): Boolean {
        val cls = node.className?.toString() ?: ""
        val isButtonLike = cls.contains("Button", ignoreCase = true) ||
            cls.contains("ImageView", ignoreCase = true) ||
            cls.contains("ImageButton", ignoreCase = true) ||
            cls.contains("FrameLayout", ignoreCase = true)
        if (!isButtonLike) return false

        val rect = Rect()
        node.getBoundsInScreen(rect)
        // Must sit adjacent to the focused composer bar vertically (never top toolbar / list item)
        if (!inputRect.isEmpty && (rect.bottom < inputRect.top - 140 || rect.top > inputRect.bottom + 140)) {
            return false
        }

        val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
        val viewId = node.viewIdResourceName?.trim()?.lowercase().orEmpty()

        // Strictly reject mic / voice note / attach / camera / emoji buttons
        val forbiddenTerms = listOf("voice", "audio", "record", "mic", "attach", "camera", "emoji", "sticker", "صوت", "مرفق", "كاميرا")
        if (forbiddenTerms.any { desc.contains(it) || viewId.contains(it) }) {
            return false
        }

        val idMatched = viewId.endsWith(":id/send") ||
            viewId.endsWith(":id/send_button") ||
            viewId.endsWith(":id/chat_send_button") ||
            viewId.endsWith(":id/message_send_button") ||
            viewId.endsWith(":id/btn_send")

        val exactSendDescs = setOf("send", "send message", "إرسال", "ارسال", "أرسل")
        val descMatched = desc in exactSendDescs

        return idMatched || descMatched
    }

    private fun executeShortcutOnNode(
        node: AccessibilityNodeInfo,
        cmd: KeyboardCommand,
        settings: MacroPlaybackSettings
    ): Boolean {
        val hasCtrl = (cmd.modifiers and KeyboardKeyMapper.MOD_CTRL) != 0
        if (hasCtrl) {
            return when (cmd.keyCode) {
                KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    dispatchSendOrImeEnter(node)
                }
                KeyEvent.KEYCODE_A -> {
                    val len = extractEditableText(node).length
                    val b = Bundle().apply {
                        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
                        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, len)
                    }
                    node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, b)
                }
                KeyEvent.KEYCODE_C -> node.performAction(AccessibilityNodeInfo.ACTION_COPY)
                KeyEvent.KEYCODE_V -> {
                    clearPendingSendState()
                    val pasted = node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
                    if (pasted) {
                        node.refresh()
                        val endPos = extractEditableText(node).length
                        moveCursorAbsolute(node, endPos)
                    }
                    pasted
                }
                KeyEvent.KEYCODE_X -> node.performAction(AccessibilityNodeInfo.ACTION_CUT)
                else -> false
            }
        }
        return false
    }

    private fun moveCursorBy(node: AccessibilityNodeInfo, delta: Int): Boolean {
        val len = extractEditableText(node).length
        val rawEnd = node.textSelectionEnd
        val current = if (rawEnd < 0) len else rawEnd.coerceIn(0, len)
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
        private const val COMPAT_BOOLEAN_PROPERTY_KEY =
            "androidx.view.accessibility.AccessibilityNodeInfoCompat.BOOLEAN_PROPERTY_KEY"
        private const val COMPAT_HINT_TEXT_KEY =
            "androidx.view.accessibility.AccessibilityNodeInfoCompat.HINT_TEXT_KEY"
        private const val CORE_COMPAT_HINT_TEXT_KEY =
            "androidx.core.view.accessibility.AccessibilityNodeInfoCompat.HINT_TEXT_KEY"
        private const val COMPAT_TOOLTIP_TEXT_KEY =
            "androidx.view.accessibility.AccessibilityNodeInfoCompat.TOOLTIP_TEXT_KEY"
        private const val COMPAT_BOOLEAN_IS_SHOWING_HINT = 0x04000000

        @Volatile
        var instance: KeyboardMacroAccessibilityService? = null
            private set

        fun isRunning(): Boolean = instance != null

        internal fun normalizeForHintComparison(text: CharSequence?): String {
            if (text.isNullOrEmpty()) return ""
            val sb = StringBuilder(text.length)
            var lastWasSpace = true
            for (i in text.indices) {
                val ch = text[i]
                if (Character.getType(ch) == Character.FORMAT.toInt()) continue
                if (ch == '\u2026') {
                    sb.append("...")
                    lastWasSpace = false
                    continue
                }
                if (ch.isWhitespace()) {
                    if (!lastWasSpace) {
                        sb.append(' ')
                        lastWasSpace = true
                    }
                } else {
                    sb.append(ch)
                    lastWasSpace = false
                }
            }
            return sb.toString().trim()
        }

        internal fun resolveEditableText(
            rawText: CharSequence?,
            hintText: CharSequence?,
            isShowingHintText: Boolean,
            contentDescription: CharSequence?,
            tooltipText: CharSequence?,
            extras: Bundle?,
            selectionStart: Int,
            selectionEnd: Int
        ): String {
            if (isShowingHintText) return ""
            val compatBoolProps = extras?.getInt(COMPAT_BOOLEAN_PROPERTY_KEY, 0) ?: 0
            if ((compatBoolProps and COMPAT_BOOLEAN_IS_SHOWING_HINT) != 0) return ""

            val raw = rawText?.toString() ?: ""
            if (raw.isEmpty()) return ""

            val noCursorAfterText = selectionStart <= 0 && selectionEnd <= 0
            val rawNorm = normalizeForHintComparison(raw)
            if (rawNorm.isEmpty()) {
                return if (noCursorAfterText) "" else raw
            }

            if (noCursorAfterText) {
                val explicitHints = listOfNotNull(
                    hintText,
                    extras?.getCharSequence(COMPAT_HINT_TEXT_KEY),
                    extras?.getCharSequence(CORE_COMPAT_HINT_TEXT_KEY)
                )
                for (candidate in explicitHints) {
                    val hintNorm = normalizeForHintComparison(candidate)
                    if (hintNorm.isNotEmpty() && rawNorm == hintNorm) {
                        return ""
                    }
                }

                val secondaryPlaceholders = listOfNotNull(
                    contentDescription,
                    tooltipText,
                    extras?.getCharSequence(COMPAT_TOOLTIP_TEXT_KEY)
                )
                for (candidate in secondaryPlaceholders) {
                    val candNorm = normalizeForHintComparison(candidate)
                    if (candNorm.isNotEmpty() && rawNorm == candNorm) {
                        return ""
                    }
                }
            }

            return raw
        }
    }
}
