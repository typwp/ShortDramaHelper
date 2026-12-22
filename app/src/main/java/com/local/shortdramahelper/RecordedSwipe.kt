package com.local.shortdramahelper

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Compact normalized upward-swipe recording storing (nx, ny, tMs) control points.
 * Designed to replay via 3..4 continuous GestureDescription segments so original
 * speed curve (acceleration -> flick -> deceleration) is preserved with natural jitter.
 */
data class SwipePoint(val nx: Float, val ny: Float, val tMs: Long)

data class RecordedSwipe(val points: List<SwipePoint>) {
    val totalDurationMs: Long
        get() = (points.lastOrNull()?.tMs ?: 0L) - (points.firstOrNull()?.tMs ?: 0L)

    val upwardSpanRatio: Float
        get() {
            if (points.size < 2) return 0f
            return points.first().ny - points.last().ny
        }

    fun encode(): String {
        return points.joinToString(";") { p ->
            "${round4(p.nx)},${round4(p.ny)},${p.tMs}"
        }
    }

    private fun round4(v: Float): String {
        return ((v * 10000f).roundToInt() / 10000f).toString()
    }

    companion object {
        const val MIN_SEGMENT_MS = 22L
        const val MIN_UPWARD_RATIO = 0.16f
        const val MIN_DURATION_MS = 60L
        const val MAX_DURATION_MS = 1200L

        fun decode(raw: String?): RecordedSwipe? {
            if (raw.isNullOrBlank()) return null
            return try {
                val pts = raw.split(";").mapNotNull { token ->
                    val parts = token.split(",")
                    if (parts.size != 3) return null
                    val nx = parts[0].toFloat()
                    val ny = parts[1].toFloat()
                    val t = parts[2].toLong()
                    SwipePoint(nx.coerceIn(0.02f, 0.98f), ny.coerceIn(0.02f, 0.98f), t.coerceAtLeast(0L))
                }
                if (pts.size < 2) null else RecordedSwipe(pts)
            } catch (_: Throwable) {
                null
            }
        }

        /**
         * Validates and resamples raw touch events into 4..5 points (3..4 velocity segments).
         */
        fun fromRawSamples(
            raw: List<SwipePoint>,
            targetSegments: Int = 4
        ): Result<RecordedSwipe> {
            if (raw.size < 2) {
                return Result.failure(IllegalArgumentException("滑动采样点太少，请重新滑动"))
            }
            val start = raw.first()
            val end = raw.last()
            val upwardDelta = start.ny - end.ny
            if (upwardDelta < MIN_UPWARD_RATIO) {
                return Result.failure(IllegalArgumentException("请向上滑动更大一些幅度（至少约屏幕 1/6）"))
            }
            if (abs(end.nx - start.nx) > upwardDelta * 1.4f) {
                return Result.failure(IllegalArgumentException("滑动过于横向，请偏竖直方向上滑"))
            }

            // Trim stagnant hold time right at ACTION_DOWN so playback feels crisp
            val moveStartIdx = raw.indexOfFirst { (start.ny - it.ny) > 0.01f }.let {
                if (it <= 0) 0 else (it - 1)
            }
            val trimmed = raw.subList(moveStartIdx, raw.size)
            val t0 = trimmed.first().tMs
            val normalized = trimmed.map { SwipePoint(it.nx, it.ny, (it.tMs - t0).coerceAtLeast(0L)) }
            val totalDur = normalized.last().tMs

            if (totalDur < MIN_DURATION_MS) {
                return Result.failure(IllegalArgumentException("滑动过快（${totalDur}ms），请稍稳一点再滑一次"))
            }
            if (totalDur > MAX_DURATION_MS) {
                return Result.failure(IllegalArgumentException("滑动过慢（${totalDur}ms），请像刷短剧一样快滑一次"))
            }

            val segments = targetSegments.coerceIn(2, 4).let { desired ->
                val maxByDuration = (totalDur / MIN_SEGMENT_MS).toInt().coerceAtLeast(1)
                minOf(desired, maxByDuration)
            }

            val resampled = mutableListOf<SwipePoint>()
            resampled.add(normalized.first())
            for (i in 1 until segments) {
                val targetT = (totalDur * i) / segments
                resampled.add(interpolateAt(normalized, targetT))
            }
            resampled.add(normalized.last())

            // Ensure strictly increasing timestamps >= MIN_SEGMENT_MS
            for (i in 1 until resampled.size) {
                val prevT = resampled[i - 1].tMs
                val cur = resampled[i]
                if (cur.tMs - prevT < MIN_SEGMENT_MS) {
                    resampled[i] = cur.copy(tMs = prevT + MIN_SEGMENT_MS)
                }
            }

            return Result.success(RecordedSwipe(resampled))
        }

        private fun interpolateAt(sorted: List<SwipePoint>, targetT: Long): SwipePoint {
            if (targetT <= sorted.first().tMs) return sorted.first()
            if (targetT >= sorted.last().tMs) return sorted.last()
            for (i in 0 until sorted.lastIndex) {
                val a = sorted[i]
                val b = sorted[i + 1]
                if (targetT in a.tMs..b.tMs) {
                    val span = (b.tMs - a.tMs).coerceAtLeast(1L)
                    val f = (targetT - a.tMs).toFloat() / span.toFloat()
                    return SwipePoint(
                        nx = a.nx + (b.nx - a.nx) * f,
                        ny = a.ny + (b.ny - a.ny) * f,
                        tMs = targetT
                    )
                }
            }
            return sorted.last()
        }
    }
}

/**
 * Ordered pool of multiple recorded swipes serialized as a single "|"-delimited string.
 * Supports backward-compatible decoding of a legacy single-swipe string.
 */
object RecordedSwipeBank {
    private const val SEP = "|"
    const val MAX_COUNT = 12

    fun decodeAll(raw: String?): List<RecordedSwipe> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(SEP)
            .mapNotNull { RecordedSwipe.decode(it) }
    }

    fun encodeAll(swipes: List<RecordedSwipe>): String? {
        if (swipes.isEmpty()) return null
        return swipes.take(MAX_COUNT).joinToString(SEP) { it.encode() }
    }
}
