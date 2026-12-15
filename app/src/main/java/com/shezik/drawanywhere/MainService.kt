/*
DrawAnywhere: An Android application that lets you draw on top of other apps.
Copyright (C) 2025-2026 shezik

This program is free software: you can redistribute it and/or modify it under the
terms of the GNU Affero General Public License as published by the Free Software
Foundation, either version 3 of the License, or any later version.

This program is distributed in the hope that it will be useful, but WITHOUT ANY
WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A
PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.

You should have received a copy of the GNU Affero General Public License along
with this program. If not, see <https://www.gnu.org/licenses/>.
 */

package com.shezik.drawanywhere

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.Point
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.round
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.shezik.drawanywhere.view.DismissTargetView
import com.shezik.drawanywhere.view.ToolbarLifecycleOwner
import com.shezik.drawanywhere.view.canvas.NativeDrawCanvasView
import com.shezik.drawanywhere.view.canvas.PhysicalRulerController
import com.shezik.drawanywhere.view.canvas.PhysicalRulerView
import com.shezik.drawanywhere.view.canvas.PrecisionRulerController
import com.shezik.drawanywhere.view.toolbar.DrawToolbar
import com.shezik.drawanywhere.view.toolbar.PhysicalRulerControls
import com.shezik.drawanywhere.view.toolbar.PrecisionRulerControls
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class MainService : Service() {
    companion object {
        private const val NOTIFICATION_ID = 100
        private const val CHANNEL_ID = "default_channel"
        private const val RULER_PREFERENCES = "physical_ruler"
        private const val RULER_CALIBRATION_FACTOR = "calibration_factor"
        private const val RULER_IS_CALIBRATED = "is_calibrated"
        var isRunning: Boolean = false
            private set
    }

    private fun applyCanvasInputMode(params: LayoutParams, passthrough: Boolean) {
        val precisionState = rulerController.state.value
        val physicalRulerEnabled = physicalRulerController.state.value.enabled
        val effectivePassthrough = when {
            physicalRulerEnabled -> true
            precisionState.enabled -> precisionState.phase == com.shezik.drawanywhere.view.canvas.RulerPhase.IDLE
            else -> passthrough
        }
        applyCanvasPassthrough(params, effectivePassthrough)
    }

    private val toolbarLifecycleOwner = ToolbarLifecycleOwner()
    private lateinit var drawController: DrawController
    private lateinit var windowManager: WindowManager
    private lateinit var canvasView: NativeDrawCanvasView
    private lateinit var physicalRulerView: PhysicalRulerView
    private lateinit var physicalRulerParams: LayoutParams
    private lateinit var toolbarView: ComposeView
    private lateinit var rulerControlsView: ComposeView
    private lateinit var physicalRulerControlsView: ComposeView
    private lateinit var dismissTargetView: DismissTargetView
    private lateinit var preferencesManager: PreferencesManager
    private lateinit var viewModel: DrawViewModel
    private val rulerController = PrecisionRulerController()
    private lateinit var physicalRulerController: PhysicalRulerController
    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    override fun onCreate() {
        super.onCreate()

        preferencesManager = PreferencesManager(this)
        val rulerPreferences = getSharedPreferences(RULER_PREFERENCES, MODE_PRIVATE)
        physicalRulerController = PhysicalRulerController(
            pixelsPerInch = resources.displayMetrics.xdpi,
            initialCalibrationFactor = rulerPreferences.getFloat(RULER_CALIBRATION_FACTOR, 1f),
            initiallyCalibrated = rulerPreferences.getBoolean(RULER_IS_CALIBRATED, false),
            onCalibrationSaved = { factor ->
                rulerPreferences.edit()
                    .putFloat(RULER_CALIBRATION_FACTOR, factor)
                    .putBoolean(RULER_IS_CALIBRATED, true)
                    .apply()
            },
        )
        val (initialUiState, initialServiceState) = runBlocking {
            preferencesManager.getSavedUiState() to preferencesManager.getSavedServiceState()
        }
        drawController = DrawController(initialUiState.currentPenConfig)
        viewModel = DrawViewModel(
            controller = drawController,
            preferencesManager = preferencesManager,
            initialUiState = initialUiState,
            initialServiceState = initialServiceState,
            stopService = { stopSelf() },
            containsDismissTarget = { x, y -> dismissTargetView.containsScreenPoint(x, y) },
        )

        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        createNotificationChannel()
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, createNotification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        )

        // -------- Setup native canvas --------
        canvasView = NativeDrawCanvasView(
            this,
            drawController,
            viewModel,
            rulerController,
        )
        canvasView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            physicalRulerController.initialize(canvasView.width, canvasView.height)
        }
        drawController.onStrokesChanged = { canvasView.invalidate() }
        physicalRulerView = PhysicalRulerView(this, physicalRulerController).apply {
            visibility = View.GONE
        }

        val canvasParams = LayoutParams(
            LayoutParams.MATCH_PARENT,
            LayoutParams.MATCH_PARENT,
            LayoutParams.TYPE_APPLICATION_OVERLAY,
            LayoutParams.FLAG_NOT_FOCUSABLE or
                    LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        applyCanvasPassthrough(canvasParams, initialUiState.canvasPassthrough)
        physicalRulerParams = LayoutParams(
            1,
            1,
            LayoutParams.TYPE_APPLICATION_OVERLAY,
            LayoutParams.FLAG_NOT_FOCUSABLE or
                    LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
        }

        // -------- Setup toolbar (Compose) --------
        toolbarLifecycleOwner.start()
        toolbarView = ComposeView(this).apply {
            setContent {
                DrawToolbar(
                    viewModel = viewModel,
                    rulerController = rulerController,
                    physicalRulerController = physicalRulerController,
                )
            }
        }
        toolbarLifecycleOwner.attachTo(toolbarView)

        rulerControlsView = ComposeView(this).apply {
            setContent { PrecisionRulerControls(controller = rulerController) }
            visibility = View.GONE
        }
        toolbarLifecycleOwner.attachTo(rulerControlsView)

        physicalRulerControlsView = ComposeView(this).apply {
            setContent { PhysicalRulerControls(controller = physicalRulerController) }
            visibility = View.GONE
        }
        toolbarLifecycleOwner.attachTo(physicalRulerControlsView)

        val toolbarParams = LayoutParams(
            LayoutParams.WRAP_CONTENT,
            LayoutParams.WRAP_CONTENT,
            LayoutParams.TYPE_APPLICATION_OVERLAY,
            LayoutParams.FLAG_NOT_FOCUSABLE or
                    LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }

        applyToolbarPosition(toolbarParams, initialServiceState)
        // ---------------------------------------

        val rulerControlsParams = LayoutParams(
            LayoutParams.WRAP_CONTENT,
            LayoutParams.WRAP_CONTENT,
            LayoutParams.TYPE_APPLICATION_OVERLAY,
            LayoutParams.FLAG_NOT_FOCUSABLE or
                    LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = (16 * resources.displayMetrics.density).toInt()
            y = (64 * resources.displayMetrics.density).toInt()
        }
        val physicalRulerControlsParams = LayoutParams(
            LayoutParams.WRAP_CONTENT,
            LayoutParams.WRAP_CONTENT,
            LayoutParams.TYPE_APPLICATION_OVERLAY,
            LayoutParams.FLAG_NOT_FOCUSABLE or
                    LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = (16 * resources.displayMetrics.density).toInt()
            y = (64 * resources.displayMetrics.density).toInt()
        }

        // -------- Setup dismiss target (shown when dragging toolbar) --------
        dismissTargetView = DismissTargetView(this)
        val dismissSize = (DismissTargetView.SIZE_DP * resources.displayMetrics.density).toInt()
        val dismissParams = LayoutParams(
            dismissSize, dismissSize,
            LayoutParams.TYPE_APPLICATION_OVERLAY,
            LayoutParams.FLAG_NOT_FOCUSABLE or
                    LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = (DismissTargetView.BOTTOM_OFFSET_DP * resources.displayMetrics.density).toInt()
        }
        dismissTargetView.visibility = View.GONE
        // --------------------------------------------------------------------

        windowManager.addView(canvasView, canvasParams)
        windowManager.addView(physicalRulerView, physicalRulerParams)
        windowManager.addView(toolbarView, toolbarParams)
        windowManager.addView(dismissTargetView, dismissParams)
        windowManager.addView(rulerControlsView, rulerControlsParams)
        windowManager.addView(physicalRulerControlsView, physicalRulerControlsParams)

        // Defer toolbar position validation until layout is complete
        toolbarView.post {
            applyToolbarPosition(toolbarParams, viewModel.serviceState.value)
            windowManager.updateViewLayout(toolbarView, toolbarParams)
        }

        // Observe UI state changes
        serviceScope.launch {
            viewModel.uiState.collect { state ->
                updateOverlayMode(canvasParams, state.canvasPassthrough)
            }
        }

        serviceScope.launch {
            rulerController.state.collect {
                updateOverlayMode(canvasParams, viewModel.uiState.value.canvasPassthrough)
                canvasView.invalidate()
                canvasView.requestLayout()
            }
        }

        serviceScope.launch {
            physicalRulerController.state.collect {
                updateOverlayMode(canvasParams, viewModel.uiState.value.canvasPassthrough)
                updatePhysicalRulerWindow()
            }
        }

        // Observe service state changes
        serviceScope.launch {
            viewModel.serviceState.collect { state ->
                applyToolbarPosition(toolbarParams, state)
                windowManager.updateViewLayout(toolbarView, toolbarParams)

                val targetAlpha = if (state.toolbarActive) 1.0f else DrawViewModel.TOOLBAR_DIM_ALPHA
                toolbarView.animate()
                    .alpha(targetAlpha)
                    .setDuration(DrawViewModel.TOOLBAR_DIM_DURATION_MS)
                    .start()
            }
        }

        // Observe dismiss target
        serviceScope.launch {
            viewModel.dismissTarget.collect { target ->
                when (target) {
                    is DismissTarget.Hidden -> dismissTargetView.hide()
                    is DismissTarget.Visible -> {
                        dismissTargetView.active = target.active
                        dismissTargetView.show()
                    }
                }
            }
        }

        isRunning = true
    }

    private fun applyCanvasPassthrough(params: LayoutParams, passthrough: Boolean) {
        params.flags = if (passthrough)
            params.flags or LayoutParams.FLAG_NOT_TOUCHABLE
        else
            params.flags and LayoutParams.FLAG_NOT_TOUCHABLE.inv()
    }

    private fun updateOverlayMode(params: LayoutParams, passthrough: Boolean) {
        applyCanvasInputMode(params, passthrough)
        windowManager.updateViewLayout(canvasView, params)

        val precisionEnabled = rulerController.state.value.enabled
        val physicalEnabled = physicalRulerController.state.value.enabled
        val anyRulerEnabled = precisionEnabled || physicalEnabled
        canvasView.visibility = if (viewModel.uiState.value.canvasVisible || anyRulerEnabled) View.VISIBLE else View.GONE
        toolbarView.visibility = if (anyRulerEnabled) View.GONE else View.VISIBLE
        rulerControlsView.visibility = if (precisionEnabled) View.VISIBLE else View.GONE
        physicalRulerControlsView.visibility = if (physicalEnabled) View.VISIBLE else View.GONE
        if (anyRulerEnabled) dismissTargetView.hide()
    }

    private fun updatePhysicalRulerWindow() {
        val state = physicalRulerController.state.value
        if (!state.enabled || !state.initialized) {
            physicalRulerView.visibility = View.GONE
            physicalRulerParams.flags = physicalRulerParams.flags or LayoutParams.FLAG_NOT_TOUCHABLE
            windowManager.updateViewLayout(physicalRulerView, physicalRulerParams)
            return
        }

        val frame = physicalRulerController.touchFrame(
            canvasView.width,
            canvasView.height,
            resources.displayMetrics.density,
        )
        physicalRulerParams.x = frame.left
        physicalRulerParams.y = frame.top
        physicalRulerParams.width = frame.width
        physicalRulerParams.height = frame.height
        physicalRulerParams.flags = physicalRulerParams.flags and LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        physicalRulerView.setWindowOrigin(frame.left, frame.top)
        physicalRulerView.visibility = View.VISIBLE
        windowManager.updateViewLayout(physicalRulerView, physicalRulerParams)
        physicalRulerView.invalidate()
    }

    private fun applyToolbarPosition(params: LayoutParams, state: ServiceState) {
        val rounded = state.toolbarPosition.round()
        val (screenWidth, screenHeight) = getUsableScreenSize(windowManager)
        params.x = rounded.x.coerceIn(0, screenWidth - toolbarView.width)
        params.y = rounded.y.coerceIn(0, screenHeight - toolbarView.height)
        viewModel.setToolbarPosition(
            Offset(params.x.toFloat(), params.y.toFloat())
        )
    }

    @Suppress("DEPRECATION")
    private fun getUsableScreenSize(wm: WindowManager): Pair<Int, Int> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = wm.maximumWindowMetrics
            val insets = metrics.windowInsets.getInsets(WindowInsets.Type.navigationBars())
            val b = metrics.bounds
            (b.width() - insets.left - insets.right) to (b.height() - insets.top - insets.bottom)
        } else {
            val size = Point()
            wm.defaultDisplay.getSize(size)
            size.x to size.y
        }

    override fun onDestroy() {
        super.onDestroy()
        isRunning = false
        serviceScope.cancel()
        if (::toolbarView.isInitialized && toolbarView.isAttachedToWindow)
            windowManager.removeView(toolbarView)
        if (::rulerControlsView.isInitialized && rulerControlsView.isAttachedToWindow)
            windowManager.removeView(rulerControlsView)
        if (::physicalRulerControlsView.isInitialized && physicalRulerControlsView.isAttachedToWindow)
            windowManager.removeView(physicalRulerControlsView)
        if (::physicalRulerView.isInitialized && physicalRulerView.isAttachedToWindow)
            windowManager.removeView(physicalRulerView)
        if (::canvasView.isInitialized && canvasView.isAttachedToWindow)
            windowManager.removeView(canvasView)
        if (::dismissTargetView.isInitialized && dismissTargetView.isAttachedToWindow)
            windowManager.removeView(dismissTargetView)
        toolbarLifecycleOwner.stop()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.app_name),
            NotificationManager.IMPORTANCE_LOW
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun createNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.app_name))
            .setSmallIcon(android.R.drawable.ic_menu_edit)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .build()
}
