package com.local.shortdramahelper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordedSwipeTest {

    @Test
    fun validSwipe_resamplesAndRoundTrips() {
        val raw = listOf(
            SwipePoint(0.50f, 0.78f, 0L),
            SwipePoint(0.50f, 0.76f, 20L),
            SwipePoint(0.51f, 0.68f, 60L),
            SwipePoint(0.52f, 0.45f, 110L),
            SwipePoint(0.52f, 0.25f, 170L)
        )
        val res = RecordedSwipe.fromRawSamples(raw)
        assertTrue(res.isSuccess)
        val swipe = res.getOrThrow()
        assertEquals(5, swipe.points.size)
        assertTrue(swipe.upwardSpanRatio >= 0.50f)
        for (i in 1 until swipe.points.size) {
            assertTrue(swipe.points[i].tMs - swipe.points[i - 1].tMs >= RecordedSwipe.MIN_SEGMENT_MS)
        }

        val encoded = swipe.encode()
        val decoded = RecordedSwipe.decode(encoded)
        assertNotNull(decoded)
        assertEquals(swipe.points.size, decoded!!.points.size)
        assertEquals(swipe.totalDurationMs, decoded.totalDurationMs)
    }

    @Test
    fun tooShortSwipe_isRejected() {
        val raw = listOf(
            SwipePoint(0.50f, 0.60f, 0L),
            SwipePoint(0.50f, 0.52f, 120L)
        )
        assertTrue(RecordedSwipe.fromRawSamples(raw).isFailure)
    }

    @Test
    fun downwardSwipe_isRejected() {
        val raw = listOf(
            SwipePoint(0.50f, 0.30f, 0L),
            SwipePoint(0.50f, 0.75f, 180L)
        )
        assertTrue(RecordedSwipe.fromRawSamples(raw).isFailure)
    }

    @Test
    fun horizontalSwipe_isRejected() {
        val raw = listOf(
            SwipePoint(0.15f, 0.70f, 0L),
            SwipePoint(0.80f, 0.48f, 180L)
        )
        assertTrue(RecordedSwipe.fromRawSamples(raw).isFailure)
    }

    @Test
    fun tooSlowSwipe_isRejected() {
        val raw = listOf(
            SwipePoint(0.50f, 0.78f, 0L),
            SwipePoint(0.50f, 0.25f, 1600L)
        )
        assertTrue(RecordedSwipe.fromRawSamples(raw).isFailure)
    }

    @Test
    fun bank_encodesAndDecodesMultipleSwipes() {
        val s1 = RecordedSwipe.fromRawSamples(
            listOf(
                SwipePoint(0.48f, 0.78f, 0L),
                SwipePoint(0.50f, 0.50f, 90L),
                SwipePoint(0.51f, 0.24f, 160L)
            )
        ).getOrThrow()
        val s2 = RecordedSwipe.fromRawSamples(
            listOf(
                SwipePoint(0.55f, 0.76f, 0L),
                SwipePoint(0.53f, 0.45f, 110L),
                SwipePoint(0.52f, 0.22f, 200L)
            )
        ).getOrThrow()

        val encoded = RecordedSwipeBank.encodeAll(listOf(s1, s2))
        val decoded = RecordedSwipeBank.decodeAll(encoded)
        assertEquals(2, decoded.size)
        assertEquals(s1.totalDurationMs, decoded[0].totalDurationMs)
        assertEquals(s2.totalDurationMs, decoded[1].totalDurationMs)
    }
}
