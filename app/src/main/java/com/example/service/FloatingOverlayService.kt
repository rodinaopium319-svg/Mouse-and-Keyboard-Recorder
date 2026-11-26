package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CropSquare
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Minimize
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.example.MacroRecorderApplication
import com.example.MainActivity
import com.example.R
import com.example.data.model.FloatingMode
import com.example.data.model.MacroPlaybackSettings
import com.example.data.model.PlaybackBenchmarkMetrics
import com.example.data.model.PlaybackStatus
import com.example.data.model.RecorderStatus
import com.example.data.model.TimingMode
import com.example.ui.components.WindowsAppGlyph
import com.example.ui.components.WindowsButton
import com.example.ui.components.WindowsTrackBar
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.theme.WinPalette
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Pure Kotlin state tracker separating Expanded/Mini coordinates from the Floating Dot position
 * so dragging or restoring either mode preserves the exact user placement cleanly.
 */
internal class FloatingOverlayPositionTracker(
    initialExpandedX: Int = 40,
    initialExpandedY: Int = 220,
    initialDotX: Int = 0,
    initialDotY: Int = 0,
    initialHasDotPosition: Boolean = false
) {
    var expandedX: Int = initialExpandedX
        private set
    var expandedY: Int = initialExpandedY
        private set
    var dotX: Int = initialDotX
        private set
    var dotY: Int = initialDotY
        private set
    var hasDotPosition: Boolean = initialHasDotPosition
        private set

    fun clampPosition(x: Int, y: Int, screenW: Int, screenH: Int, winW: Int, winH: Int): Pair<Int, Int> {
        val maxX = (screenW - winW).coerceAtLeast(0)
        val maxY = (screenH - winH).coerceAtLeast(0)
        return x.coerceIn(0, maxX) to y.coerceIn(0, maxY)
    }

    fun positionForMode(
        mode: FloatingMode,
        screenW: Int,
        screenH: Int,
        winW: Int,
        winH: Int,
        expandedWidthHint: Int = winW
    ): Pair<Int, Int> {
        if (mode == FloatingMode.DOT) {
            if (!hasDotPosition) {
                val defaultX = expandedX + (expandedWidthHint - winW).coerceAtLeast(0)
                val (cx, cy) = clampPosition(defaultX, expandedY, screenW, screenH, winW, winH)
                dotX = cx
                dotY = cy
                hasDotPosition = true
            }
            return clampPosition(dotX, dotY, screenW, screenH, winW, winH)
        }
        return clampPosition(expandedX, expandedY, screenW, screenH, winW, winH)
    }

    fun updateDragBy(
        mode: FloatingMode,
        dx: Int,
        dy: Int,
        screenW: Int,
        screenH: Int,
        winW: Int,
        winH: Int
    ): Pair<Int, Int> {
        return if (mode == FloatingMode.DOT) {
            val (cx, cy) = clampPosition(dotX + dx, dotY + dy, screenW, screenH, winW, winH)
            dotX = cx
            dotY = cy
            hasDotPosition = true
            cx to cy
        } else {
            val (cx, cy) = clampPosition(expandedX + dx, expandedY + dy, screenW, screenH, winW, winH)
            expandedX = cx
            expandedY = cy
            cx to cy
        }
    }

    fun setAbsolutePosition(
        mode: FloatingMode,
        newX: Int,
        newY: Int,
        screenW: Int,
        screenH: Int,
        winW: Int,
        winH: Int
    ): Pair<Int, Int> {
        val (cx, cy) = clampPosition(newX, newY, screenW, screenH, winW, winH)
        if (mode == FloatingMode.DOT) {
            dotX = cx
            dotY = cy
            hasDotPosition = true
        } else {
            expandedX = cx
            expandedY = cy
        }
        return cx to cy
    }
}

private class OverlayLifecycleOwner : LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    private val store = ViewModelStore()

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry
    override val viewModelStore: ViewModelStore get() = store

    fun onCreate() {
        savedStateController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    fun onDestroy() {
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        store.clear()
    }
}

class FloatingOverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var positionPrefs: SharedPreferences
    private lateinit var positionTracker: FloatingOverlayPositionTracker

    private var composeView: ComposeView? = null
    private var lifecycleOwner: OverlayLifecycleOwner? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    private var dotOverlayView: FrameLayout? = null
    private var dotLayoutParams: WindowManager.LayoutParams? = null

    private var currentMode: FloatingMode = FloatingMode.HIDDEN
    private var isInputFocused: Boolean = false

    private var expandedWidthPx: Int = 0
    private var expandedHeightPx: Int = 0
    private var dotContainerSizePx: Int = 0
    private var dotVisualSizePx: Int = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        positionPrefs = getSharedPreferences(PREFS_OVERLAY_POSITIONS, Context.MODE_PRIVATE)
        val density = resources.displayMetrics.density
        expandedWidthPx = (310 * density).roundToInt()
        expandedHeightPx = (360 * density).roundToInt()
        dotContainerSizePx = (28 * density).roundToInt().coerceAtLeast(24)
        dotVisualSizePx = (13 * density).roundToInt().coerceAtLeast(10)

        positionTracker = FloatingOverlayPositionTracker(
            initialExpandedX = positionPrefs.getInt(KEY_EXPANDED_X, (20 * density).roundToInt()),
            initialExpandedY = positionPrefs.getInt(KEY_EXPANDED_Y, (110 * density).roundToInt()),
            initialDotX = positionPrefs.getInt(KEY_DOT_X, 0),
            initialDotY = positionPrefs.getInt(KEY_DOT_Y, 0),
            initialHasDotPosition = positionPrefs.getBoolean(KEY_HAS_DOT_POS, false)
        )
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_SHOW_EXPANDED
        if (action == ACTION_HIDE) {
            removeOverlay()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        startForegroundCompat()
        val targetMode = when (action) {
            ACTION_SHOW_MINI -> FloatingMode.MINI
            ACTION_SHOW_DOT -> FloatingMode.DOT
            else -> FloatingMode.EXPANDED
        }
        showOrUpdateOverlay(targetMode)
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        savePositions()
        removeOverlay()
    }

    private fun savePositions() {
        if (!::positionPrefs.isInitialized || !::positionTracker.isInitialized) return
        positionPrefs.edit()
            .putInt(KEY_EXPANDED_X, positionTracker.expandedX)
            .putInt(KEY_EXPANDED_Y, positionTracker.expandedY)
            .putInt(KEY_DOT_X, positionTracker.dotX)
            .putInt(KEY_DOT_Y, positionTracker.dotY)
            .putBoolean(KEY_HAS_DOT_POS, positionTracker.hasDotPosition)
            .apply()
    }

    private fun startForegroundCompat() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun showOrUpdateOverlay(mode: FloatingMode) {
        currentMode = mode
        if (mode == FloatingMode.DOT) {
            removeComposeOverlay()
            showOrUpdateDotOverlay()
            savePositions()
            return
        }

        removeDotOverlay()
        val dm = resources.displayMetrics
        val winW = if (mode == FloatingMode.MINI) (220 * dm.density).roundToInt() else expandedWidthPx
        val winH = if (mode == FloatingMode.MINI) (48 * dm.density).roundToInt() else expandedHeightPx
        val (targetX, targetY) = positionTracker.positionForMode(
            mode = mode,
            screenW = dm.widthPixels,
            screenH = dm.heightPixels,
            winW = winW,
            winH = winH
        )
        val lp = layoutParams ?: createLayoutParams(mode, targetX, targetY).also { layoutParams = it }
        lp.x = targetX
        lp.y = targetY
        updateLayoutParamsForMode(lp, mode)

        if (composeView == null) {
            val owner = OverlayLifecycleOwner().apply { onCreate() }
            lifecycleOwner = owner
            val view = ComposeView(this).apply {
                setViewTreeLifecycleOwner(owner)
                setViewTreeSavedStateRegistryOwner(owner)
                setViewTreeViewModelStoreOwner(owner)
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                setContent {
                    MyApplicationTheme {
                        FloatingOverlayContent(
                            onDragBy = { dx, dy ->
                                this@FloatingOverlayService.layoutParams?.let { params ->
                                    val metrics = resources.displayMetrics
                                    val w = if (params.width > 0) params.width else (220 * metrics.density).roundToInt()
                                    val h = if (params.height > 0) params.height else (48 * metrics.density).roundToInt()
                                    val (nx, ny) = positionTracker.updateDragBy(
                                        mode = currentMode,
                                        dx = dx.roundToInt(),
                                        dy = dy.roundToInt(),
                                        screenW = metrics.widthPixels,
                                        screenH = metrics.heightPixels,
                                        winW = w,
                                        winH = h
                                    )
                                    params.x = nx
                                    params.y = ny
                                    runCatching { windowManager.updateViewLayout(this, params) }
                                    savePositions()
                                }
                            },
                            onResizeBy = { dx, dy ->
                                val density = resources.displayMetrics.density
                                val minW = (255 * density).roundToInt()
                                val maxW = (resources.displayMetrics.widthPixels * 0.94f).roundToInt()
                                val minH = (260 * density).roundToInt()
                                val maxH = (resources.displayMetrics.heightPixels * 0.78f).roundToInt()
                                this@FloatingOverlayService.layoutParams?.let { params ->
                                    expandedWidthPx = (expandedWidthPx + dx.roundToInt()).coerceIn(minW, maxW)
                                    expandedHeightPx = (expandedHeightPx + dy.roundToInt()).coerceIn(minH, maxH)
                                    params.width = expandedWidthPx
                                    params.height = expandedHeightPx
                                    runCatching { windowManager.updateViewLayout(this, params) }
                                }
                            },
                            onInputFocusRequested = { focusable ->
                                setOverlayInputFocusable(focusable)
                            }
                        )
                    }
                }
            }
            composeView = view
            windowManager.addView(view, lp)
        } else {
            runCatching { windowManager.updateViewLayout(composeView, lp) }
        }
    }

    private fun showOrUpdateDotOverlay() {
        val dm = resources.displayMetrics
        val (dotX, dotY) = positionTracker.positionForMode(
            mode = FloatingMode.DOT,
            screenW = dm.widthPixels,
            screenH = dm.heightPixels,
            winW = dotContainerSizePx,
            winH = dotContainerSizePx,
            expandedWidthHint = expandedWidthPx
        )
        val lp = dotLayoutParams ?: createDotLayoutParams(dotX, dotY).also { dotLayoutParams = it }
        lp.x = dotX
        lp.y = dotY

        if (dotOverlayView == null) {
            val touchSlop = ViewConfiguration.get(this).scaledTouchSlop.toFloat()
            val dotContainer = FrameLayout(this).apply {
                contentDescription = "Restore Floating Window"
                isClickable = true
                isFocusable = false
                background = null
                elevation = 0f

                val dotView = View(context).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        // 100% opaque solid circle matching the red record dot scale in reference button #5
                        setColor(0xFFC62828.toInt())
                    }
                    alpha = 1.0f
                    elevation = 0f
                }
                val dotParams = FrameLayout.LayoutParams(dotVisualSizePx, dotVisualSizePx).apply {
                    gravity = Gravity.CENTER
                }
                addView(dotView, dotParams)
            }

            var downRawX = 0f
            var downRawY = 0f
            var startX = 0
            var startY = 0
            var dragging = false

            dotContainer.setOnTouchListener { view, event ->
                val params = dotLayoutParams ?: return@setOnTouchListener false
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downRawX = event.rawX
                        downRawY = event.rawY
                        startX = params.x
                        startY = params.y
                        dragging = false
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val deltaX = event.rawX - downRawX
                        val deltaY = event.rawY - downRawY
                        if (!dragging && hypot(deltaX.toDouble(), deltaY.toDouble()) >= touchSlop) {
                            dragging = true
                        }
                        if (dragging) {
                            val metrics = resources.displayMetrics
                            val (nx, ny) = positionTracker.setAbsolutePosition(
                                mode = FloatingMode.DOT,
                                newX = (startX + deltaX).roundToInt(),
                                newY = (startY + deltaY).roundToInt(),
                                screenW = metrics.widthPixels,
                                screenH = metrics.heightPixels,
                                winW = dotContainerSizePx,
                                winH = dotContainerSizePx
                            )
                            params.x = nx
                            params.y = ny
                            runCatching { windowManager.updateViewLayout(view, params) }
                        }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (dragging) {
                            savePositions()
                        } else {
                            view.performClick()
                            MacroRecorderApplication.engine.setFloatingMode(FloatingMode.EXPANDED)
                        }
                        dragging = false
                        true
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        if (dragging) {
                            savePositions()
                        }
                        dragging = false
                        true
                    }
                    else -> false
                }
            }

            dotOverlayView = dotContainer
            windowManager.addView(dotContainer, lp)
        } else {
            runCatching { windowManager.updateViewLayout(dotOverlayView, lp) }
        }
    }

    private fun createDotLayoutParams(xPos: Int, yPos: Int): WindowManager.LayoutParams {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        return WindowManager.LayoutParams(
            dotContainerSizePx,
            dotContainerSizePx,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = xPos
            y = yPos
        }
    }

    private fun setOverlayInputFocusable(focusable: Boolean) {
        if (isInputFocused == focusable) return
        isInputFocused = focusable
        val lp = layoutParams ?: return
        val view = composeView ?: return
        lp.flags = if (focusable) {
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        } else {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        }
        runCatching { windowManager.updateViewLayout(view, lp) }
    }

    private fun createLayoutParams(mode: FloatingMode, xPos: Int, yPos: Int): WindowManager.LayoutParams {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        return WindowManager.LayoutParams(
            if (mode == FloatingMode.MINI) WindowManager.LayoutParams.WRAP_CONTENT else expandedWidthPx,
            if (mode == FloatingMode.MINI) WindowManager.LayoutParams.WRAP_CONTENT else expandedHeightPx,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
            x = xPos
            y = yPos
        }
    }

    private fun updateLayoutParamsForMode(lp: WindowManager.LayoutParams, mode: FloatingMode) {
        if (mode == FloatingMode.MINI) {
            setOverlayInputFocusable(false)
            lp.width = WindowManager.LayoutParams.WRAP_CONTENT
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT
        } else {
            lp.width = expandedWidthPx
            lp.height = expandedHeightPx
        }
    }

    private fun removeComposeOverlay() {
        composeView?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        composeView = null
        lifecycleOwner?.onDestroy()
        lifecycleOwner = null
        layoutParams = null
        isInputFocused = false
    }

    private fun removeDotOverlay() {
        dotOverlayView?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        dotOverlayView = null
        dotLayoutParams = null
    }

    private fun removeOverlay() {
        removeComposeOverlay()
        removeDotOverlay()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.overlay_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        }
        val pendingOpen = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.overlay_notification_title))
            .setContentText(getString(R.string.overlay_notification_text))
            .setContentIntent(pendingOpen)
            .setOngoing(true)
            .build()
    }

    companion object {
        const val ACTION_SHOW_EXPANDED = "com.example.action.SHOW_EXPANDED"
        const val ACTION_SHOW_MINI = "com.example.action.SHOW_MINI"
        const val ACTION_SHOW_DOT = "com.example.action.SHOW_DOT"
        const val ACTION_HIDE = "com.example.action.HIDE"
        private const val CHANNEL_ID = "floating_macro_overlay"
        private const val NOTIFICATION_ID = 4102
        private const val PREFS_OVERLAY_POSITIONS = "floating_overlay_positions"
        private const val KEY_EXPANDED_X = "expanded_x"
        private const val KEY_EXPANDED_Y = "expanded_y"
        private const val KEY_DOT_X = "dot_x"
        private const val KEY_DOT_Y = "dot_y"
        private const val KEY_HAS_DOT_POS = "has_dot_pos"
    }
}

@Composable
private fun FloatingOverlayContent(
    onDragBy: (Float, Float) -> Unit,
    onResizeBy: (Float, Float) -> Unit,
    onInputFocusRequested: (Boolean) -> Unit
) {
    val engine = MacroRecorderApplication.engine
    val floatingMode by engine.floatingMode.collectAsStateWithLifecycle()
    val recorderStatus by engine.recorderStatus.collectAsStateWithLifecycle()
    val playbackStatus by engine.playbackStatus.collectAsStateWithLifecycle()
    val activeRecording by engine.activeRecording.collectAsStateWithLifecycle()
    val settings by engine.playbackSettings.collectAsStateWithLifecycle()
    val statusText by engine.statusText.collectAsStateWithLifecycle()
    val benchmarkMetrics by engine.benchmarkMetrics.collectAsStateWithLifecycle()
    val captureText by engine.inAppCaptureText.collectAsStateWithLifecycle()

    if (floatingMode == FloatingMode.MINI) {
        MiniFloatingBar(
            recorderStatus = recorderStatus,
            playbackStatus = playbackStatus,
            onDragBy = onDragBy,
            onRecordClick = {
                when (recorderStatus) {
                    RecorderStatus.IDLE -> engine.startRecording()
                    RecorderStatus.RECORDING -> engine.pauseRecording()
                    RecorderStatus.RECORDING_PAUSED -> engine.resumeRecording()
                }
            },
            onStopClick = {
                if (recorderStatus != RecorderStatus.IDLE) engine.stopRecording()
                if (playbackStatus != PlaybackStatus.IDLE) engine.stopPlayback()
            },
            onPlayClick = {
                when (playbackStatus) {
                    PlaybackStatus.IDLE -> engine.playOnce()
                    PlaybackStatus.PLAYING -> engine.pausePlayback()
                    PlaybackStatus.PAUSED -> engine.resumePlayback()
                }
            },
            onRestoreFloating = { engine.setFloatingMode(FloatingMode.EXPANDED) },
            onOpenFullApp = { engine.openMainWindowFromService() }
        )
    } else {
        ExpandedFloatingWindow(
            macroName = activeRecording.name,
            commandCount = activeRecording.commands.size,
            recorderStatus = recorderStatus,
            playbackStatus = playbackStatus,
            statusText = statusText,
            settings = settings,
            benchmarkMetrics = benchmarkMetrics,
            captureText = captureText,
            onCaptureTextChange = { engine.updateInAppCaptureText(it) },
            onDragBy = onDragBy,
            onResizeBy = onResizeBy,
            onInputFocusRequested = onInputFocusRequested,
            onMinimizeToDot = { engine.setFloatingMode(FloatingMode.DOT) },
            onOpenFullApp = { engine.openMainWindowFromService() },
            onClose = { engine.setFloatingMode(FloatingMode.HIDDEN) },
            onRecord = {
                when (recorderStatus) {
                    RecorderStatus.IDLE -> engine.startRecording()
                    RecorderStatus.RECORDING -> engine.pauseRecording()
                    RecorderStatus.RECORDING_PAUSED -> engine.resumeRecording()
                }
            },
            onStop = {
                if (recorderStatus != RecorderStatus.IDLE) engine.stopRecording()
                if (playbackStatus != PlaybackStatus.IDLE) engine.stopPlayback()
            },
            onPlay = {
                when (playbackStatus) {
                    PlaybackStatus.IDLE -> engine.playOnce()
                    PlaybackStatus.PLAYING -> engine.pausePlayback()
                    PlaybackStatus.PAUSED -> engine.resumePlayback()
                }
            },
            onRepeat = { engine.startRepeat() },
            onSpeedChange = { engine.updateSpeedSliderLive(it) },
            onSpeedMultiplierXSelected = { engine.updateSpeedMultiplierXLive(it) },
            onTimingModeChange = { engine.updateTimingModeLive(it) },
            onCustomMsSelected = { engine.updateCustomSpeedMsLive(it) }
        )
    }
}

@Composable
private fun MiniFloatingBar(
    recorderStatus: RecorderStatus,
    playbackStatus: PlaybackStatus,
    onDragBy: (Float, Float) -> Unit,
    onRecordClick: () -> Unit,
    onStopClick: () -> Unit,
    onPlayClick: () -> Unit,
    onRestoreFloating: () -> Unit,
    onOpenFullApp: () -> Unit
) {
    Surface(
        color = WinPalette.ClientBg,
        shape = RoundedCornerShape(3.dp),
        border = BorderStroke(1.5.dp, WinPalette.TableOuterBorder),
        shadowElevation = 6.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            // App icon + drag handle
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .background(WinPalette.TitleBarBg, RoundedCornerShape(2.dp))
                    .border(1.dp, WinPalette.GroupBoxBorder, RoundedCornerShape(2.dp))
                    .pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            onDragBy(dragAmount.x, dragAmount.y)
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                WindowsAppGlyph(Modifier.size(18.dp))
            }

            // Record button
            MiniIconButton(
                tint = if (recorderStatus == RecorderStatus.RECORDING) Color.White else WinPalette.RecordRed,
                bg = if (recorderStatus == RecorderStatus.RECORDING) WinPalette.RecordRed else WinPalette.ButtonBg,
                contentDescription = "Record",
                onClick = onRecordClick
            ) {
                Icon(
                    imageVector = if (recorderStatus == RecorderStatus.RECORDING) Icons.Default.Pause else Icons.Default.FiberManualRecord,
                    contentDescription = "Record",
                    tint = if (recorderStatus == RecorderStatus.RECORDING) Color.White else WinPalette.RecordRed,
                    modifier = Modifier.size(16.dp)
                )
            }

            // Stop button
            MiniIconButton(
                tint = WinPalette.TextPrimary,
                bg = WinPalette.ButtonBg,
                contentDescription = "Stop",
                onClick = onStopClick
            ) {
                Icon(
                    imageVector = Icons.Default.Stop,
                    contentDescription = "Stop",
                    tint = WinPalette.TextPrimary,
                    modifier = Modifier.size(16.dp)
                )
            }

            // Play button
            MiniIconButton(
                tint = if (playbackStatus == PlaybackStatus.PLAYING) Color.White else WinPalette.PlayGreen,
                bg = if (playbackStatus == PlaybackStatus.PLAYING) WinPalette.AccentBlue else WinPalette.ButtonBg,
                contentDescription = "Play",
                onClick = onPlayClick
            ) {
                Icon(
                    imageVector = if (playbackStatus == PlaybackStatus.PLAYING) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = "Play",
                    tint = if (playbackStatus == PlaybackStatus.PLAYING) Color.White else WinPalette.PlayGreen,
                    modifier = Modifier.size(18.dp)
                )
            }

            // Restore Floating Window
            MiniIconButton(
                tint = WinPalette.AccentBlue,
                bg = WinPalette.ButtonBg,
                contentDescription = "Restore Window",
                onClick = onRestoreFloating
            ) {
                Icon(
                    imageVector = Icons.Default.OpenInFull,
                    contentDescription = "Restore Window",
                    tint = WinPalette.AccentBlue,
                    modifier = Modifier.size(15.dp)
                )
            }

            // Open Full App
            MiniIconButton(
                tint = WinPalette.TextPrimary,
                bg = WinPalette.ButtonBg,
                contentDescription = "Open Full UI",
                onClick = onOpenFullApp
            ) {
                Icon(
                    imageVector = Icons.Default.CropSquare,
                    contentDescription = "Open Full UI",
                    tint = WinPalette.TextPrimary,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}

@Composable
private fun MiniIconButton(
    tint: Color,
    bg: Color,
    contentDescription: String,
    onClick: () -> Unit,
    icon: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .background(bg, RoundedCornerShape(1.dp))
            .border(1.dp, WinPalette.ButtonBorder, RoundedCornerShape(1.dp))
            .clickable(onClickLabel = contentDescription, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        icon()
    }
}

@Composable
private fun ExpandedFloatingWindow(
    macroName: String,
    commandCount: Int,
    recorderStatus: RecorderStatus,
    playbackStatus: PlaybackStatus,
    statusText: String,
    settings: MacroPlaybackSettings,
    benchmarkMetrics: PlaybackBenchmarkMetrics,
    captureText: String,
    onCaptureTextChange: (String) -> Unit,
    onDragBy: (Float, Float) -> Unit,
    onResizeBy: (Float, Float) -> Unit,
    onInputFocusRequested: (Boolean) -> Unit,
    onMinimizeToDot: () -> Unit,
    onOpenFullApp: () -> Unit,
    onClose: () -> Unit,
    onRecord: () -> Unit,
    onStop: () -> Unit,
    onPlay: () -> Unit,
    onRepeat: () -> Unit,
    onSpeedChange: (Float) -> Unit,
    onSpeedMultiplierXSelected: (Float) -> Unit,
    onTimingModeChange: (TimingMode) -> Unit,
    onCustomMsSelected: (Long?) -> Unit
) {
    var inputPadActive by remember { mutableStateOf(false) }
    var customMsFocused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val releaseCustomMsFocus = {
        if (customMsFocused) {
            customMsFocused = false
            focusManager.clearFocus()
            onInputFocusRequested(inputPadActive)
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = WinPalette.ClientBg,
        shape = RoundedCornerShape(2.dp),
        border = BorderStroke(1.5.dp, WinPalette.TableOuterBorder),
        shadowElevation = 8.dp
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Draggable Windows Title Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .background(WinPalette.TitleBarBg)
                        .pointerInput(Unit) {
                            detectDragGestures { change, dragAmount ->
                                change.consume()
                                onDragBy(dragAmount.x, dragAmount.y)
                            }
                        }
                        .padding(start = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    WindowsAppGlyph(Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Mouse and Keyboard Recorder",
                        fontSize = 11.5.sp,
                        color = WinPalette.TitleBarText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clickable {
                                releaseCustomMsFocus()
                                onMinimizeToDot()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Minimize, "Minimize to Dot", modifier = Modifier.size(14.dp), tint = WinPalette.TitleBarText)
                    }
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clickable {
                                releaseCustomMsFocus()
                                onOpenFullApp()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.CropSquare, "Open Full Window", modifier = Modifier.size(13.dp), tint = WinPalette.TitleBarText)
                    }
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clickable {
                                releaseCustomMsFocus()
                                onClose()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Close, "Close Floating", modifier = Modifier.size(14.dp), tint = WinPalette.TitleBarText)
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(WinPalette.MenuBorder)
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Status indicator bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color.White)
                            .border(1.dp, WinPalette.GroupBoxBorder)
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val ledColor = when {
                            recorderStatus == RecorderStatus.RECORDING -> WinPalette.RecordRed
                            recorderStatus == RecorderStatus.RECORDING_PAUSED -> WinPalette.PauseAmber
                            playbackStatus == PlaybackStatus.PLAYING -> WinPalette.PlayGreen
                            playbackStatus == PlaybackStatus.PAUSED -> WinPalette.PauseAmber
                            else -> WinPalette.AccentBlue
                        }
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(ledColor)
                        )
                        Spacer(Modifier.width(6.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "$macroName ($commandCount keys)",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = WinPalette.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = statusText,
                                fontSize = 11.sp,
                                color = WinPalette.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Action buttons row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        WindowsButton(
                            text = when (recorderStatus) {
                                RecorderStatus.IDLE -> "Record"
                                RecorderStatus.RECORDING -> "Pause Rec"
                                RecorderStatus.RECORDING_PAUSED -> "Resume"
                            },
                            onClick = {
                                releaseCustomMsFocus()
                                onRecord()
                            },
                            accentColor = WinPalette.RecordRed,
                            isPrimary = recorderStatus != RecorderStatus.IDLE,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                            modifier = Modifier.weight(1f)
                        )
                        WindowsButton(
                            text = "Stop",
                            onClick = {
                                releaseCustomMsFocus()
                                onStop()
                            },
                            enabled = recorderStatus != RecorderStatus.IDLE || playbackStatus != PlaybackStatus.IDLE,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                            modifier = Modifier.weight(0.8f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        WindowsButton(
                            text = when (playbackStatus) {
                                PlaybackStatus.IDLE -> "Play"
                                PlaybackStatus.PLAYING -> "Pause"
                                PlaybackStatus.PAUSED -> "Resume"
                            },
                            onClick = {
                                releaseCustomMsFocus()
                                onPlay()
                            },
                            accentColor = WinPalette.PlayGreen,
                            isPrimary = playbackStatus != PlaybackStatus.IDLE,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                            modifier = Modifier.weight(1f)
                        )
                        WindowsButton(
                            text = "Repeat",
                            onClick = {
                                releaseCustomMsFocus()
                                onRepeat()
                            },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Live Speed Slider & Timing Mode (Custom Speed is 100% independent of X multiplier)
                    val isCustom = settings.isCustomSpeedMode()
                    val (normMin, normMax, normStep) = settings.normalizedSpeedRange()
                    val stepTicks = ((normMax - normMin) / normStep).toInt().coerceIn(2, 24)
                    val midMs = (normMin + normMax) / 2L

                    var customMsText by remember {
                        mutableStateOf(settings.effectiveCustomDelayMs().toString())
                    }
                    LaunchedEffect(settings.customStepDelayMs, settings.timingMode) {
                        val modelVal = settings.effectiveCustomDelayMs()
                        val parsed = customMsText.toLongOrNull()
                        if ((customMsText.isNotEmpty() && parsed != modelVal) ||
                            (customMsText.isEmpty() && !customMsFocused)
                        ) {
                            customMsText = modelVal.toString()
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, WinPalette.GroupBoxBorder)
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Speed Mode", fontSize = 11.5.sp, color = WinPalette.TextPrimary)
                            Text(
                                text = settings.speedDisplayLabel(),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = WinPalette.AccentBlue
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            WindowsButton(
                                text = "1X–50X",
                                onClick = {
                                    if (customMsFocused) {
                                        customMsFocused = false
                                        focusManager.clearFocus()
                                        onInputFocusRequested(inputPadActive)
                                    }
                                    onTimingModeChange(TimingMode.ORIGINAL_TIMING)
                                },
                                isPrimary = !isCustom,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                modifier = Modifier.weight(1f).height(26.dp)
                            )
                            WindowsButton(
                                text = "Custom ms",
                                onClick = { onTimingModeChange(TimingMode.CUSTOM_SPEED) },
                                isPrimary = isCustom,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                modifier = Modifier.weight(1f).height(26.dp)
                            )
                        }
                        if (isCustom) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Delay (ms):",
                                    fontSize = 11.sp,
                                    color = WinPalette.TextPrimary
                                )
                                BasicTextField(
                                    value = customMsText,
                                    onValueChange = { raw ->
                                        val digits = raw.filter { it.isDigit() }.take(9)
                                        customMsText = digits
                                        digits.toLongOrNull()?.let { parsed ->
                                            onCustomMsSelected(parsed)
                                        }
                                    },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Number,
                                        imeAction = ImeAction.Done
                                    ),
                                    keyboardActions = KeyboardActions(
                                        onDone = {
                                            customMsFocused = false
                                            focusManager.clearFocus()
                                            onInputFocusRequested(inputPadActive)
                                        }
                                    ),
                                    textStyle = TextStyle(
                                        color = WinPalette.TextPrimary,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Medium
                                    ),
                                    cursorBrush = SolidColor(WinPalette.AccentBlue),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(26.dp)
                                        .background(Color.White)
                                        .border(
                                            1.dp,
                                            if (customMsFocused) WinPalette.AccentBlue else WinPalette.InputBorder
                                        )
                                        .padding(horizontal = 6.dp, vertical = 4.dp)
                                        .onFocusChanged { state ->
                                            customMsFocused = state.isFocused
                                            onInputFocusRequested(state.isFocused || inputPadActive)
                                        }
                                )
                                WindowsButton(
                                    text = "OK",
                                    onClick = {
                                        customMsText.toLongOrNull()?.let { parsed ->
                                            onCustomMsSelected(parsed)
                                        }
                                        customMsFocused = false
                                        focusManager.clearFocus()
                                        onInputFocusRequested(inputPadActive)
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    modifier = Modifier.height(26.dp)
                                )
                            }
                        }
                        WindowsTrackBar(
                            value = settings.effectiveSliderPosition(),
                            onValueChange = onSpeedChange,
                            leftLabel = if (isCustom) "${normMin}ms" else "1X",
                            centerLabel = if (isCustom) "${midMs}ms" else "25X",
                            rightLabel = if (isCustom) "${normMax}ms" else "50X",
                            tickCount = if (isCustom) stepTicks else 24
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (!isCustom) {
                                MacroPlaybackSettings.SPEED_MULTIPLIER_PRESETS_X.forEach { presetX ->
                                    WindowsButton(
                                        text = "${presetX.toInt()}X",
                                        onClick = { onSpeedMultiplierXSelected(presetX) },
                                        isPrimary = kotlin.math.abs(settings.speedMultiplier() - presetX) < 0.05f,
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                        modifier = Modifier.height(24.dp)
                                    )
                                }
                            } else {
                                listOf(0L, 1L, 5L, 10L, 20L, 50L, 100L, 250L, 500L, 1000L).forEach { msPreset ->
                                    WindowsButton(
                                        text = "${msPreset}ms",
                                        onClick = {
                                            customMsText = msPreset.toString()
                                            onCustomMsSelected(msPreset)
                                        },
                                        isPrimary = settings.effectiveCustomDelayMs() == msPreset,
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                        modifier = Modifier.height(24.dp)
                                    )
                                }
                            }
                        }
                        if (benchmarkMetrics.isRunning || benchmarkMetrics.lastPassTimestampMs > 0L) {
                            val reqLbl = if (isCustom) {
                                "${settings.effectiveCustomDelayMs()}ms"
                            } else {
                                settings.formatMultiplierLabel(benchmarkMetrics.requestedMultiplierX)
                            }
                            val measLbl = if (isCustom) {
                                if (benchmarkMetrics.avgMsPerKey > 0f) {
                                    String.format(java.util.Locale.US, "%.2fms/g", benchmarkMetrics.avgMsPerKey)
                                } else {
                                    "—"
                                }
                            } else if (benchmarkMetrics.actualAchievedMultiplierX > 0f || benchmarkMetrics.avgMsPerKey > 0f) {
                                String.format(java.util.Locale.US, "%.2fX (%.2fms/k)", benchmarkMetrics.actualAchievedMultiplierX, benchmarkMetrics.avgMsPerKey)
                            } else {
                                "—"
                            }
                            Text(
                                text = "Req $reqLbl • Meas $measLbl [${benchmarkMetrics.executionPathLabel}] • Gr:${benchmarkMetrics.graphemeUnitsExecuted} IME:${benchmarkMetrics.imeCallCount} Acc:${benchmarkMetrics.accessibilityCallCount} (${benchmarkMetrics.actualElapsedMs}ms)",
                                fontSize = 10.sp,
                                color = WinPalette.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            benchmarkMetrics.stoppedReason?.let { stopMsg ->
                                Text(
                                    text = stopMsg,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = WinPalette.RecordRed,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // Overlay Keyboard Capture Pad (toggles focusable flag cleanly)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color.White)
                            .border(
                                1.dp,
                                if (inputPadActive) WinPalette.AccentBlue else WinPalette.InputBorder
                            )
                            .padding(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (inputPadActive) "IME Capture Active (Tap Unfocus to type in app)" else "Tap Enable Input to type here",
                                fontSize = 10.5.sp,
                                color = if (inputPadActive) WinPalette.AccentBlue else WinPalette.TextSecondary,
                                modifier = Modifier.weight(1f)
                            )
                            WindowsButton(
                                text = if (inputPadActive) "Unfocus" else "Enable Input",
                                onClick = {
                                    inputPadActive = !inputPadActive
                                    onInputFocusRequested(inputPadActive || customMsFocused)
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                modifier = Modifier.height(26.dp)
                            )
                        }
                        if (inputPadActive) {
                            BasicTextField(
                                value = captureText,
                                onValueChange = onCaptureTextChange,
                                textStyle = TextStyle(color = WinPalette.TextPrimary, fontSize = 12.sp),
                                cursorBrush = SolidColor(WinPalette.AccentBlue),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(44.dp)
                                    .background(Color(0xFFFAFAFA))
                                    .border(1.dp, WinPalette.GroupBoxBorder)
                                    .padding(4.dp)
                            )
                        }
                    }
                }
            }

            // Bottom-right resize grip
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(26.dp)
                    .pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            onResizeBy(dragAmount.x, dragAmount.y)
                        }
                    },
                contentAlignment = Alignment.BottomEnd
            ) {
                Icon(
                    imageVector = Icons.Default.DragIndicator,
                    contentDescription = "Resize Floating Window",
                    tint = WinPalette.TextSecondary,
                    modifier = Modifier
                        .padding(2.dp)
                        .size(16.dp)
                )
            }
        }
    }
}
