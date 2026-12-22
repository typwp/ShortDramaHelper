package com.local.shortdramahelper

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.util.concurrent.Executors
import kotlin.math.ceil
import kotlin.random.Random

class AutoDramaService : AccessibilityService() {

    private lateinit var prefs: AppPrefs
    private lateinit var gestureExecutor: GestureExecutor
    private lateinit var overlay: OverlayController
    private var ocrDetector: OcrDetector? = null

    private val handler = Handler(Looper.getMainLooper())
    private val screenshotExecutor = Executors.newSingleThreadExecutor()

    @Volatile
    var isAutoRunning: Boolean = false
        private set

    private var scanInFlight = false
    private var pendingAction: ScreenState? = null
    private var pendingDeadlineMs = 0L
    private var cooldownUntilMs = 0L
    private var loadingStartMs = 0L
    private var loadingMissCount = 0
    private var lastCountdownLogMs = 0L
    private var lastNotWechatLogMs = 0L

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (!isAutoRunning) return
            try {
                handleTick()
            } catch (t: Throwable) {
                AppLog.add("检测异常: ${t.message}")
            }
            if (isAutoRunning) {
                val nextDelay = when {
                    pendingAction != null -> 350L
                    else -> Random.nextLong(1250L, 1650L)
                }
                handler.postDelayed(this, nextDelay)
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        prefs = AppPrefs(this)
        gestureExecutor = GestureExecutor(this, prefs)
        overlay = OverlayController(
            service = this,
            prefs = prefs,
            onConfirmToggle = { targetRunning ->
                setAutoRunning(targetRunning)
            },
            onDialogVisibilityChanged = { visible ->
                if (visible) {
                    // Cancel active wait? Keep state intact, just pause scanning while dialog shows.
                    AppLog.add("等待用户确认开关...")
                }
            }
        )
        overlay.setRunningStateProvider { isAutoRunning }
        if (prefs.overlayEnabled) {
            overlay.showBall(isRunning = false)
            AppLog.add("无障碍服务已连接，悬浮球已就绪")
        } else {
            AppLog.add("无障碍服务已连接（悬浮窗当前已关闭）")
        }
        notifyStateChanged()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Scanning runs on a gentle timer to avoid flooding OCR during animations/scrolling.
    }

    override fun onInterrupt() {
        setAutoRunning(false)
    }

    override fun onDestroy() {
        super.onDestroy()
        isAutoRunning = false
        handler.removeCallbacksAndMessages(null)
        if (::overlay.isInitialized) {
            overlay.hideAll()
        }
        ocrDetector?.close()
        ocrDetector = null
        screenshotExecutor.shutdownNow()
        if (instance === this) {
            instance = null
        }
        AppLog.add("无障碍服务已断开")
        notifyStateChanged()
    }

    fun ensureOverlayVisible() {
        if (::overlay.isInitialized && prefs.overlayEnabled) {
            overlay.showBall(isAutoRunning)
        }
    }

    fun setOverlayEnabled(enabled: Boolean) {
        prefs.overlayEnabled = enabled
        if (!::overlay.isInitialized) return
        if (enabled) {
            overlay.showBall(isAutoRunning)
            AppLog.add("已开启悬浮窗")
        } else {
            if (isAutoRunning) {
                setAutoRunning(false)
            }
            overlay.hideAll()
            AppLog.add("已关闭悬浮窗")
        }
        notifyStateChanged()
    }

    fun setAutoRunning(running: Boolean) {
        if (isAutoRunning == running) return
        isAutoRunning = running
        pendingAction = null
        pendingDeadlineMs = 0L
        scanInFlight = false
        cooldownUntilMs = 0L
        loadingStartMs = 0L
        loadingMissCount = 0
        handler.removeCallbacks(tickRunnable)

        if (running) {
            prefs.overlayEnabled = true
            overlay.showBall(isRunning = true)
            overlay.updateBallState(OverlayController.BallVisualState.RUNNING, "运行")
            AppLog.add("已开启自动刷短剧")
            handler.postDelayed(tickRunnable, 500L)
        } else {
            if (overlay.isBallVisible) {
                overlay.updateBallState(OverlayController.BallVisualState.IDLE, "待机")
            }
            AppLog.add("已关闭自动刷短剧")
        }
        notifyStateChanged()
    }

    private fun handleTick() {
        if (overlay.isDialogVisible) return

        val now = System.currentTimeMillis()
        if (now < cooldownUntilMs) {
            overlay.updateBallState(OverlayController.BallVisualState.RUNNING, "运行")
            return
        }

        // Check active foreground package
        val activePkg = rootInActiveWindow?.packageName?.toString().orEmpty()
        if (activePkg == packageName) {
            overlay.updateBallState(OverlayController.BallVisualState.RUNNING, "运行")
            return
        }
        if (prefs.wechatOnly && activePkg.isNotEmpty() && activePkg != WECHAT_PACKAGE) {
            if (now - lastNotWechatLogMs > 15_000L) {
                lastNotWechatLogMs = now
                AppLog.add("当前不在微信内 ($activePkg)，已暂停操作")
            }
            overlay.updateBallState(OverlayController.BallVisualState.RUNNING, "待微信")
            return
        }

        // If waiting out a random delay before swiping/tapping
        val waitingFor = pendingAction
        if (waitingFor != null) {
            val remainingMs = pendingDeadlineMs - now
            if (remainingMs > 0L) {
                val secLeft = ceil(remainingMs / 1000.0).toInt().coerceAtLeast(1)
                val label = if (waitingFor == ScreenState.AD_READY) "上滑${secLeft}s" else "下集${secLeft}s"
                overlay.updateBallState(OverlayController.BallVisualState.WAITING, label)
                return
            }
            // Countdown reached 0: re-verify current screen once before acting
            if (!scanInFlight) {
                scanScreen { currentState, _, _ ->
                    if (!isAutoRunning || overlay.isDialogVisible) {
                        pendingAction = null
                        return@scanScreen
                    }
                    if (currentState == waitingFor) {
                        executeAction(waitingFor)
                    } else {
                        AppLog.add("执行前复检状态已变化 ($currentState)，取消本次动作")
                        pendingAction = null
                        overlay.updateBallState(OverlayController.BallVisualState.RUNNING, "运行")
                    }
                }
            }
            return
        }

        if (scanInFlight) return

        scanScreen { state, _, isSpinner ->
            if (!isAutoRunning || overlay.isDialogVisible || pendingAction != null) return@scanScreen
            val checkNow = System.currentTimeMillis()

            if (isSpinner && prefs.loadingGuardEnabled) {
                loadingMissCount = 0
                if (loadingStartMs == 0L) {
                    loadingStartMs = checkNow
                    AppLog.add("检测到加载转圈，超过 ${prefs.loadingTimeoutSec}s 将自动上滑")
                }
                val elapsedMs = checkNow - loadingStartMs
                val timeoutMs = prefs.loadingTimeoutSec * 1000L
                if (elapsedMs >= timeoutMs) {
                    loadingStartMs = 0L
                    loadingMissCount = 0
                    AppLog.add("加载转圈已超过 ${prefs.loadingTimeoutSec}s，自动执行上滑")
                    executeAction(ScreenState.AD_READY, isLoadingEscape = true)
                } else {
                    val elapsedSec = (elapsedMs / 1000L).toInt().coerceAtLeast(1)
                    overlay.updateBallState(OverlayController.BallVisualState.WAITING, "加载${elapsedSec}s")
                }
                return@scanScreen
            }

            if (loadingStartMs != 0L) {
                if (state != ScreenState.NONE) {
                    loadingStartMs = 0L
                    loadingMissCount = 0
                } else {
                    loadingMissCount++
                    if (loadingMissCount >= 3) {
                        loadingStartMs = 0L
                        loadingMissCount = 0
                        AppLog.add("加载转圈已恢复")
                    }
                }
            }

            when (state) {
                ScreenState.AD_COUNTDOWN -> {
                    if (checkNow - lastCountdownLogMs > 5_000L) {
                        lastCountdownLogMs = checkNow
                        AppLog.add("检测到广告倒计时，继续等待")
                    }
                    overlay.updateBallState(OverlayController.BallVisualState.RUNNING, "广告中")
                }

                ScreenState.AD_READY -> {
                    val delayMs = randomDelayMs(prefs.adDelayMinSec, prefs.adDelayMaxSec)
                    pendingAction = ScreenState.AD_READY
                    pendingDeadlineMs = checkNow + delayMs
                    val secText = String.format("%.1f", delayMs / 1000f)
                    AppLog.add("检测到「上滑继续播放剧集」，等待 ${secText}s 后上滑")
                    overlay.updateBallState(
                        OverlayController.BallVisualState.WAITING,
                        "上滑${ceil(delayMs / 1000.0).toInt()}s"
                    )
                }

                ScreenState.DRAMA_ENDED -> {
                    val delayMs = randomDelayMs(prefs.endDelayMinSec, prefs.endDelayMaxSec)
                    pendingAction = ScreenState.DRAMA_ENDED
                    pendingDeadlineMs = checkNow + delayMs
                    val secText = String.format("%.1f", delayMs / 1000f)
                    AppLog.add("检测到「本剧已结束」，等待 ${secText}s 后点击下一部")
                    overlay.updateBallState(
                        OverlayController.BallVisualState.WAITING,
                        "下集${ceil(delayMs / 1000.0).toInt()}s"
                    )
                }

                ScreenState.NONE -> {
                    if (loadingStartMs != 0L) {
                        val elapsedSec = ((checkNow - loadingStartMs) / 1000L).toInt().coerceAtLeast(1)
                        overlay.updateBallState(OverlayController.BallVisualState.WAITING, "加载${elapsedSec}s")
                    } else {
                        overlay.updateBallState(OverlayController.BallVisualState.RUNNING, "运行")
                    }
                }
            }
        }
    }

    private fun executeAction(action: ScreenState, isLoadingEscape: Boolean = false) {
        pendingAction = null
        loadingStartMs = 0L
        loadingMissCount = 0
        when (action) {
            ScreenState.AD_READY -> {
                overlay.updateBallState(OverlayController.BallVisualState.RUNNING, "上滑中")
                gestureExecutor.performSwipeUp { ok, detail ->
                    val label = if (isLoadingEscape) "加载超时上滑" else "上滑跳过广告"
                    AppLog.add(if (ok) "已执行$label（$detail）" else "${label}手势被取消")
                    cooldownUntilMs = System.currentTimeMillis() + Random.nextLong(3500L, 4800L)
                    overlay.updateBallState(OverlayController.BallVisualState.RUNNING, "运行")
                }
            }

            ScreenState.DRAMA_ENDED -> {
                overlay.updateBallState(OverlayController.BallVisualState.RUNNING, "切换中")
                gestureExecutor.performTapCenterCard { ok ->
                    AppLog.add(if (ok) "已点击中间推荐剧集" else "点击手势被取消")
                    cooldownUntilMs = System.currentTimeMillis() + Random.nextLong(4500L, 6500L)
                    overlay.updateBallState(OverlayController.BallVisualState.RUNNING, "运行")
                }
            }

            else -> Unit
        }
    }

    private fun scanScreen(onResult: (ScreenState, String, Boolean) -> Unit) {
        scanInFlight = true

        // Step 1: fast Accessibility node text check
        val nodeText = collectAccessibilityText()
        val nodeState = ScreenMatcher.classifyCombined(nodeText)
        val nodeAdMarker = ScreenMatcher.hasAdMarker(nodeText)
        if (nodeState != ScreenState.NONE) {
            scanInFlight = false
            onResult(nodeState, nodeText, false)
            return
        }

        // Step 2: OCR & loading-spinner check via AccessibilityService.takeScreenshot() (Android 11+)
        if ((!prefs.useOcrFallback && !prefs.loadingGuardEnabled) || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            scanInFlight = false
            onResult(ScreenState.NONE, "", false)
            return
        }

        try {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                screenshotExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        var softBitmap: Bitmap? = null
                        try {
                            val hwBitmap = Bitmap.wrapHardwareBuffer(
                                screenshot.hardwareBuffer,
                                screenshot.colorSpace
                            )
                            softBitmap = hwBitmap?.copy(Bitmap.Config.ARGB_8888, false)
                            hwBitmap?.recycle()
                        } catch (_: Throwable) {
                            softBitmap = null
                        } finally {
                            try {
                                screenshot.hardwareBuffer.close()
                            } catch (_: Throwable) {
                            }
                        }

                        val bmp = softBitmap
                        if (bmp == null) {
                            handler.post {
                                scanInFlight = false
                                onResult(ScreenState.NONE, "", false)
                            }
                            return
                        }

                        // Priority 1: Always run ad/drama-ended OCR FIRST so white-themed ads
                        // are never short-circuited and misclassified as a stuck loading spinner.
                        val spinnerCandidate = prefs.loadingGuardEnabled && SpinnerDetector.detect(bmp)

                        if (!prefs.useOcrFallback) {
                            bmp.recycle()
                            handler.post {
                                scanInFlight = false
                                onResult(ScreenState.NONE, "", spinnerCandidate && !nodeAdMarker)
                            }
                            return
                        }

                        val detector = ocrDetector ?: OcrDetector().also { ocrDetector = it }
                        detector.detectFromScreenshot(bmp) { ocrState, detail, hasAdMarker ->
                            bmp.recycle()
                            handler.post {
                                scanInFlight = false
                                // Suppress loading-spinner trigger whenever OCR matched a real state
                                // or spotted the small "广告"/CTA marker on screen.
                                val isRealSpinner =
                                    ocrState == ScreenState.NONE &&
                                        !hasAdMarker &&
                                        !nodeAdMarker &&
                                        spinnerCandidate
                                onResult(ocrState, detail, isRealSpinner)
                            }
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        handler.post {
                            scanInFlight = false
                            onResult(ScreenState.NONE, "", false)
                        }
                    }
                }
            )
        } catch (_: Throwable) {
            scanInFlight = false
            onResult(ScreenState.NONE, "", false)
        }
    }

    private fun collectAccessibilityText(): String {
        val sb = StringBuilder()
        try {
            val roots = mutableListOf<AccessibilityNodeInfo>()
            rootInActiveWindow?.let { roots.add(it) }
            windows?.forEach { win ->
                val pkg = win.root?.packageName?.toString().orEmpty()
                if (pkg != packageName && pkg.isNotEmpty()) {
                    win.root?.let { roots.add(it) }
                }
            }
            var visited = 0
            fun traverse(node: AccessibilityNodeInfo?, depth: Int) {
                if (node == null || depth > 24 || visited > 220) return
                visited++
                node.text?.let { if (it.isNotBlank()) sb.append(it).append(' ') }
                node.contentDescription?.let { if (it.isNotBlank()) sb.append(it).append(' ') }
                val count = node.childCount
                for (i in 0 until count) {
                    traverse(node.getChild(i), depth + 1)
                }
            }
            roots.forEach { traverse(it, 0) }
        } catch (_: Throwable) {
        }
        return sb.toString()
    }

    private fun randomDelayMs(minSec: Float, maxSec: Float): Long {
        val low = minSec.coerceAtLeast(0.5f)
        val high = maxSec.coerceAtLeast(low)
        val chosen = if (high <= low) low else low + Random.nextFloat() * (high - low)
        return (chosen * 1000f).toLong()
    }

    private fun notifyStateChanged() {
        handler.post {
            stateListener?.invoke()
        }
    }

    companion object {
        const val WECHAT_PACKAGE = "com.tencent.mm"

        @Volatile
        var instance: AutoDramaService? = null
            private set

        @Volatile
        var stateListener: (() -> Unit)? = null
    }
}
