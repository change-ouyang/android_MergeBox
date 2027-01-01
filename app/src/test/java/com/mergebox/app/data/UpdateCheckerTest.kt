package com.mergebox.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 回归：曾把 tag 最后一段当 versionCode（v1.0.1 -> 1），
 * 导致 1.0.0（versionCode 10000）永远检不出 1.0.1。
 * 同时锁住断点续传所需的 Content-Range 解析与镜像辅助函数。
 */
class UpdateCheckerTest {

    @Test
    fun versionCodeMatchesThreeSegmentRule() {
        assertEquals(10000, UpdateChecker.versionCodeOf("1.0.0"))
        assertEquals(10099, UpdateChecker.versionCodeOf("v1.0.99"))
        assertEquals(10100, UpdateChecker.versionCodeOf("v1.1.0"))
        assertEquals(19999, UpdateChecker.versionCodeOf("1.99.99"))
        assertEquals(20000, UpdateChecker.versionCodeOf("v2.0.0"))
    }

    @Test
    fun rejectsMalformedVersion() {
        assertNull(UpdateChecker.versionCodeOf("v1.0"))
        assertNull(UpdateChecker.versionCodeOf("abc"))
        assertNull(UpdateChecker.versionCodeOf("1.100.0"))
    }

    @Test
    fun parsesContentRangeTotalAndStart() {
        assertEquals(16893437L, UpdateChecker.parseTotalSize("bytes 0-262143/16893437"))
        assertEquals(0L, UpdateChecker.parseRangeStart("bytes 0-262143/16893437"))
        assertEquals(524288L, UpdateChecker.parseRangeStart("bytes 524288-1048575/16893437"))
        assertNull(UpdateChecker.parseTotalSize("bytes 0-100/*"))
        assertNull(UpdateChecker.parseTotalSize(null))
        assertNull(UpdateChecker.parseRangeStart("invalid"))
    }

    @Test
    fun mirrorHelpersFormatCleanly() {
        assertEquals("GitHub", UpdateChecker.mirrorLabel(""))
        assertEquals("ghproxy.net", UpdateChecker.mirrorLabel("https://ghproxy.net/"))
        assertEquals(
            "https://ghproxy.net/https://github.com/a/b.apk",
            UpdateChecker.buildMirrorUrl("https://ghproxy.net/", "https://github.com/a/b.apk"),
        )
        assertEquals("https://github.com/a/b.apk", UpdateChecker.buildMirrorUrl("", "https://github.com/a/b.apk"))
        assertEquals("--", UpdateChecker.formatSpeed(0))
        assertEquals("250 KB/s", UpdateChecker.formatSpeed(250 * 1024L))
        assertEquals("1.50 MB/s", UpdateChecker.formatSpeed((1.5 * 1024 * 1024).toLong()))
        assertTrue(UpdateChecker.MIRRORS.contains(""))
        assertEquals("https://ghproxy.net/", UpdateChecker.MIRRORS.first())
    }
}
