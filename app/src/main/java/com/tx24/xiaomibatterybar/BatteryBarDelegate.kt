package com.tx24.xiaomibatterybar

import android.annotation.SuppressLint
import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.util.DisplayMetrics
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import com.nagopy.android.overlayviewmanager.OverlayViewManager
import timber.log.Timber

@SuppressLint("ALLOW_VIEW_TO_EXTEND_OUTSIDE_SCREEN")
class BatteryBarDelegate(
    val context: Context,
    val powerManager: PowerManager,
    val batteryManager: BatteryManager,
    overlayViewManager: OverlayViewManager,
    val windowManager: WindowManager,
    val userSettings: UserSettings
) {

    val barView = overlayViewManager.newOverlayView(View(context).apply {
        setBackgroundColor(Color.WHITE)
        layoutParams = ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)
    }).apply {
        setHeight(context.resources.getDimensionPixelSize(R.dimen.battery_bar_height))
        allowViewToExtendOutsideScreen(true)
        setAlpha(0.8f)
    }

    val intentFilter = IntentFilter(Intent.ACTION_BATTERY_CHANGED).apply {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        }
    }

    private val screenStateFilter = IntentFilter().apply {
        addAction(Intent.ACTION_SCREEN_ON)
        addAction(Intent.ACTION_SCREEN_OFF)
    }

    var isStarted: Boolean = false
    private var currentChargingState: Boolean = false
    private var colorAnimator: ValueAnimator? = null
    private var pulseAnimator: ValueAnimator? = null

    fun start(showToast: Boolean = true) {
        if (!isStarted) {
            context.registerReceiver(screenStateReceiver, screenStateFilter)
            startBatteryUpdates(showToast)
        }
        isStarted = true
    }

    private fun startBatteryUpdates(showToast: Boolean = true) {
        val batteryStatus: Intent? = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val status = batteryStatus?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        currentChargingState = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL

        context.registerReceiver(receiver, intentFilter)
        barView.apply {
            setHeight(context.resources.getDimensionPixelSize(R.dimen.battery_bar_height))
        }.show()
        updateBatteryLevel()
        if (showToast) {
            android.widget.Toast.makeText(context, R.string.battery_bar_started, android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    fun stop(showToast: Boolean = true) {
        if (isStarted) {
            try {
                context.unregisterReceiver(screenStateReceiver)
            } catch (e: Exception) {
                Timber.e(e)
            }
            stopBatteryUpdates(showToast)
        }
        isStarted = false
    }

    private fun stopBatteryUpdates(showToast: Boolean = true) {
        try {
            context.unregisterReceiver(receiver)
        } catch (e: Exception) {
            Timber.e(e)
        }
        barView.hide()
        colorAnimator?.cancel()
        colorAnimator = null
        stopPulseAnimation()
        if (showToast) {
            android.widget.Toast.makeText(context, R.string.battery_bar_stopped, android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    fun isEnabled(): Boolean = userSettings.isBatteryBarEnabled()

    fun updateBatteryLevel() {
        val maxBarWidth = getDisplayWidth()
        val batteryLevel = getCurrentBatteryLevel()
        val chargeLimit = userSettings.getBatteryChargeLimit()
        val newWidth = (maxBarWidth * batteryLevel / chargeLimit).toInt()
        
        val newColor = calculateBatteryColor(batteryLevel, currentChargingState)
        val currentColor = (barView.view.background as? android.graphics.drawable.ColorDrawable)?.color
            ?: Color.WHITE

        barView.apply {
            setX(0)
            setWidth(newWidth)
            allowViewToExtendOutsideScreen(userSettings.showOnStatusBar())
        }

        if (currentColor != newColor) {
            animateColorChange(currentColor, newColor)
        }

        if (currentChargingState) {
            startPulseAnimation()
        } else {
            stopPulseAnimation()
        }

        barView.update()
    }

    private fun startPulseAnimation() {
        if (pulseAnimator != null && pulseAnimator!!.isRunning) return
        
        pulseAnimator?.cancel()
        pulseAnimator = ValueAnimator.ofFloat(0.3f, 1.0f).apply {
            duration = 1000
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { animator ->
                val alpha = animator.animatedValue as Float
                barView.view.alpha = alpha
                // Ensure the view transparency is updated on screen
                barView.update()
            }
            start()
        }
    }

    private fun stopPulseAnimation() {
        pulseAnimator?.cancel()
        pulseAnimator = null
        barView.view.alpha = 1.0f
        barView.setAlpha(0.8f)
        barView.update()
    }

    private fun getDisplayWidth(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            windowManager.currentWindowMetrics.bounds.width()
        } else {
            val displayMetrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getMetrics(displayMetrics)
            displayMetrics.widthPixels
        }
    }

    fun getCurrentBatteryLevel(): Int {
        return batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
    }

    private fun calculateBatteryColor(batteryLevel: Int, isCharging: Boolean): Int {
        return when {
            isCharging -> Color.GREEN
            powerManager.isPowerSaveMode -> Color.parseColor("#FFA500") // Orange
            batteryLevel <= 20 -> Color.RED
            else -> Color.WHITE
        }
    }

    private fun animateColorChange(fromColor: Int, toColor: Int) {
        colorAnimator?.cancel()
        colorAnimator = ValueAnimator.ofObject(ArgbEvaluator(), fromColor, toColor).apply {
            duration = 500
            addUpdateListener { animator ->
                barView.view.setBackgroundColor(animator.animatedValue as Int)
                barView.update()
            }
            start()
        }
    }

    val receiver: BroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_BATTERY_CHANGED -> {
                    val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                    currentChargingState = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
                    updateBatteryLevel()
                }
                PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> {
                    updateBatteryLevel()
                }
            }
        }
    }

    val screenStateReceiver: BroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_ON -> startBatteryUpdates(showToast = false)
                Intent.ACTION_SCREEN_OFF -> stopBatteryUpdates(showToast = false)
            }
        }
    }
}
