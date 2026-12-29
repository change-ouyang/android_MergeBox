package com.mergebox.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 回归：曾把 tag 最后一段当 versionCode（v1.0.1 -> 1），
 * 导致 1.0.0（versionCode 10000）永远检不出 1.0.1。
 * versionCode 必须与 tools/next_version.py 的三段公式一致。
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
    fun parsesContentRangeTotalSize() {
        assertEquals(16771182L, UpdateChecker.parseTotalSize("bytes 0-65535/16771182"))
        assertEquals(2048L, UpdateChecker.parseTotalSize(" bytes 0-0/2048 "))
        assertNull(UpdateChecker.parseTotalSize("bytes 0-100/*"))
        assertNull(UpdateChecker.parseTotalSize(null))
    }
}
