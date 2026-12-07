package com.rimasbac.roadprint.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The preview downscale (SharpImage): every screen pixel averages the card area it covers. */
class AreaAverageTest {
    private fun grey(v: Int) = (0xff shl 24) or (v shl 16) or (v shl 8) or v
    private fun red(c: Int) = (c shr 16) and 0xff

    @Test
    fun halvingAveragesEachTwoByTwoBlock() {
        val src = intArrayOf(grey(0), grey(100), grey(200), grey(40), grey(0), grey(100), grey(200), grey(40))
        val out = areaAverage(src, 4, 2, 2, 1)
        assertEquals(listOf(50, 120), out.map(::red))
    }

    @Test
    fun fineDetailBecomesEvenToneInsteadOfGrain() {
        // A one-pixel checkerboard, like hillshade texture, shrunk by the phone preview's ~1.8×.
        val w = 1080; val h = 1920
        val src = IntArray(w * h) { i -> if ((i % w + i / w) % 2 == 0) grey(0) else grey(255) }
        val out = areaAverage(src, w, h, 600, 1067)
        val values = out.map(::red)
        assertTrue("min ${values.min()} max ${values.max()}", values.min() >= 100 && values.max() <= 155)
    }

    @Test
    fun transparentPixelsDoNotDarkenTheEdge() {
        val white = 0xffffffff.toInt()
        val out = areaAverage(intArrayOf(white, 0), 2, 1, 1, 1)
        assertEquals(255, red(out[0]))
        assertEquals(128, out[0] ushr 24)
    }

    @Test
    fun uniformStaysUniform() {
        val out = areaAverage(IntArray(7 * 5) { grey(77) }, 7, 5, 3, 2)
        assertTrue(out.all { it == grey(77) })
    }
}
