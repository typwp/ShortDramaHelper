package com.local.shortdramahelper

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.graphics.PixelFormat
import android.os.Build
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Manages the draggable floating pill and the in-place confirmation dialog
 * using TYPE_ACCESSIBILITY_OVERLAY so it requires no separate overlay permission
 * and pops up directly over WeChat without switching apps.
 */
class OverlayController(
    private val service: AccessibilityService,
    private val prefs: AppPrefs,
    private val onConfirmToggle: (targetRunning: Boolean) -> Unit,
    private val onDialogVisibilityChanged: (visible: Boolean) -> Unit
) {
    enum class BallVisualState {
        IDLE,
        RUNNING,
        WAITING
    }

    private val wm = service.getSystemService(WindowManager::class.java)
    private val inflater = LayoutInflater.from(service)
    private val touchSlop = ViewConfiguration.get(service).scaledTouchSlop

    private var ballView: View? = null
    private var ballParams: WindowManager.LayoutParams? = null
    private var dialogView: View? = null

    val isBallVisible: Boolean get() = ballView != null
    val isDialogVisible: Boolean get() = dialogView != null

    @SuppressLint("ClickableViewAccessibility", "InflateParams")
    fun showBall(isRunning: Boolean) {
        if (ballView != null) {
            updateBallState(if (isRunning) BallVisualState.RUNNING else BallVisualState.IDLE, null)
            return
        }

        val view = inflater.inflate(R.layout.view_floating_ball, null)
        val (sw, sh) = screenSize()
        val marginPx = dp(8)
        val approxWidth = dp(74)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (prefs.ballOnRight) (sw - approxWidth - marginPx) else marginPx
            y = (sh * prefs.ballYRatio).roundToInt().coerceIn(dp(64), sh - dp(140))
        }

        if (isRunning) {
            params.flags = params.flags or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        }

        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        var dragging = false

        view.setOnTouchListener { v, event ->
            val lp = ballParams ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = lp.x
                    startY = lp.y
                    dragging = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!dragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        dragging = true
                    }
                    if (dragging) {
                        val (curW, curH) = screenSize()
                        lp.x = (startX + dx.roundToInt()).coerceIn(0, (curW - v.width).coerceAtLeast(0))
                        lp.y = (startY + dy.roundToInt()).coerceIn(dp(48), (curH - v.height - dp(48)).coerceAtLeast(dp(48)))
                        try {
                            wm.updateViewLayout(v, lp)
                        } catch (_: Throwable) {
                        }
                    }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragging) {
                        val (curW, curH) = screenSize()
                        val centerX = lp.x + v.width / 2
                        val snapRight = centerX >= curW / 2
                        lp.x = if (snapRight) (curW - v.width - dp(8)).coerceAtLeast(0) else dp(8)
                        prefs.ballOnRight = snapRight
                        prefs.ballYRatio = (lp.y.toFloat() / curH.coerceAtLeast(1)).coerceIn(0.12f, 0.80f)
                        try {
                            wm.updateViewLayout(v, lp)
                        } catch (_: Throwable) {
                        }
                    } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                        onBallTapped()
                    }
                    true
                }

                else -> false
            }
        }

        try {
            wm.addView(view, params)
            ballView = view
            ballParams = params
            updateBallState(if (isRunning) BallVisualState.RUNNING else BallVisualState.IDLE, null)
        } catch (t: Throwable) {
            AppLog.add("显示悬浮球失败: ${t.message}")
        }
    }

    private var currentRunningProvider: () -> Boolean = { false }

    fun setRunningStateProvider(provider: () -> Boolean) {
        currentRunningProvider = provider
    }

    private fun onBallTapped() {
        if (dialogView != null) {
            dismissDialog()
            return
        }
        val isRunning = currentRunningProvider()
        showConfirmDialog(targetRunning = !isRunning)
    }

    fun updateBallState(state: BallVisualState, customLabel: String?) {
        val view = ballView ?: return
        val lp = ballParams ?: return
        val root = view.findViewById<View>(R.id.floatingBallRoot)
        val dot = view.findViewById<View>(R.id.floatingDot)
        val label = view.findViewById<TextView>(R.id.floatingLabel)

        when (state) {
            BallVisualState.IDLE -> {
                root.setBackgroundResource(R.drawable.bg_float_idle)
                dot.setBackgroundResource(R.drawable.dot_gray)
                label.text = customLabel ?: "待机"
                lp.flags = lp.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON.inv()
            }

            BallVisualState.RUNNING -> {
                root.setBackgroundResource(R.drawable.bg_float_running)
                dot.setBackgroundResource(R.drawable.dot_green)
                label.text = customLabel ?: "运行"
                lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            }

            BallVisualState.WAITING -> {
                root.setBackgroundResource(R.drawable.bg_float_waiting)
                dot.setBackgroundResource(R.drawable.dot_amber)
                label.text = customLabel ?: "等待"
                lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            }
        }
        try {
            wm.updateViewLayout(view, lp)
        } catch (_: Throwable) {
        }
    }

    @SuppressLint("InflateParams")
    fun showConfirmDialog(targetRunning: Boolean) {
        dismissDialog()
        val view = inflater.inflate(R.layout.view_confirm_dialog, null)
        val title = view.findViewById<TextView>(R.id.confirmTitle)
        val message = view.findViewById<TextView>(R.id.confirmMessage)
        val btnCancel = view.findViewById<TextView>(R.id.btnCancel)
        val btnConfirm = view.findViewById<TextView>(R.id.btnConfirm)
        val backdrop = view.findViewById<View>(R.id.confirmBackdrop)

        if (targetRunning) {
            title.text = "确认开启自动刷短剧？"
            message.text = "广告结束出现「上滑继续播放剧集」后将随机等待再上滑；剧终后自动点击中间下一部。"
            btnConfirm.text = "确认开启"
            btnConfirm.setBackgroundResource(R.drawable.bg_btn_primary)
        } else {
            title.text = "确认关闭自动刷短剧？"
            message.text = "将立即停止屏幕识别与模拟操作，悬浮球保留并回到待机状态。"
            btnConfirm.text = "确认关闭"
            btnConfirm.setBackgroundResource(R.drawable.bg_btn_danger)
        }

        backdrop.setOnClickListener { dismissDialog() }
        btnCancel.setOnClickListener { dismissDialog() }
        btnConfirm.setOnClickListener {
            dismissDialog()
            onConfirmToggle(targetRunning)
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )

        try {
            wm.addView(view, params)
            dialogView = view
            onDialogVisibilityChanged(true)
        } catch (t: Throwable) {
            AppLog.add("弹出确认框失败: ${t.message}")
        }
    }

    fun dismissDialog() {
        val v = dialogView ?: return
        dialogView = null
        try {
            wm.removeView(v)
        } catch (_: Throwable) {
        }
        onDialogVisibilityChanged(false)
    }

    fun hideAll() {
        dismissDialog()
        val v = ballView ?: return
        ballView = null
        ballParams = null
        try {
            wm.removeView(v)
        } catch (_: Throwable) {
        }
    }

    private fun screenSize(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = wm.currentWindowMetrics.bounds
            b.width() to b.height()
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            dm.widthPixels to dm.heightPixels
        }
    }

    private fun dp(value: Int): Int {
        return (value * service.resources.displayMetrics.density).roundToInt()
    }
}
