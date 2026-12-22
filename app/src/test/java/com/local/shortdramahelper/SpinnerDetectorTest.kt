package com.local.shortdramahelper

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.sqrt

class SpinnerDetectorTest {

    @Test
    fun syntheticBlackScreenWithSpinner_returnsTrue() {
        val w = 900
        val h = 2000
        val cx = w / 2f
        val cy = h * 0.464f
        val radius = 30f
        val detected = SpinnerDetector.analyze(w, h) { x, y ->
            val dx = x - cx
            val dy = y - cy
            val dist = sqrt(dx * dx + dy * dy)
            val gray = if (abs(dist - radius) <= 2.2f) {
                if (x < cx && y < cy) 240 else if (x >= cx && y < cy) 190 else if (x < cx) 150 else 90
            } else {
                0
            }
            (0xFF shl 24) or (gray shl 16) or (gray shl 8) or gray
        }
        assertTrue(detected)
    }

    @Test
    fun syntheticBrightSceneWithSpinner_returnsTrue() {
        val w = 900
        val h = 2000
        val cx = w / 2f
        val cy = h * 0.464f
        val radius = 30f
        val detected = SpinnerDetector.analyze(w, h) { x, y ->
            val dx = x - cx
            val dy = y - cy
            val dist = sqrt(dx * dx + dy * dy)
            if (abs(dist - radius) <= 2.2f) {
                val gray = if (x < cx && y < cy) 250 else if (x >= cx && y < cy) 220 else if (x < cx) 185 else 135
                (0xFF shl 24) or (gray shl 16) or (gray shl 8) or gray
            } else {
                // Mid-gray bright video background
                0xFF6A6258.toInt()
            }
        }
        assertTrue(detected)
    }

    @Test
    fun pureBlackScreen_returnsFalse() {
        assertFalse(SpinnerDetector.analyze(900, 2000) { _, _ -> 0xFF000000.toInt() })
    }

    @Test
    fun realUploadedScreenshots_matchExpected() {
        val dirPath = System.getProperty("spinnerTestDir") ?: return
        val dir = File(dirPath)
        if (!dir.exists()) return

        fun check(filename: String): Boolean {
            val img = ImageIO.read(File(dir, filename))
            return SpinnerDetector.analyze(img.width, img.height) { x, y ->
                img.getRGB(x, y)
            }
        }

        // BOTH loading spinner screenshots MUST be true (black initial load + bright mid-episode stall)
        assertTrue("Expected black spinner true", check("media_1797874832234_6d855ece.jpg"))
        assertTrue("Expected bright mid-episode spinner true", check("media_1797896249425_f0c95a2b.jpg"))

        // All non-spinner screens MUST be false
        assertFalse("Normal playback", check("media_1797872471275_12468e42.jpg"))
        assertFalse("Ad countdown", check("media_1797872488059_769b2a07.jpg"))
        assertFalse("Ad ready", check("media_1797872497079_003ecaad.jpg"))
        assertFalse("Drama ended", check("media_1797872625028_890f0597.jpg"))
    }
}
