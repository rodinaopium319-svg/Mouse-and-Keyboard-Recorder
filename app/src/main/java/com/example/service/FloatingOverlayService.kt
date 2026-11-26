package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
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
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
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
import kotlin.math.roundToInt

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
    private var composeView: ComposeView? = null
    private var lifecycleOwner: OverlayLifecycleOwner? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var currentMode: FloatingMode = FloatingMode.HIDDEN
    private var isInputFocused: Boolean = false

    private var expandedWidthPx: Int = 0
    private var expandedHeightPx: Int = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val density = resources.displayMetrics.density
        expandedWidthPx = (310 * density).roundToInt()
        expandedHeightPx = (340 * density).roundToInt()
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
        val targetMode = if (action == ACTION_SHOW_MINI) FloatingMode.MINI else FloatingMode.EXPANDED
        showOrUpdateOverlay(targetMode)
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        removeOverlay()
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
        val lp = layoutParams ?: createLayoutParams(mode).also { layoutParams = it }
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
                                    val dm = resources.displayMetrics
                                    val w = if (params.width > 0) params.width else (180 * dm.density).roundToInt()
                                    val h = if (params.height > 0) params.height else (48 * dm.density).roundToInt()
                                    val maxX = (dm.widthPixels - w).coerceAtLeast(0)
                                    val maxY = (dm.heightPixels - h).coerceAtLeast(0)
                                    params.x = (params.x + dx.roundToInt()).coerceIn(0, maxX)
                                    params.y = (params.y + dy.roundToInt()).coerceIn(0, maxY)
                                    runCatching { windowManager.updateViewLayout(this, params) }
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

    private fun createLayoutParams(mode: FloatingMode): WindowManager.LayoutParams {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val density = resources.displayMetrics.density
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
            x = (20 * density).roundToInt()
            y = (110 * density).roundToInt()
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

    private fun removeOverlay() {
        composeView?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        composeView = null
        lifecycleOwner?.onDestroy()
        lifecycleOwner = null
        layoutParams = null
        isInputFocused = false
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
        const val ACTION_HIDE = "com.example.action.HIDE"
        private const val CHANNEL_ID = "floating_macro_overlay"
        private const val NOTIFICATION_ID = 4102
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
            onMinimizeToMini = { engine.setFloatingMode(FloatingMode.MINI) },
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
    onMinimizeToMini: () -> Unit,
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
                            .clickable(onClick = onMinimizeToMini),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Minimize, "Mini Mode", modifier = Modifier.size(14.dp), tint = WinPalette.TitleBarText)
                    }
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clickable(onClick = onOpenFullApp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.CropSquare, "Open Full Window", modifier = Modifier.size(13.dp), tint = WinPalette.TitleBarText)
                    }
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clickable(onClick = onClose),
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
                            onClick = onRecord,
                            accentColor = WinPalette.RecordRed,
                            isPrimary = recorderStatus != RecorderStatus.IDLE,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                            modifier = Modifier.weight(1f)
                        )
                        WindowsButton(
                            text = "Stop",
                            onClick = onStop,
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
                            onClick = onPlay,
                            accentColor = WinPalette.PlayGreen,
                            isPrimary = playbackStatus != PlaybackStatus.IDLE,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                            modifier = Modifier.weight(1f)
                        )
                        WindowsButton(
                            text = "Repeat",
                            onClick = onRepeat,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Live Speed Slider & Timing Mode (updates Play & Repeat mid-run)
                    val isCustom = settings.timingMode == TimingMode.CUSTOM_SPEED || settings.customStepDelayMs != null
                    val (normMin, normMax, normStep) = settings.normalizedSpeedRange()
                    val stepTicks = ((normMax - normMin) / normStep).toInt().coerceIn(2, 24)
                    val midMs = (normMin + normMax) / 2L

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
                                onClick = { onTimingModeChange(TimingMode.ORIGINAL_TIMING) },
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
                                listOf(0L, 1L, 2L, 5L, 10L, 20L, 50L).forEach { msPreset ->
                                    WindowsButton(
                                        text = "${msPreset}ms",
                                        onClick = { onCustomMsSelected(msPreset) },
                                        isPrimary = isCustom && settings.effectiveCustomDelayMs() == msPreset,
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                        modifier = Modifier.height(24.dp)
                                    )
                                }
                                WindowsButton(
                                    text = "1X Ref",
                                    onClick = { onCustomMsSelected(null) },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                    modifier = Modifier.height(24.dp)
                                )
                            }
                        }
                        if (benchmarkMetrics.isRunning || benchmarkMetrics.lastPassTimestampMs > 0L) {
                            val reqLbl = if (isCustom) {
                                settings.speedDisplayLabel()
                            } else {
                                settings.formatMultiplierLabel(benchmarkMetrics.requestedMultiplierX)
                            }
                            val measLbl = if (benchmarkMetrics.actualAchievedMultiplierX > 0f || benchmarkMetrics.avgMsPerKey > 0f) {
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
                                    onInputFocusRequested(inputPadActive)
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
