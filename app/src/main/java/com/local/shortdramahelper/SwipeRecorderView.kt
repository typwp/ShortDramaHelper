package com.local.shortdramahelper

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View

/**
 * Full-screen touch canvas that captures an upward swipe gesture,
 * renders the live trail, and previews the resampled playback dot rhythm.
 */
class SwipeRecorderView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var onSwipeCaptured: ((Result<RecordedSwipe>) -> Unit)? = null

    private val rawSamples = mutableListOf<SwipePoint>()
    private val rawPath = Path()
    private var previewSwipe: RecordedSwipe? = null
    private var previewStartMs = 0L
    private var downTimeMs = 0L

    private val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2E3746")
        style = Paint.Style.STROKE
        strokeWidth = dp(1.5f)
        pathEffect = DashPathEffect(floatArrayOf(dp(6f), dp(6f)), 0f)
    }

    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#475569")
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#10B981")
        style = Paint.Style.STROKE
        strokeWidth = dp(5f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val pointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#34D399")
        style = Paint.Style.FILL
    }

    private val ghostPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F59E0B")
        style = Paint.Style.FILL
    }

    fun clearRecording() {
        rawSamples.clear()
        rawPath.reset()
        previewSwipe = null
        previewStartMs = 0L
        invalidate()
    }

    fun playPreview(swipe: RecordedSwipe) {
        previewSwipe = swipe
        previewStartMs = SystemClock.uptimeMillis()
        invalidate()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val w = width.coerceAtLeast(1).toFloat()
        val h = height.coerceAtLeast(1).toFloat()

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                rawSamples.clear()
                previewSwipe = null
                rawPath.reset()
                rawPath.moveTo(event.x, event.y)
                downTimeMs = event.eventTime
                rawSamples.add(
                    SwipePoint(
                        nx = (event.x / w).coerceIn(0.02f, 0.98f),
                        ny = (event.y / h).coerceIn(0.02f, 0.98f),
                        tMs = 0L
                    )
                )
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.historySize) {
                    val hx = event.getHistoricalX(i)
                    val hy = event.getHistoricalY(i)
                    val ht = (event.getHistoricalEventTime(i) - downTimeMs).coerceAtLeast(0L)
                    rawPath.lineTo(hx, hy)
                    rawSamples.add(
                        SwipePoint(
                            nx = (hx / w).coerceIn(0.02f, 0.98f),
                            ny = (hy / h).coerceIn(0.02f, 0.98f),
                            tMs = ht
                        )
                    )
                }
                rawPath.lineTo(event.x, event.y)
                rawSamples.add(
                    SwipePoint(
                        nx = (event.x / w).coerceIn(0.02f, 0.98f),
                        ny = (event.y / h).coerceIn(0.02f, 0.98f),
                        tMs = (event.eventTime - downTimeMs).coerceAtLeast(0L)
                    )
                )
                invalidate()
                return true
            }

            MotionEvent.ACTION_UP -> {
                rawPath.lineTo(event.x, event.y)
                rawSamples.add(
                    SwipePoint(
                        nx = (event.x / w).coerceIn(0.02f, 0.98f),
                        ny = (event.y / h).coerceIn(0.02f, 0.98f),
                        tMs = (event.eventTime - downTimeMs).coerceAtLeast(0L)
                    )
                )
                val result = RecordedSwipe.fromRawSamples(rawSamples)
                result.onSuccess { playPreview(it) }
                onSwipeCaptured?.invoke(result)
                invalidate()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                clearRecording()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()

        // Subtle center guide line & upward chevron
        val cx = w / 2f
        val topY = h * 0.24f
        val bottomY = h * 0.74f
        canvas.drawLine(cx, bottomY, cx, topY, guidePaint)
        canvas.drawLine(cx - dp(12f), topY + dp(14f), cx, topY, arrowPaint)
        canvas.drawLine(cx + dp(12f), topY + dp(14f), cx, topY, arrowPaint)

        // Recorded trail
        if (!rawPath.isEmpty) {
            canvas.drawPath(rawPath, trailPaint)
        }

        // Control points of the resampled swipe
        val swipe = previewSwipe
        if (swipe != null) {
            for (pt in swipe.points) {
                canvas.drawCircle(pt.nx * w, pt.ny * h, dp(4f), pointPaint)
            }
            // Looping ghost dot showing exact recorded velocity rhythm
            val total = swipe.totalDurationMs.coerceAtLeast(1L)
            val cycle = total + 700L
            val elapsed = (SystemClock.uptimeMillis() - previewStartMs) % cycle
            if (elapsed <= total) {
                val (gx, gy) = samplePositionAt(swipe, elapsed)
                canvas.drawCircle(gx * w, gy * h, dp(10f), ghostPaint)
            }
            postInvalidateOnAnimation()
        }
    }

    private fun samplePositionAt(swipe: RecordedSwipe, tMs: Long): Pair<Float, Float> {
        val pts = swipe.points
        if (pts.isEmpty()) return 0.5f to 0.5f
        if (tMs <= pts.first().tMs) return pts.first().nx to pts.first().ny
        if (tMs >= pts.last().tMs) return pts.last().nx to pts.last().ny
        for (i in 0 until pts.lastIndex) {
            val a = pts[i]
            val b = pts[i + 1]
            if (tMs in a.tMs..b.tMs) {
                val span = (b.tMs - a.tMs).coerceAtLeast(1L)
                val f = (tMs - a.tMs).toFloat() / span.toFloat()
                return (a.nx + (b.nx - a.nx) * f) to (a.ny + (b.ny - a.ny) * f)
            }
        }
        return pts.last().nx to pts.last().ny
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
