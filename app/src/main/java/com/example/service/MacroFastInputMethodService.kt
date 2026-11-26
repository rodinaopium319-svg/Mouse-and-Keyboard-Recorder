package com.example.service

import android.content.ComponentName
import android.content.Context
import android.inputmethodservice.InputMethodService
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import com.example.MacroRecorderApplication
import com.example.data.model.KeyboardCommand
import com.example.data.model.MacroPlaybackSettings
import com.example.engine.ImeTextTarget
import com.example.engine.InputConnectionTextTarget
import com.example.engine.LiveAccessibilityEventBridge
import com.example.engine.RsmkEditorSendHandler
import java.util.concurrent.atomic.AtomicLong

/**
 * Headless / Zero-UI high-speed InputMethodService paired with RSMKFastTypingEngine.
 *
 * - Renders ZERO visual UI, ZERO buttons (no Switch Keyboard / Float bar), and reserves ZERO
 *   screen insets so WhatsApp/Telegram composers remain completely unobstructed.
 * - Exposes a field-locked InputConnectionTextTarget for per-grapheme commitText(grapheme, 1)
 *   execution, while preserving real key events for Shortcuts / KeyDown / KeyUp and delegating
 *   external Send-button UI interactions cleanly via AccessibilityEventBridge.
 */
class MacroFastInputMethodService : InputMethodService() {

    @Volatile
    private var cachedPasswordSession: Boolean = false

    private val editorSessionToken = AtomicLong(1L)

    private val textTarget: ImeTextTarget by lazy {
        InputConnectionTextTarget(
            inputConnectionProvider = { currentInputConnection },
            editorInfoProvider = { currentInputEditorInfo },
            sessionTokenProvider = { editorSessionToken.get() }
        )
    }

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
        cachedPasswordSession = false
        MacroRecorderApplication.engine.refreshSystemPermissions()
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onEvaluateInputViewShown(): Boolean = false

    override fun onShowInputRequested(flags: Int, configChange: Boolean): Boolean = false

    override fun onCreateCandidatesView(): View? = null

    override fun onCreateInputView(): View {
        // Fallback zero-size invisible stub in case an OEM ROM invokes onCreateInputView().
        return View(this).apply {
            visibility = View.GONE
            layoutParams = ViewGroup.LayoutParams(0, 0)
        }
    }

    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        outInsets.contentTopInsets = outInsets.visibleTopInsets
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION
        outInsets.touchableRegion.setEmpty()
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        editorSessionToken.incrementAndGet()
        cachedPasswordSession = attribute != null && isPasswordEditor(attribute)
        MacroRecorderApplication.engine.refreshImeActiveFast(true)
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        editorSessionToken.incrementAndGet()
        cachedPasswordSession = info != null && isPasswordEditor(info)
        MacroRecorderApplication.engine.refreshImeActiveFast(true)
    }

    override fun onFinishInput() {
        super.onFinishInput()
        cachedPasswordSession = false
        editorSessionToken.incrementAndGet()
    }

    fun isInputConnectionReady(): Boolean {
        if (cachedPasswordSession) return false
        val info = currentInputEditorInfo
        if (info != null && isPasswordEditor(info)) return false
        return currentInputConnection != null
    }

    fun getActiveTextTarget(): ImeTextTarget? {
        return if (currentInputConnection != null) textTarget else null
    }

    fun executeSingleCommand(
        cmd: KeyboardCommand,
        settings: MacroPlaybackSettings,
        accessibilityService: KeyboardMacroAccessibilityService?
    ): Boolean {
        val target = getActiveTextTarget() ?: return false
        val accBridge = if (accessibilityService != null) {
            LiveAccessibilityEventBridge { accessibilityService }
        } else {
            null
        }
        return RsmkEditorSendHandler.dispatchGeneralCommandOnIme(cmd, settings, target, accBridge).success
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
