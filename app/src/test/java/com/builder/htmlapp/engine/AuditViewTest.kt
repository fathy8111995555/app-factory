package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AuditViewTest {

    private val lines = listOf(
        """{"ts":1000,"cmd":"open youtube","result":"فتحت youtube"}""",
        """{"ts":3000,"cmd":"pay my bill","result":"مرفوض: نوفا مبتتعاملش مع الفلوس"}""",
        """{"ts":2000,"tool":"tap","args":"x=1","outcome":"DENIED","detail":"blocked by RiskGate"}""",
        "{damaged",
        """{"ts":"x","cmd":"a"}""",
        """{"ts":4000,"cmd":"say \"hi\"\nthere","result":"=SUM(A1)"}"""
    )

    @Test fun parsesBothLogsAndSkipsDamaged() {
        val rows = AuditView.parseLines(lines)
        assertEquals(4, rows.size)
        assertEquals("say \"hi\"\nthere", rows.first { it.ts == 4000L }.title)
        assertEquals("DENIED", rows.first { it.source == AuditView.SRC_TOOL }.outcome)
    }

    @Test fun refusalIsMarked() {
        val r = AuditView.parseLines(lines).first { it.ts == 3000L }
        assertEquals("REFUSED", r.outcome)
    }

    @Test fun selectIsNewestFirstAndFilters() {
        val rows = AuditView.parseLines(lines)
        assertEquals(listOf(4000L, 3000L, 2000L, 1000L), AuditView.select(rows, "", "", 50).map { it.ts })
        assertEquals(listOf(3000L), AuditView.select(rows, "", "refused", 50).map { it.ts })
        assertEquals(listOf(1000L), AuditView.select(rows, "YOUTUBE", "all", 50).map { it.ts })
        assertEquals(2, AuditView.select(rows, "", "", 2).size)
    }

    @Test fun csvEscapesAndNeutralisesFormulas() {
        val csv = AuditView.toCsv(AuditView.parseLines(lines))
        assertTrue(csv.startsWith("time,source,outcome,title,detail\n"))
        assertTrue(csv.contains("\"'=SUM(A1)\""))
        assertTrue(csv.contains("say \"\"hi\"\" there"))
        assertEquals(5, csv.trim().split("\n").size)
    }

    @Test fun trimKeepsNewest() {
        assertEquals(listOf("c", "d"), AuditView.trimmed(listOf("a", "b", "c", "d"), 2))
        assertEquals(3, AuditView.trimmed(listOf("a", "b", "c"), 10).size)
    }

    @Test fun exportIsBounded() {
        val big = (1..5000).map { AuditRow(it.toLong(), "command", "x".repeat(100), "y".repeat(100), "OK") }
        assertTrue(AuditView.toCsv(big).length <= AuditView.MAX_EXPORT_CHARS)
        assertEquals(AuditView.MAX_ROWS, AuditView.select(big, "", "", 100000).size)
    }

    @Test fun timingForRealisticLogSizes() {
        val lines = ArrayList<String>()
        for (i in 1..600) lines.add("{\"ts\":" + (1000 + i) + ",\"cmd\":\"open app " + i + "\",\"result\":\"done " + i + "\"}")
        for (i in 1..200) lines.add("{\"ts\":" + (5000 + i) + ",\"tool\":\"tap\",\"args\":\"x=" + i + "\",\"outcome\":\"OK\",\"detail\":\"ok\"}")
        AuditView.select(AuditView.parseLines(lines), "", "", 200)
        val t0 = System.nanoTime()
        val rows = AuditView.parseLines(lines)
        val sel = AuditView.select(rows, "app", "OK", 200)
        val csv = AuditView.toCsv(sel)
        val ms = (System.nanoTime() - t0) / 1000000.0
        println("AUDIT TIMING lines=" + lines.size + " rows=" + rows.size + " selected=" + sel.size + " csvChars=" + csv.length + " ms=" + ms)
        assertEquals(200, sel.size)
        assertTrue("too slow: " + ms, ms < 500.0)
    }
}
