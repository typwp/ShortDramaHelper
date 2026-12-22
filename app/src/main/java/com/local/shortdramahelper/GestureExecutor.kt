package com.local.shortdramahelper

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import kotlin.random.Random

/**
 * Performs fast, variable-speed human-like upward flicks (via chained StrokeDescription
 * segments so velocity accelerates -> flicks -> decelerates naturally) or replays the
 * user's own recorded upward swipe with slight per-run speed & trajectory variation.
 */
class GestureExecutor(
    private val service: AccessibilityService,
    private val prefs: AppPrefs
) {

    private data class Segment(val path: Path, val durationMs: Long)

    fun performSwipeUp(onDone: (ok: Boolean, detail: String) -> Unit) {
        val (w, h) = screenSize()
        val bank = prefs.getRecordedSwipes()
        val segments: List<Segment>
        val detail: String
        if (bank.isNotEmpty()) {
            val idx = Random.nextInt(bank.size)
            segments = buildRecordedSegments(bank[idx], w, h)
            detail = "手势 #${idx + 1}/${bank.size}"
        } else {
            segments = buildHumanFlickSegments(w, h)
            detail = "默认仿真快滑"
        }
        dispatchChainedSegments(segments, index = 0, previousStroke = null) { ok ->
            onDone(ok, detail)
        }
    }

    /**
     * Replays a user-recorded swipe preserving its velocity curve while adding
     * subtle random speed (0.86x..1.16x) and position jitter every time.
     */
    private fun buildRecordedSegments(recorded: RecordedSwipe, w: Float, h: Float): List<Segment> {
        val globalSpeedFactor = randomFloat(0.86f, 1.16f)
        val shiftX = w * randomFloat(-0.035f, 0.035f)
        val shiftY = h * randomFloat(-0.025f, 0.025f)

        val jitteredPts = recorded.points.map { p ->
            val x = (p.nx * w + shiftX + w * randomFloat(-0.008f, 0.008f)).coerceIn(w * 0.06f, w * 0.94f)
            val y = (p.ny * h + shiftY + h * randomFloat(-0.008f, 0.008f)).coerceIn(h * 0.08f, h * 0.92f)
            Triple(x, y, p.tMs)
        }

        val out = mutableListOf<Segment>()
        for (i in 0 until jitteredPts.lastIndex) {
            val a = jitteredPts[i]
            val b = jitteredPts[i + 1]
            val baseDur = (b.third - a.third).coerceAtLeast(RecordedSwipe.MIN_SEGMENT_MS)
            val segJitter = randomFloat(0.90f, 1.12f)
            val dur = (baseDur * globalSpeedFactor * segJitter).toLong().coerceAtLeast(22L)
            val ctrlX = (a.first + b.first) / 2f + w * randomFloat(-0.012f, 0.012f)
            val ctrlY = (a.second + b.second) / 2f
            val path = Path().apply {
                moveTo(a.first, a.second)
                quadTo(ctrlX, ctrlY, b.first, b.second)
            }
            out.add(Segment(path, dur))
        }
        return out
    }

    /**
     * Built-in fast human flick: 3 continuous segments totaling ~145–235ms
     * (push-off -> rapid mid-screen flick -> gentle follow-through deceleration).
     */
    private fun buildHumanFlickSegments(w: Float, h: Float): List<Segment> {
        val totalMs = Random.nextLong(145L, 236L)
        val startX = w * randomFloat(0.38f, 0.62f)
        val startY = h * randomFloat(0.69f, 0.80f)
        val totalDy = h * randomFloat(0.46f, 0.56f)
        val endY = (startY - totalDy).coerceIn(h * 0.14f, h * 0.32f)
        val realDy = startY - endY
        val driftX = w * randomFloat(-0.07f, 0.07f)

        // Variable velocity fractions: slow-ish launch, FAST middle, slow-ish release
        val d1 = randomFloat(0.17f, 0.23f)
        val d2 = randomFloat(0.54f, 0.62f)
        val t1Ratio = randomFloat(0.28f, 0.35f)
        val t2Ratio = randomFloat(0.33f, 0.40f)

        val p0x = startX
        val p0y = startY
        val p1x = (startX + driftX * 0.25f + w * randomFloat(-0.018f, 0.018f)).coerceIn(w * 0.12f, w * 0.88f)
        val p1y = startY - realDy * d1
        val p2x = (startX + driftX * 0.78f + w * randomFloat(-0.022f, 0.022f)).coerceIn(w * 0.12f, w * 0.88f)
        val p2y = startY - realDy * (d1 + d2)
        val p3x = (startX + driftX).coerceIn(w * 0.12f, w * 0.88f)
        val p3y = endY

        val dur1 = (totalMs * t1Ratio).toLong().coerceAtLeast(36L)
        val dur2 = (totalMs * t2Ratio).toLong().coerceAtLeast(42L)
        val dur3 = (totalMs - dur1 - dur2).coerceAtLeast(36L)

        fun curve(ax: Float, ay: Float, bx: Float, by: Float): Path {
            val midX = (ax + bx) / 2f + w * randomFloat(-0.01f, 0.01f)
            val midY = (ay + by) / 2f
            return Path().apply {
                moveTo(ax, ay)
                quadTo(midX, midY, bx, by)
            }
        }

        return listOf(
            Segment(curve(p0x, p0y, p1x, p1y), dur1),
            Segment(curve(p1x, p1y, p2x, p2y), dur2),
            Segment(curve(p2x, p2y, p3x, p3y), dur3)
        )
    }

    private fun dispatchChainedSegments(
        segments: List<Segment>,
        index: Int,
        previousStroke: GestureDescription.StrokeDescription?,
        onDone: (Boolean) -> Unit
    ) {
        if (index >= segments.size) {
            onDone(true)
            return
        }
        val seg = segments[index]
        val hasMore = index < segments.lastIndex
        val stroke = if (previousStroke == null) {
            GestureDescription.StrokeDescription(seg.path, 0L, seg.durationMs, hasMore)
        } else {
            previousStroke.continueStroke(seg.path, 0L, seg.durationMs, hasMore)
        }
        val gesture = GestureDescription.Builder().addStroke(stroke).build()

        val accepted = service.dispatchGesture(
            gesture,
            object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    if (hasMore) {
                        dispatchChainedSegments(segments, index + 1, stroke, onDone)
                    } else {
                        onDone(true)
                    }
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    onDone(false)
                }
            },
            null
        )
        if (!accepted) {
            onDone(false)
        }
    }

    /**
     * Taps the center featured drama card on the "本剧已结束" page.
     * Deliberately targets y = 46%..62% so it avoids the "稍后看" button near y = 73%.
     */
    fun performTapCenterCard(onDone: (Boolean) -> Unit) {
        val (w, h) = screenSize()
        val tapX = w * randomFloat(0.36f, 0.64f)
        val tapY = h * randomFloat(0.46f, 0.62f)
        val durationMs = Random.nextLong(55L, 115L)

        val path = Path().apply {
            moveTo(tapX, tapY)
            lineTo(tapX + randomFloat(-2f, 2f), tapY + randomFloat(-2f, 2f))
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, durationMs))
            .build()

        val accepted = service.dispatchGesture(
            gesture,
            object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    onDone(true)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    onDone(false)
                }
            },
            null
        )
        if (!accepted) {
            onDone(false)
        }
    }

    private fun screenSize(): Pair<Float, Float> {
        val wm = service.getSystemService(WindowManager::class.java)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.currentWindowMetrics.bounds
            bounds.width().toFloat() to bounds.height().toFloat()
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(metrics)
            metrics.widthPixels.toFloat() to metrics.heightPixels.toFloat()
        }
    }

    private fun randomFloat(min: Float, max: Float): Float {
        return min + Random.nextFloat() * (max - min)
    }
}
