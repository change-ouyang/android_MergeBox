package com.mergebox.app.feature.roar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 校验兽音译者编解码与 `https://roar.iiilab.com/` 实测输出完全一致，
 * 并覆盖自定义字典（含 emoji）、自动识别字典解码及非法输入防护。
 */
class RoarCipherTest {

    @Test
    fun matchesLiveSiteVectors() {
        assertEquals("~呜嗷嗷嗷嗷呜呜啊呜嗷啊", RoarCipher.encode("A"))
        assertEquals("~呜嗷嗷嗷嗷呜呜啊呜嗷呜嗷呜呜啊啊啊呜啊", RoarCipher.encode("AB"))
        assertEquals("~呜嗷呜嗷嗷嗷啊嗷嗷~啊呜~啊~呜呜嗷啊", RoarCipher.encode("你好"))
        assertEquals(
            "~呜嗷呜嗷嗷嗷啊嗷嗷~啊呜~啊~呜呜嗷~嗷呜~啊~嗷呜嗷~嗷啊嗷啊啊~啊",
            RoarCipher.encode("你好世界"),
        )
    }

    @Test
    fun decodesLiveSiteVectors() {
        assertEquals("A", RoarCipher.decode("~呜嗷嗷嗷嗷呜呜啊呜嗷啊"))
        assertEquals("AB", RoarCipher.decode("~呜嗷嗷嗷嗷呜呜啊呜嗷呜嗷呜呜啊啊啊呜啊"))
        assertEquals("你好", RoarCipher.decode("~呜嗷呜嗷嗷嗷啊嗷嗷~啊呜~啊~呜呜嗷啊"))
        assertEquals(
            "你好世界",
            RoarCipher.decode("  ~呜嗷呜嗷嗷嗷啊嗷嗷~啊呜~啊~呜呜嗷~嗷呜~啊~嗷呜嗷~嗷啊嗷啊啊~啊\n"),
        )
    }

    @Test
    fun autoDetectsCustomDictsIncludingEmoji() {
        val sample = "MergeBox 2026 测试 🎉"
        val dicts = listOf("喵呜呼~", "abcd", "🐶🐱🐰🐻")
        for (dict in dicts) {
            assertTrue(RoarCipher.isValidDict(dict))
            val encoded = RoarCipher.encode(sample, dict)
            assertEquals(dict, RoarCipher.extractDict(encoded))
            assertEquals(sample, RoarCipher.decode(encoded))
        }
    }

    @Test
    fun validatesDictAndRejectsInvalidCipher() {
        assertFalse(RoarCipher.isValidDict("嗷嗷啊~"))
        assertFalse(RoarCipher.isValidDict("嗷呜啊"))
        assertFalse(RoarCipher.isValidDict("嗷呜啊~哈"))
        assertNull(RoarCipher.extractDict("嗷呜"))
        assertEquals("", RoarCipher.encode(""))
        assertEquals("", RoarCipher.decode("   "))
    }

    @Test(expected = IllegalArgumentException::class)
    fun throwsOnCorruptedCipherLength() {
        RoarCipher.decode("~呜嗷嗷啊")
    }

    @Test(expected = IllegalArgumentException::class)
    fun throwsOnForeignCharInCipher() {
        RoarCipher.decode("~呜嗷嗷嗷嗷呜呜哈呜嗷啊")
    }
}
