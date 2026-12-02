package com.fathyoman.appfactory

import com.builder.htmlapp.engine.*
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class ToolLoopTest {
    private class Script(vararg val replies: String) : ModelClient {
        var i = 0
        val seen = ArrayList<String>()
        override fun decide(system: String, user: String): String { seen.add(user); return replies[minOf(i++, replies.size - 1)] }
    }
    private class Gated(val risk: Risk) : ToolSkill {
        override val id = "act"; override val description = "x"; var ran = 0
        override fun risk(args: Map<String, String>) = risk
        override fun execute(args: Map<String, String>): Pair<Boolean, String> { ran++; return true to "done" }
    }

    @Test fun safeToolRunsThenFinal() {
        val log = ActionLog(null)
        val m = Script("""{"tool":"time","args":{}}""", """{"final":"الساعة كذا"}""")
        val r = ToolLoop(m, listOf(ClockTool { "12:00" }), { false }, log).run("الوقت كام")
        assertEquals("الساعة كذا", r)
        assertEquals(ActionLog.Outcome.OK, log.last(1)[0].outcome)
        assertTrue(m.seen[1].contains("12:00"))
    }

    @Test fun deniedSendDoesNotRun() {
        val g = Gated(Risk.SEND); val log = ActionLog(null)
        val m = Script("""{"tool":"act","args":{"to":"x"}}""", """{"final":"تمام"}""")
        ToolLoop(m, listOf(g), { false }, log).run("اعمل حاجة")
        assertEquals(0, g.ran)
        assertEquals(ActionLog.Outcome.DENIED, log.last(1)[0].outcome)
    }

    @Test fun approvedSendRuns() {
        val g = Gated(Risk.SEND); val log = ActionLog(null)
        val m = Script("""{"tool":"act","args":{}}""", """{"final":"ok"}""")
        ToolLoop(m, listOf(g), { true }, log).run("اعمل حاجة")
        assertEquals(1, g.ran)
    }

    @Test fun moneyIsRefusedEvenIfApproverSaysYes() {
        val g = Gated(Risk.MONEY); val log = ActionLog(null)
        val m = Script("""{"tool":"act","args":{}}""")
        val r = ToolLoop(m, listOf(g), { true }, log).run("اعمل حاجة")
        assertEquals(RiskGate.MONEY_REFUSAL, r); assertEquals(0, g.ran)
        assertEquals(ActionLog.Outcome.REFUSED, log.last(1)[0].outcome)
    }

    @Test fun moneyWordsInModelArgsAreRefused() {
        val g = Gated(Risk.SAFE); val log = ActionLog(null)
        val m = Script("""{"tool":"act","args":{"q":"checkout now"}}""")
        assertEquals(RiskGate.MONEY_REFUSAL, ToolLoop(m, listOf(g), { true }, log).run("افتح حاجة"))
        assertEquals(0, g.ran)
    }

    @Test fun moneyTaskRefusedBeforeModelCall() {
        val m = Script("""{"final":"x"}""")
        assertEquals(RiskGate.MONEY_REFUSAL, ToolLoop(m, emptyList(), { true }, ActionLog(null)).run("حول فلوس"))
        assertEquals(0, m.i)
    }

    @Test fun unknownToolAndStepLimit() {
        val log = ActionLog(null)
        val m = Script("""{"tool":"nope","args":{}}""")
        val r = ToolLoop(m, emptyList(), { true }, log, 3).run("حاجة")
        assertTrue(r.contains("3"))
        assertEquals(3, log.size()); assertEquals(ActionLog.Outcome.UNKNOWN_TOOL, log.last(1)[0].outcome)
    }

    @Test fun garbageModelReplyStops() {
        assertTrue(ToolLoop(Script("مش json"), emptyList(), { true }, ActionLog(null)).run("حاجة").contains("مش مفهوم"))
    }

    @Test fun webFetchHttpsOnlyAndStripsScripts() {
        val t = WebFetchTool { "<html><script>evil()</script><p>مرحبا   بيك</p></html>" }
        assertFalse(t.execute(mapOf("url" to "http://x.com")).first)
        assertEquals("مرحبا بيك", t.execute(mapOf("url" to "https://x.com")).second)
    }

    @Test fun logPersistsAndCaps() {
        val f = File.createTempFile("nova-act", ".jsonl"); f.delete()
        val a = ActionLog(f, 5)
        for (i in 1..8) a.record("t$i", "a", ActionLog.Outcome.OK, "d")
        assertEquals(5, a.size())
        val b = ActionLog(f, 5)
        assertEquals("t8", b.last(1)[0].tool)
        assertEquals("سجل الأدوات اتمسح", ActionLog.handle("clear yes", b))
        assertEquals("سجل الأدوات فاضي", ActionLog.handle("", b)); f.delete()
    }

    @Test fun logCutsLongText() {
        val a = ActionLog(null); a.record("t", "x".repeat(900), ActionLog.Outcome.OK, "y".repeat(900))
        assertEquals(200, a.last(1)[0].args.length); assertEquals(200, a.last(1)[0].detail.length)
    }
}
