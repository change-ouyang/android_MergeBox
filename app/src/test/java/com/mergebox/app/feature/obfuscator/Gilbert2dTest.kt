package com.mergebox.app.feature.obfuscator

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 校验 Gilbert2d 空间填充曲线与像素混淆/解混淆算法：
 * 1. 曲线必须无重复、无遗漏地覆盖矩形全部像素；
 * 2. obfuscate -> deobfuscate 必须逐像素完全无损还原；
 * 3. 与原站 JS `gilbert2d` 在负数折半、宽高非整除及黄金分割偏移上完全一致。
 */
class Gilbert2dTest {

    @Test
    fun curveCoversEveryPixelExactlyOnce() {
        val cases = listOf(
            1 to 1,
            1 to 7,
            7 to 1,
            2 to 2,
            3 to 5,
            5 to 3,
            4 to 9,
            9 to 4,
            10 to 10,
            13 to 17,
            24 to 7,
        )
        for ((w, h) in cases) {
            val curve = Gilbert2d.curveIndices(w, h)
            val total = w * h
            assertEquals("size mismatch for ${w}x$h", total, curve.size)
            val seen = BooleanArray(total)
            for (idx in curve) {
                assertTrue("out of bounds idx=$idx for ${w}x$h", idx in 0 until total)
                assertTrue("duplicate idx=$idx for ${w}x$h", !seen[idx])
                seen[idx] = true
            }
        }
    }

    @Test
    fun roundTripRestoresOriginalPixels() {
        val cases = listOf(
            1 to 1,
            2 to 3,
            5 to 5,
            7 to 11,
            12 to 4,
            19 to 13,
        )
        for ((w, h) in cases) {
            val src = IntArray(w * h) { i -> 0xFF000000.toInt() or (i * 2654435761L).toInt() }
            val enc = Gilbert2d.obfuscate(src, w, h)
            val dec = Gilbert2d.deobfuscate(enc, w, h)
            assertArrayEquals("round-trip failed for ${w}x$h", src, dec)
        }
    }

    @Test
    fun matchesOriginalJsGoldenOffset() {
        // 原站 JS: Math.round((Math.sqrt(5) - 1) / 2 * w * h)
        assertEquals(6, Gilbert2d.goldenOffset(3, 3)) // 5.562 -> 6
        assertEquals(15, Gilbert2d.goldenOffset(4, 6)) // 14.832 -> 15
        assertEquals(1, Gilbert2d.goldenOffset(1, 2)) // 1.236 -> 1
    }

    @Test
    fun matchesOriginalJsCurveFor3x3And4x3() {
        // 已用原站 JS gilbert2d() 直接校验输出坐标（y * width + x）
        val expected3x3 = intArrayOf(
            0, 3, 6, 7, 8, 5, 4, 1, 2,
        )
        assertArrayEquals(expected3x3, Gilbert2d.curveIndices(3, 3))

        val expected4x3 = intArrayOf(0, 1, 5, 4, 8, 9, 10, 11, 7, 6, 2, 3)
        assertArrayEquals(expected4x3, Gilbert2d.curveIndices(4, 3))
    }

    @Test
    fun singlePixelImageIsIdentity() {
        val src = intArrayOf(0xFF123456.toInt())
        assertArrayEquals(src, Gilbert2d.obfuscate(src, 1, 1))
        assertArrayEquals(src, Gilbert2d.deobfuscate(src, 1, 1))
    }
}
