package com.philippgitpush.kawa

import com.philippgitpush.kawa.data.ReportFields
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticRedactionTest {
    @Test
    fun onlyStructuredDetailsSurvive() {
        val failure = IllegalStateException("private message", Exception("private cause"))
        failure.stackTrace = arrayOf(StackTraceElement("Player", "open", "private.kt", 42))
        val details = ReportFields.details(
            "HTTP 403 · private/path?token=private", failure,
            mapOf("query" to "private", "private" to "value", "page" to "1 private", "mainFrame" to "true"),
        ).joinToString("\n")
        assertFalse(details.contains("private"))
        assertTrue(details.contains("HTTP 403"))
        assertTrue(details.contains("mainFrame: true"))
        assertTrue(details.contains("IllegalStateException"))
        assertTrue(details.contains("Player.open:42"))
        assertEquals("other", ReportFields.kind("private"))
        assertEquals("search", ReportFields.kind("search"))
    }

    @Test
    fun optedInProfileRemainsVisibleOnOneLine() {
        assertEquals("Profile: `Renée`", ReportFields.profile("Renée"))
        assertEquals("Profile: `A  B`", ReportFields.profile("A`\nB"))
        assertEquals(null, ReportFields.profile("  "))
    }
}
