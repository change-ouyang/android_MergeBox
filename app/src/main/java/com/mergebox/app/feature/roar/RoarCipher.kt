package com.mergebox.app.feature.roar

/**
 * 兽音译者编解码算法（离线纯 Kotlin 实现）。
 *
 * 与 `https://roar.iiilab.com/` 实测输出逐字完全一致：
 * - 字典由 4 个互不相同的字符 `[d0, d1, d2, d3]` 组成（默认 `"嗷呜啊~"`）；
 * - 头部固定为 `d3 + d1 + d0`，尾部固定为 `d2`，因此解码时可直接从密文首尾自动识别字典；
 * - 明文按 UTF-16 代码单元转 4 位十六进制，每一位叠加位置偏移 `i % 16` 后拆成两个四进制字符。
 */
object RoarCipher {

    const val DEFAULT_DICT = "嗷呜啊~"

    /** 将字符串拆分为 Unicode 码点字符串列表（兼容 emoji 等增补平面字符）。 */
    fun splitCodePoints(text: String): List<String> {
        val result = ArrayList<String>(text.length)
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            result.add(String(Character.toChars(cp)))
            i += Character.charCount(cp)
        }
        return result
    }

    /** 校验字典是否恰好包含 4 个互不相同的字符。 */
    fun isValidDict(dict: String): Boolean {
        val parts = splitCodePoints(dict)
        return parts.size == 4 && parts.toSet().size == 4
    }

    /** 将明文编码为兽语密文。 */
    fun encode(plain: String, dict: String = DEFAULT_DICT): String {
        val d = splitCodePoints(dict)
        require(d.size == 4 && d.toSet().size == 4) { "字典必须是 4 个互不相同的字符" }
        if (plain.isEmpty()) return ""

        val out = StringBuilder(plain.length * 8 + 4)
        out.append(d[3]).append(d[1]).append(d[0])

        var hexIndex = 0
        for (ch in plain) {
            val code = ch.code
            for (shift in 12 downTo 0 step 4) {
                val nibble = (code ushr shift) and 0xF
                val k = (nibble + hexIndex) and 0xF
                out.append(d[k ushr 2]).append(d[k and 0x3])
                hexIndex++
            }
        }
        out.append(d[2])
        return out.toString()
    }

    /** 从密文首尾自动提取字典，若格式不合法则返回 `null`。 */
    fun extractDict(cipher: String): String? {
        val parts = splitCodePoints(cipher.trim())
        if (parts.size < 4) return null
        val d0 = parts[2]
        val d1 = parts[1]
        val d2 = parts[parts.lastIndex]
        val d3 = parts[0]
        if (setOf(d0, d1, d2, d3).size != 4) return null
        return d0 + d1 + d2 + d3
    }

    /** 将兽语密文解码为明文（自动识别密文自带的 4 字符字典）。 */
    fun decode(cipher: String): String {
        val parts = splitCodePoints(cipher.trim())
        if (parts.isEmpty()) return ""
        require(parts.size >= 4) { "密文格式不正确（长度不足）" }

        val d0 = parts[2]
        val d1 = parts[1]
        val d2 = parts[parts.lastIndex]
        val d3 = parts[0]
        val lookup = mapOf(d0 to 0, d1 to 1, d2 to 2, d3 to 3)
        require(lookup.size == 4) { "密文格式不正确（首尾字典字符重复）" }

        val bodyLen = parts.size - 4
        require(bodyLen > 0 && bodyLen % 8 == 0) { "密文格式不正确（内容长度异常）" }

        val out = StringBuilder(bodyLen / 8)
        var hexIndex = 0
        var charValue = 0
        var nibbleInChar = 0

        var p = 3
        val end = parts.lastIndex
        while (p < end) {
            val hi = lookup[parts[p]] ?: throw IllegalArgumentException("密文包含非法字符")
            val lo = lookup[parts[p + 1]] ?: throw IllegalArgumentException("密文包含非法字符")
            val k = (hi shl 2) or lo
            val nibble = (k - (hexIndex and 0xF) + 16) and 0xF
            charValue = (charValue shl 4) or nibble
            nibbleInChar++
            hexIndex++
            if (nibbleInChar == 4) {
                out.append(charValue.toChar())
                charValue = 0
                nibbleInChar = 0
            }
            p += 2
        }
        return out.toString()
    }
}
