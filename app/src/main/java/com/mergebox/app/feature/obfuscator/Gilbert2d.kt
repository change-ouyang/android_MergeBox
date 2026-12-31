package com.mergebox.app.feature.obfuscator

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sign
import kotlin.math.sqrt

/**
 * 广义 Hilbert（Gilbert 2D）空间填充曲线像素混淆算法。
 *
 * 与 `https://xfqtphx.netlify.app/`（「小番茄图片混淆」）保持逐像素完全一致：
 * - 使用相同的矩形递归拆分分支；
 * - 负数折半向负无穷取整（对应 JS 的 `Math.floor(v / 2)`）；
 * - 偏移量按 JS `Math.round((Math.sqrt(5) - 1) / 2 * width * height)` 计算。
 *
 * 纯 Kotlin 实现（无 Android 依赖），便于 JVM 单元测试回归验证。
 */
object Gilbert2d {

    private val GOLDEN_RATIO_CONJUGATE = (sqrt(5.0) - 1.0) / 2.0

    /**
     * 计算与原站 JS `Math.round((Math.sqrt(5) - 1) / 2 * width * height)` 等价的偏移量。
     */
    fun goldenOffset(width: Int, height: Int): Int {
        val total = width.toLong() * height.toLong()
        require(width > 0 && height > 0 && total <= Int.MAX_VALUE) {
            "Invalid image dimensions: ${width}x$height"
        }
        // JS Math.round(x) 等价于 Math.floor(x + 0.5)
        val raw = floor(GOLDEN_RATIO_CONJUGATE * total.toDouble() + 0.5).toLong()
        return (raw % total).toInt()
    }

    /**
     * 生成 `width * height` 的扁平像素索引序列，每个元素为 `y * width + x`。
     */
    fun curveIndices(width: Int, height: Int): IntArray {
        val total = width.toLong() * height.toLong()
        require(width > 0 && height > 0 && total <= Int.MAX_VALUE) {
            "Invalid image dimensions: ${width}x$height"
        }
        val out = IntArray(total.toInt())
        var cursor = 0

        fun generate2d(x0: Int, y0: Int, ax: Int, ay: Int, bx: Int, by: Int) {
            var x = x0
            var y = y0
            val w = abs(ax + ay)
            val h = abs(bx + by)

            val dax = ax.sign
            val day = ay.sign
            val dbx = bx.sign
            val dby = by.sign

            if (h == 1) {
                for (i in 0 until w) {
                    out[cursor++] = y * width + x
                    x += dax
                    y += day
                }
                return
            }

            if (w == 1) {
                for (i in 0 until h) {
                    out[cursor++] = y * width + x
                    x += dbx
                    y += dby
                }
                return
            }

            // 算术右移 1 位在补码下严格等价于 floor(v / 2.0)，避免 Kotlin `/` 对负数向零截断
            var ax2 = ax shr 1
            var ay2 = ay shr 1
            var bx2 = bx shr 1
            var by2 = by shr 1

            val w2 = abs(ax2 + ay2)
            val h2 = abs(bx2 + by2)

            if (2 * w > 3 * h) {
                if ((w2 % 2 != 0) && (w > 2)) {
                    ax2 += dax
                    ay2 += day
                }
                generate2d(x, y, ax2, ay2, bx, by)
                generate2d(x + ax2, y + ay2, ax - ax2, ay - ay2, bx, by)
            } else {
                if ((h2 % 2 != 0) && (h > 2)) {
                    bx2 += dbx
                    by2 += dby
                }
                generate2d(x, y, bx2, by2, ax2, ay2)
                generate2d(x + bx2, y + by2, ax, ay, bx - bx2, by - by2)
                generate2d(
                    x + (ax - dax) + (bx2 - dbx),
                    y + (ay - day) + (by2 - dby),
                    -bx2,
                    -by2,
                    -(ax - ax2),
                    -(ay - ay2),
                )
            }
        }

        if (width >= height) {
            generate2d(0, 0, width, 0, 0, height)
        } else {
            generate2d(0, 0, 0, height, width, 0)
        }
        return out
    }

    /**
     * 对 `ARGB_8888` 像素数组执行混淆（`encrypt`）。
     */
    fun obfuscate(pixels: IntArray, width: Int, height: Int): IntArray {
        val total = pixels.size
        require(total == width * height) { "Pixel buffer size mismatch" }
        val curve = curveIndices(width, height)
        val offset = goldenOffset(width, height)
        val gap = total - offset
        val dst = IntArray(total)
        for (i in 0 until total) {
            val j = if (i < gap) i + offset else i - gap
            dst[curve[j]] = pixels[curve[i]]
        }
        return dst
    }

    /**
     * 对 `ARGB_8888` 像素数组执行解混淆（`decrypt`）。
     */
    fun deobfuscate(pixels: IntArray, width: Int, height: Int): IntArray {
        val total = pixels.size
        require(total == width * height) { "Pixel buffer size mismatch" }
        val curve = curveIndices(width, height)
        val offset = goldenOffset(width, height)
        val gap = total - offset
        val dst = IntArray(total)
        for (i in 0 until total) {
            val j = if (i < gap) i + offset else i - gap
            dst[curve[i]] = pixels[curve[j]]
        }
        return dst
    }
}
