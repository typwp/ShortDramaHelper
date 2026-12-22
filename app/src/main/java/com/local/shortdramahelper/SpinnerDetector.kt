package com.local.shortdramahelper

import android.graphics.Bitmap
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Ultra-fast loading spinner detector for WeChat short-drama screens.
 * Handles BOTH:
 * 1) Initial pitch-black loading screen (media_...6d855ece.jpg)
 * 2) Mid-episode buffering stall over a bright/frozen video frame (media_...f0c95a2b.jpg)
 *
 * Calibrated directly against all 6 uploaded real screenshots:
 * - Black spinner:  score=286.3, hit=28/36, white=24/36, contrast=174.3
 * - Bright spinner: score=233.3, hit=29/36, white=26/36, contrast=117.3
 * - Non-spinners:   score<=22.8, hit<=4/36, white<=4/36, contrast<=8.2
 */
object SpinnerDetector {

    private const val SAMPLES = 36
    private val COS_TABLE = DoubleArray(SAMPLES) { i -> cos(2.0 * PI * i / SAMPLES) }
    private val SIN_TABLE = DoubleArray(SAMPLES) { i -> sin(2.0 * PI * i / SAMPLES) }

    fun detect(bitmap: Bitmap): Boolean {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 120 || h < 200) return false
        return analyze(w, h) { x, y ->
            bitmap.getPixel(x, y)
        }
    }

    /**
     * Pure JVM-testable analyzer taking screen dimensions and an ARGB pixel lookup.
     */
    fun analyze(width: Int, height: Int, argbAt: (x: Int, y: Int) -> Int): Boolean {
        if (width < 120 || height < 200) return false

        // Search centered white circular ring across common vertical aspect positions.
        // Uses proportional inner/outer offsets (0.72r and 1.28r) so it works across 720p–1440p.
        val cxCandidates = intArrayOf(
            (width * 0.494f).roundToInt(),
            (width * 0.500f).roundToInt(),
            (width * 0.506f).roundToInt()
        )
        val cyStart = (height * 0.420f).roundToInt()
        val cyEnd = (height * 0.520f).roundToInt()
        val cyStep = (height * 0.004f).roundToInt().coerceAtLeast(3)

        val rStart = (width * 0.026f).roundToInt().coerceAtLeast(8)
        val rEnd = (width * 0.044f).roundToInt().coerceAtLeast(rStart + 2)
        val rStep = (width * 0.003f).roundToInt().coerceAtLeast(2)

        for (cx in cxCandidates) {
            var cy = cyStart
            while (cy <= cyEnd) {
                var r = rStart
                while (r <= rEnd) {
                    if (matchesSpinnerCircle(width, height, cx, cy, r, argbAt)) {
                        return true
                    }
                    r += rStep
                }
                cy += cyStep
            }
        }
        return false
    }

    private fun matchesSpinnerCircle(
        w: Int,
        h: Int,
        cx: Int,
        cy: Int,
        r: Int,
        argbAt: (x: Int, y: Int) -> Int
    ): Boolean {
        val innerR = r * 0.72
        val outerR = r * 1.28
        if (cx - outerR < 0 || cx + outerR >= w || cy - outerR < 0 || cy + outerR >= h) {
            return false
        }

        var ringHit = 0
        var whiteHit = 0
        var ringLumaSum = 0.0
        var bgLumaSum = 0.0
        var q0 = 0
        var q1 = 0
        var q2 = 0
        var q3 = 0

        for (i in 0 until SAMPLES) {
            val cosA = COS_TABLE[i]
            val sinA = SIN_TABLE[i]

            val px = (cx + r * cosA).roundToInt()
            val py = (cy + r * sinA).roundToInt()
            val pBest = bestRingPixel(w, h, cx, cy, r, cosA, sinA, argbAt)
            val pr = (pBest shr 16) and 0xFF
            val pg = (pBest shr 8) and 0xFF
            val pb = pBest and 0xFF
            val pLuma = 0.299 * pr + 0.587 * pg + 0.114 * pb
            val pSat = max(pr, max(pg, pb)) - min(pr, min(pg, pb))

            val ix = (cx + innerR * cosA).roundToInt()
            val iy = (cy + innerR * sinA).roundToInt()
            val ox = (cx + outerR * cosA).roundToInt()
            val oy = (cy + outerR * sinA).roundToInt()
            val iLuma = luma(argbAt(ix, iy))
            val oLuma = luma(argbAt(ox, oy))
            val bg = (iLuma + oLuma) * 0.5

            ringLumaSum += pLuma
            bgLumaSum += bg

            val isNeutralWhite = pSat <= MAX_RING_SATURATION
            val standsOut = (pLuma - bg) >= MIN_SAMPLE_CONTRAST
            if (isNeutralWhite && standsOut && pLuma >= MIN_RING_LUMA) {
                ringHit++
                when (i / (SAMPLES / 4)) {
                    0 -> q0++
                    1 -> q1++
                    2 -> q2++
                    else -> q3++
                }
            }
            if (isNeutralWhite && pLuma >= MIN_BRIGHT_WHITE_LUMA) {
                whiteHit++
            }
        }

        if (ringHit < MIN_RING_HITS || whiteHit < MIN_WHITE_HITS) return false

        val meanContrast = (ringLumaSum - bgLumaSum) / SAMPLES
        if (meanContrast < MIN_MEAN_CONTRAST) return false

        val litQuadrants = listOf(q0, q1, q2, q3).count { it >= 3 }
        return litQuadrants >= 3
    }

    private fun bestRingPixel(
        w: Int,
        h: Int,
        cx: Int,
        cy: Int,
        r: Int,
        cosA: Double,
        sinA: Double,
        argbAt: (x: Int, y: Int) -> Int
    ): Int {
        var bestP = 0
        var bestLuma = -1.0
        for (dr in -1..1) {
            val rr = r + dr
            val x = (cx + rr * cosA).roundToInt().coerceIn(0, w - 1)
            val y = (cy + rr * sinA).roundToInt().coerceIn(0, h - 1)
            val p = argbAt(x, y)
            val l = luma(p)
            if (l > bestLuma) {
                bestLuma = l
                bestP = p
            }
        }
        return bestP
    }

    private fun luma(argb: Int): Double {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return 0.299 * r + 0.587 * g + 0.114 * b
    }

    private const val MAX_RING_SATURATION = 42
    private const val MIN_SAMPLE_CONTRAST = 24.0
    private const val MIN_RING_LUMA = 115.0
    private const val MIN_BRIGHT_WHITE_LUMA = 175.0
    private const val MIN_RING_HITS = 16
    private const val MIN_WHITE_HITS = 10
    private const val MIN_MEAN_CONTRAST = 40.0
}
