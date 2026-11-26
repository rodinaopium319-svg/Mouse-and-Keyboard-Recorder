package com.example.service

import android.content.ComponentName
import android.content.Context
import android.graphics.Color
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.provider.Settings
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.example.MacroRecorderApplication
import com.example.data.model.EnterKeyBehavior
import com.example.data.model.KeyActionType
import com.example.data.model.KeyboardCommand
import com.example.data.model.MacroPlaybackSettings
import com.example.engine.KeyboardKeyMapper

/**
 * Lightweight high-speed InputMethodService paired with AccessibilityService.
 * When active as the current keyboard, macro text runs directly through
 * InputConnection.commitText(batch, 1) — eliminating Accessibility ACTION_SET_TEXT
 * full-buffer IPC overhead and physically preventing placeholder leakage.
 */
class MacroFastInputMethodService : InputMethodService() {

    private var statusLabelView: TextView? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        MacroRecorderApplication.engine.refreshSystemPermissions()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) {
            instance = null
        }
        MacroRecorderApplication.engine.refreshSystemPermissions()
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        MacroRecorderApplication.engine.refreshSystemPermissions()
        updateBarLabel()
    }

    override fun onFinishInput() {
        super.onFinishInput()
        MacroRecorderApplication.engine.refreshSystemPermissions()
    }

    override fun onCreateInputView(): View {
        val density = resources.displayMetrics.density
        val padH = (10 * density).toInt()
        val padV = (6 * density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#F0F0F0"))
            setPadding(padH, padV, padH, padV)
        }

        val label = TextView(this).apply {
            text = "Fast Macro IME Active (AR/EN)"
            setTextColor(Color.parseColor("#111827"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        statusLabelView = label

        val btnSwitch = Button(this).apply {
            text = "Switch Keyboard"
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setOnClickListener {
                val switched = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    switchToPreviousInputMethod()
                } else {
                    false
                }
                if (!switched) {
                    val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                    imm?.showInputMethodPicker()
                }
            }
        }

        val btnFloat = Button(this).apply {
            text = "Float"
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setOnClickListener {
                MacroRecorderApplication.engine.openMainWindowFromService()
            }
        }

        root.addView(label)
        root.addView(btnFloat)
        root.addView(btnSwitch)
        return root
    }

    private fun updateBarLabel() {
        val label = statusLabelView ?: return
        val activeRec = MacroRecorderApplication.engine.activeRecording.value
        val speedLbl = MacroRecorderApplication.engine.playbackSettings.value.speedDisplayLabel()
        label.post {
            label.text = "Fast IME: ${activeRec.name} ($speedLbl)"
        }
    }

    fun isInputConnectionReady(): Boolean {
        val ic = currentInputConnection ?: return false
        val info = currentInputEditorInfo
        if (info != null && isPasswordEditor(info)) return false
        return ic != null
    }

    fun commitTextBatch(text: String): Boolean {
        if (text.isEmpty()) return true
        val info = currentInputEditorInfo
        if (info != null && isPasswordEditor(info)) return false
        val ic = currentInputConnection ?: return false
        return ic.commitText(text, 1)
    }

    fun executeCommand(
        cmd: KeyboardCommand,
        settings: MacroPlaybackSettings,
        accessibilityService: KeyboardMacroAccessibilityService?
    ): Boolean {
        val info = currentInputEditorInfo
        if (info != null && isPasswordEditor(info)) return false
        val ic = currentInputConnection ?: return false

        return when (cmd.type) {
            KeyActionType.TEXT_CHAR -> ic.commitText(cmd.textValue, 1)
            KeyActionType.SPECIAL_KEY -> executeSpecialKey(ic, info, cmd, settings, accessibilityService)
            KeyActionType.SHORTCUT -> executeShortcut(ic, info, cmd, accessibilityService)
            KeyActionType.DELAY -> true
        }
    }

    private fun executeSpecialKey(
        ic: InputConnection,
        info: EditorInfo?,
        cmd: KeyboardCommand,
        settings: MacroPlaybackSettings,
        accessibilityService: KeyboardMacroAccessibilityService?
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
                    ic.commitText("\n", 1)
                } else {
                    dispatchSendOrEnter(ic, info, accessibilityService)
                }
            }
            KeyEvent.KEYCODE_SPACE -> ic.commitText(" ", 1)
            KeyEvent.KEYCODE_TAB -> ic.commitText("\t", 1)
            KeyEvent.KEYCODE_DEL -> {
                val selected = ic.getSelectedText(0)
                if (!selected.isNullOrEmpty()) {
                    ic.commitText("", 1)
                } else {
                    ic.deleteSurroundingText(1, 0) || sendDownUpKey(ic, KeyEvent.KEYCODE_DEL)
                }
            }
            KeyEvent.KEYCODE_FORWARD_DEL -> {
                val selected = ic.getSelectedText(0)
                if (!selected.isNullOrEmpty()) {
                    ic.commitText("", 1)
                } else {
                    ic.deleteSurroundingText(0, 1) || sendDownUpKey(ic, KeyEvent.KEYCODE_FORWARD_DEL)
                }
            }
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_MOVE_HOME,
            KeyEvent.KEYCODE_MOVE_END -> sendDownUpKey(ic, cmd.keyCode)
            KeyEvent.KEYCODE_ESCAPE -> accessibilityService?.performBackAction() ?: sendDownUpKey(ic, KeyEvent.KEYCODE_ESCAPE)
            else -> true
        }
    }

    private fun executeShortcut(
        ic: InputConnection,
        info: EditorInfo?,
        cmd: KeyboardCommand,
        accessibilityService: KeyboardMacroAccessibilityService?
    ): Boolean {
        val hasCtrl = (cmd.modifiers and KeyboardKeyMapper.MOD_CTRL) != 0
        if (!hasCtrl) return false
        return when (cmd.keyCode) {
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER ->
                dispatchSendOrEnter(ic, info, accessibilityService)
            KeyEvent.KEYCODE_A -> ic.performContextMenuAction(android.R.id.selectAll)
            KeyEvent.KEYCODE_C -> ic.performContextMenuAction(android.R.id.copy)
            KeyEvent.KEYCODE_V -> ic.performContextMenuAction(android.R.id.paste)
            KeyEvent.KEYCODE_X -> ic.performContextMenuAction(android.R.id.cut)
            else -> false
        }
    }

    private fun dispatchSendOrEnter(
        ic: InputConnection,
        info: EditorInfo?,
        accessibilityService: KeyboardMacroAccessibilityService?
    ): Boolean {
        // 1. Prefer Accessibility verified Send button click in chat composers (WhatsApp/Telegram)
        if (accessibilityService != null && accessibilityService.dispatchSendOrImeEnterFromExternal()) {
            return true
        }
        // 2. Fallback to IME Editor Action
        val action = (info?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
        if (action == EditorInfo.IME_ACTION_SEND ||
            action == EditorInfo.IME_ACTION_GO ||
            action == EditorInfo.IME_ACTION_SEARCH ||
            action == EditorInfo.IME_ACTION_DONE
        ) {
            if (ic.performEditorAction(action)) return true
        }
        if (ic.performEditorAction(EditorInfo.IME_ACTION_SEND)) return true
        return sendDownUpKey(ic, KeyEvent.KEYCODE_ENTER)
    }

    private fun sendDownUpKey(ic: InputConnection, keyCode: Int): Boolean {
        val now = android.os.SystemClock.uptimeMillis()
        val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0)
        val up = KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0)
        return ic.sendKeyEvent(down) && ic.sendKeyEvent(up)
    }

    private fun isPasswordEditor(info: EditorInfo): Boolean {
        val type = info.inputType
        val cls = type and InputType.TYPE_MASK_CLASS
        val variation = type and InputType.TYPE_MASK_VARIATION
        return when (cls) {
            InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }

    companion object {
        @Volatile
        var instance: MacroFastInputMethodService? = null
            private set

        fun isImeEnabled(context: Context): Boolean {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return false
            val targetCls = MacroFastInputMethodService::class.java.name
            return imm.enabledInputMethodList.any {
                it.packageName == context.packageName && it.serviceName == targetCls
            }
        }

        fun isImeSelected(context: Context): Boolean {
            if (instance != null) return true
            val currentId = runCatching {
                Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            }.getOrNull().orEmpty()
            val expected = ComponentName(context, MacroFastInputMethodService::class.java)
            return currentId == expected.flattenToString() || currentId == expected.flattenToShortString()
        }
    }
}
