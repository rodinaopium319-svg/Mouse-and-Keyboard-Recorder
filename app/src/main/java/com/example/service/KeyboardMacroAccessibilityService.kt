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
    private var cachedFocusedNode: AccessibilityNodeInfo? = null
    @Volatile
    private var cachedSendButtonNode: AccessibilityNodeInfo? = null
    @Volatile
    private var confirmedEditedNodeKey: String? = null
    @Volatile
    private var confirmedEditedTimestampMs: Long = 0L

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
        invalidateCaches()
        if (instance === this) {
            instance = null
        }
        MacroRecorderApplication.engine.setAccessibilityConnected(false)
    }

    override fun onInterrupt() {
        invalidateCaches()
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
        val eventPkg = event.packageName?.toString()
        source?.recycle()

        if (eventPkg == packageName) return

        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_FOCUSED,
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                lastObservedNodeHash = event.source?.hashCode() ?: 0
                lastObservedText = event.text.joinToString("")
                cachedFocusedNode = null
                cachedSendButtonNode = null
                confirmedEditedNodeKey = null
                confirmedEditedTimestampMs = 0L
                clearPendingSendState()
            }
            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> {
                lastObservedText = event.text.joinToString("")
            }
        }
    }

    private fun invalidateCaches() {
        cachedFocusedNode = null
        cachedSendButtonNode = null
        confirmedEditedNodeKey = null
        confirmedEditedTimestampMs = 0L
        clearPendingSendState()
    }

    private fun nodeIdentityKey(node: AccessibilityNodeInfo): String {
        val pkg = node.packageName?.toString().orEmpty()
        val viewId = node.viewIdResourceName.orEmpty()
        return "$pkg:${node.windowId}:$viewId"
    }

    private fun isNodeConfirmedEdited(node: AccessibilityNodeInfo): Boolean {
        val key = confirmedEditedNodeKey ?: return false
        if (System.currentTimeMillis() - confirmedEditedTimestampMs > 60_000L) {
            confirmedEditedNodeKey = null
            return false
        }
        return key == nodeIdentityKey(node)
    }

    private fun markNodeConfirmedEdited(node: AccessibilityNodeInfo) {
        confirmedEditedNodeKey = nodeIdentityKey(node)
        confirmedEditedTimestampMs = System.currentTimeMillis()
    }

    fun isWaitingForPostSendClear(): Boolean {
        val pkg = pendingClearPackage ?: return false
        if (System.currentTimeMillis() - pendingClearTimestampMs > 250L) {
            clearPendingSendState()
            return false
        }
        val focused = getValidFocusedInputNode() ?: run {
            clearPendingSendState()
            return false
        }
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

    fun performBackAction(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)

    fun insertBatchText(text: String): Boolean {
        if (text.isEmpty()) return true
        val focusedNode = getValidFocusedInputNode() ?: return false
        if (focusedNode.isPassword) return false
        return insertTextIntoNode(focusedNode, text)
    }

    fun dispatchSendOrImeEnterFromExternal(): Boolean {
        val focusedNode = getValidFocusedInputNode() ?: return false
        if (focusedNode.isPassword) return false
        return dispatchSendOrImeEnter(focusedNode)
    }

    fun executeCommand(
        cmd: KeyboardCommand,
        settings: MacroPlaybackSettings = MacroRecorderApplication.engine.playbackSettings.value
    ): Boolean {
        val focusedNode = getValidFocusedInputNode() ?: return false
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

    private fun getValidFocusedInputNode(): AccessibilityNodeInfo? {
        val cached = cachedFocusedNode
        if (cached != null) {
            val refreshed = runCatching { cached.refresh() }.getOrDefault(false)
            if (refreshed &&
                cached.isFocused &&
                cached.isEditable &&
                !cached.isPassword &&
                cached.packageName?.toString() != packageName
            ) {
                return cached
            }
            cachedFocusedNode = null
        }

        val fresh = findExternalFocusedInputNode() ?: return null
        runCatching { fresh.refresh() }
        if (fresh.isEditable && !fresh.isPassword && fresh.packageName?.toString() != packageName) {
            cachedFocusedNode = fresh
        }
        return fresh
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
        val alreadyConfirmed = isNodeConfirmedEdited(node)
        val resolved = resolveEditableText(
            rawText = node.text,
            hintText = hint,
            isShowingHintText = showingHint,
            contentDescription = node.contentDescription,
            tooltipText = tooltip,
            extras = node.extras,
            selectionStart = node.textSelectionStart,
            selectionEnd = node.textSelectionEnd,
            confirmedRealText = alreadyConfirmed
        )
        if (resolved.isEmpty()) {
            return ""
        }
        if (!alreadyConfirmed && node.isEditable && isGhostPlaceholderViaSelectionProbe(node, resolved)) {
            return ""
        }
        return resolved
    }

    /**
     * Non-destructive runtime probe for custom/obfuscated composers (e.g. WhatsApp/custom EditTexts)
     * that expose placeholder text in AccessibilityNodeInfo.text while omitting hintText and/or
     * reporting non-zero selection ranges. Android TextView's ACTION_SET_SELECTION checks real
     * underlying Editable length (0 on an empty composer showing only placeholder), so selecting
     * (raw.length, raw.length) fails or clamps below raw.length on ghost placeholders, while
     * succeeding on real user drafts (after which we restore the original selection).
     */
    private fun isGhostPlaceholderViaSelectionProbe(node: AccessibilityNodeInfo, resolvedText: String): Boolean {
        val supportsSelection = node.actionList.any {
            it.id == AccessibilityNodeInfo.ACTION_SET_SELECTION
        }
        if (!supportsSelection) return false

        val origStart = node.textSelectionStart
        val origEnd = node.textSelectionEnd
        val targetLen = resolvedText.length

        val setOk = moveCursorAbsolute(node, targetLen)
        val refreshed = runCatching { node.refresh() }.getOrDefault(false)
        val probedEnd = node.textSelectionEnd

        if (!setOk || (refreshed && probedEnd < targetLen)) {
            return true
        }

        // Real editable text confirmed -> restore original cursor/selection if it differed
        if (origStart >= 0 && origEnd >= 0 && (origStart != targetLen || origEnd != targetLen)) {
            moveCursorRange(node, origStart.coerceIn(0, targetLen), origEnd.coerceIn(0, targetLen))
            runCatching { node.refresh() }
        }
        markNodeConfirmedEdited(node)
        return false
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
                maxOf(s, e) to maxOf(s, e)
            }
        }

        val updated = safeExisting.substring(0, insertStart) + text + safeExisting.substring(insertEnd)
        val bundle = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, updated)
        }
        val ok = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, bundle)
        if (ok) {
            markNodeConfirmedEdited(node)
            val newCursor = (insertStart + text.length).coerceIn(0, updated.length)
            moveCursorAbsolute(node, newCursor)
        } else {
            cachedFocusedNode = null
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
                    if (newText.isNotEmpty()) markNodeConfirmedEdited(node) else confirmedEditedNodeKey = null
                    moveCursorAbsolute(node, newCursor)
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
                if (ok) {
                    if (newText.isNotEmpty()) markNodeConfirmedEdited(node) else confirmedEditedNodeKey = null
                    moveCursorAbsolute(node, pos.coerceIn(0, newText.length))
                }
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
        val sendBtn = findVerifiedSendButtonNode(focusedNode)
        if (sendBtn != null) {
            val clicked = sendBtn.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            if (clicked) {
                confirmedEditedNodeKey = null
                if (preSendText.isNotEmpty() && pkg != null) {
                    pendingClearPackage = pkg
                    pendingClearPreviousText = preSendText
                    pendingClearTimestampMs = System.currentTimeMillis()
                }
                return true
            } else {
                cachedSendButtonNode = null
            }
        }

        // 2. Fallback: IME Enter action (search bars, forms, apps with Enter-is-Send enabled)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val imeSent = focusedNode.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
            if (imeSent) {
                confirmedEditedNodeKey = null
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
        val inputRect = Rect()
        focusedNode.getBoundsInScreen(inputRect)

        // Fast-path 1: Reuse cached Send button only if refresh + strict Send verification pass
        // (prevents accidentally clicking Mic after text clears)
        val cachedBtn = cachedSendButtonNode
        if (cachedBtn != null) {
            val refreshed = runCatching { cachedBtn.refresh() }.getOrDefault(false)
            if (refreshed &&
                cachedBtn.packageName?.toString() == targetPkg &&
                cachedBtn.isClickable &&
                cachedBtn.isEnabled &&
                !cachedBtn.isEditable &&
                !cachedBtn.isPassword &&
                isVerifiedSendControl(cachedBtn, inputRect)
            ) {
                return cachedBtn
            }
            cachedSendButtonNode = null
        }

        // Fast-path 2: Search ancestors near composer bar (1..3 levels up) instead of scanning full chat RecyclerView
        var ancestor: AccessibilityNodeInfo? = focusedNode.parent
        var depth = 0
        while (ancestor != null && depth < 4) {
            val foundLocal = bfsSendControl(ancestor, targetPkg, inputRect, maxNodes = 45)
            if (foundLocal != null) {
                cachedSendButtonNode = foundLocal
                return foundLocal
            }
            ancestor = ancestor.parent
            depth++
        }

        // Fallback 3: Full window BFS
        val root = findWindowRootForPackage(targetPkg) ?: return null
        val foundRoot = bfsSendControl(root, targetPkg, inputRect, maxNodes = 600)
        if (foundRoot != null) {
            cachedSendButtonNode = foundRoot
        }
        return foundRoot
    }

    private fun bfsSendControl(
        startNode: AccessibilityNodeInfo,
        targetPkg: String,
        inputRect: Rect,
        maxNodes: Int
    ): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(startNode)
        var visited = 0
        while (queue.isNotEmpty() && visited < maxNodes) {
            val candidate = queue.removeFirst()
            visited++
            if (candidate.packageName?.toString() == targetPkg &&
                candidate.isClickable &&
                candidate.isEnabled &&
                !candidate.isEditable &&
                !candidate.isPassword &&
                isVerifiedSendControl(candidate, inputRect)
            ) {
                return candidate
            }
            for (i in 0 until candidate.childCount) {
                candidate.getChild(i)?.let { queue.add(it) }
            }
        }
        return null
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
        if (!inputRect.isEmpty && (rect.bottom < inputRect.top - 140 || rect.top > inputRect.bottom + 140)) {
            return false
        }

        val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
        val viewId = node.viewIdResourceName?.trim()?.lowercase().orEmpty()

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
                    moveCursorRange(node, 0, len)
                }
                KeyEvent.KEYCODE_C -> node.performAction(AccessibilityNodeInfo.ACTION_COPY)
                KeyEvent.KEYCODE_V -> {
                    clearPendingSendState()
                    val pasted = node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
                    if (pasted) {
                        runCatching { node.refresh() }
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
        return moveCursorRange(node, pos, pos)
    }

    private fun moveCursorRange(node: AccessibilityNodeInfo, start: Int, end: Int): Boolean {
        val b = Bundle().apply {
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, start)
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, end)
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

        internal fun stripInvisibleFormatChars(text: CharSequence?): String {
            if (text.isNullOrEmpty()) return ""
            val sb = StringBuilder(text.length)
            for (i in text.indices) {
                val ch = text[i]
                if (Character.getType(ch) == Character.FORMAT.toInt()) continue
                sb.append(ch)
            }
            return sb.toString()
        }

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
            val cleaned = sb.toString().trim()
            return if (cleaned.endsWith(":") || cleaned.endsWith("：")) {
                cleaned.dropLast(1).trim()
            } else {
                cleaned
            }
        }

        internal fun resolveEditableText(
            rawText: CharSequence?,
            hintText: CharSequence?,
            isShowingHintText: Boolean,
            contentDescription: CharSequence?,
            tooltipText: CharSequence?,
            extras: Bundle?,
            selectionStart: Int,
            selectionEnd: Int,
            confirmedRealText: Boolean = false
        ): String {
            if (isShowingHintText) return ""
            val compatBoolProps = extras?.getInt(COMPAT_BOOLEAN_PROPERTY_KEY, 0) ?: 0
            if ((compatBoolProps and COMPAT_BOOLEAN_IS_SHOWING_HINT) != 0) return ""

            val raw = rawText?.toString() ?: ""
            if (raw.isEmpty()) return ""

            // Only invisible bidi/format characters (e.g. LRM/RLM) with zero actual glyphs
            if (stripInvisibleFormatChars(raw).isEmpty()) return ""

            val noCursorAfterText = selectionStart <= 0 && selectionEnd <= 0
            val rawNorm = normalizeForHintComparison(raw)
            if (rawNorm.isEmpty()) {
                return if (noCursorAfterText && !confirmedRealText) "" else raw
            }

            if (!confirmedRealText) {
                val extraHintValues = buildList {
                    extras?.let { bundle ->
                        for (key in bundle.keySet()) {
                            if (key.contains("hint", ignoreCase = true) ||
                                key.contains("placeholder", ignoreCase = true)
                            ) {
                                @Suppress("DEPRECATION")
                                when (val v = bundle.get(key)) {
                                    is CharSequence -> add(v)
                                }
                            }
                        }
                    }
                }

                // Always compare normalized text against explicit hints and metadata regardless of
                // selectionStart/selectionEnd, because custom composers (e.g., WhatsApp MentionableEntry)
                // can expose non-zero selection ranges or stale flags alongside placeholder text.
                val explicitHints = listOfNotNull(
                    hintText,
                    extras?.getCharSequence(COMPAT_HINT_TEXT_KEY),
                    extras?.getCharSequence(CORE_COMPAT_HINT_TEXT_KEY)
                ) + extraHintValues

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
