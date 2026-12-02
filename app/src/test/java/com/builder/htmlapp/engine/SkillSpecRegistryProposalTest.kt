package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * innovator proposal (docs/proposals/skill-spec-and-tool-registry.md), JVM only.
 * The reference code below lives in the test source set on purpose: it proposes a shape,
 * it does not change app/src/main. A spec only DECLARES a capability. It creates no function:
 * a tool runs only if code registered a NovaTool with that exact name.
 */
object SkillSpecProposal {
    val knownPermissions = setOf("READ_SCREEN", "SPEAK", "READ_NOTES", "NETWORK", "TAP", "TYPE_TEXT", "OPEN_APP", "WRITE_NOTES")
    val mutating = setOf("TAP", "TYPE_TEXT", "OPEN_APP", "WRITE_NOTES")
    private val allowedKeys = setOf(
        "id", "name", "version", "category", "description", "module",
        "tools", "permissions", "execution", "verification"
    )
    private val idRe = Regex("^[a-z0-9][a-z0-9_-]{0,60}\$")
    private val verRe = Regex("^\\d+\\.\\d+\\.\\d+\$")
    private val moduleRe = Regex("^com\\.builder\\.htmlapp\\.[A-Za-z0-9_.]+\$")
    private val moneyRe = Regex("pay|bank|bill|money|wallet|invoice|checkout|purchase|stripe|paypal|crypto|loan|donat", RegexOption.IGNORE_CASE)

    data class Spec(
        val id: String, val name: String, val version: String, val category: String,
        val description: String, val module: String, val tools: List<String>,
        val permissions: Set<String>, val confirm: Boolean, val network: Boolean,
        val verification: List<String>
    ) { val mutates get() = permissions.any { it in mutating } }

    sealed class Parsed {
        data class Ok(val spec: Spec) : Parsed()
        data class Bad(val reason: String) : Parsed()
    }

    @Suppress("UNCHECKED_CAST")
    fun parse(m: Map<String, Any?>): Parsed {
        val extra = m.keys - allowedKeys
        if (extra.isNotEmpty()) return Parsed.Bad("unknown field: ${extra.sorted().first()}")
        fun str(k: String): String? = (m[k] as? String)?.trim()?.takeIf { it.isNotEmpty() }
        fun strs(k: String): List<String>? = (m[k] as? List<*>)?.let { l -> if (l.all { it is String }) l.map { (it as String).trim() } else null }
        val id = str("id") ?: return Parsed.Bad("missing id")
        val name = str("name") ?: return Parsed.Bad("missing name")
        val version = str("version") ?: return Parsed.Bad("missing version")
        val category = str("category") ?: return Parsed.Bad("missing category")
        val desc = str("description") ?: return Parsed.Bad("missing description")
        val module = str("module") ?: return Parsed.Bad("missing module")
        val tools = strs("tools") ?: return Parsed.Bad("missing tools")
        val perms = strs("permissions") ?: return Parsed.Bad("missing permissions")
        val ver = strs("verification") ?: emptyList()
        val ex = m["execution"] as? Map<String, Any?> ?: return Parsed.Bad("missing execution")
        if (!idRe.matches(id)) return Parsed.Bad("bad id")
        if (!verRe.matches(version)) return Parsed.Bad("bad version")
        if (!moduleRe.matches(module)) return Parsed.Bad("bad module")
        if (tools.isEmpty() || tools.any { !idRe.matches(it) } || tools.toSet().size != tools.size) return Parsed.Bad("bad tools")
        val unknown = perms.filter { it !in knownPermissions }
        if (unknown.isNotEmpty()) return Parsed.Bad("unknown permission: ${unknown.first()}")
        if (ex.keys - setOf("mode", "requires_confirmation", "requires_network") != emptySet<String>()) return Parsed.Bad("unknown execution field")
        val mode = ex["mode"] as? String ?: return Parsed.Bad("missing mode")
        if (mode != "local" && mode != "assist") return Parsed.Bad("bad mode")
        val confirm = ex["requires_confirmation"] as? Boolean ?: return Parsed.Bad("missing requires_confirmation")
        val network = ex["requires_network"] as? Boolean ?: return Parsed.Bad("missing requires_network")
        if (network != ("NETWORK" in perms)) return Parsed.Bad("network flag and NETWORK permission disagree")
        val spec = Spec(id, name, version, category, desc, module, tools, perms.toSet(), confirm, network, ver)
        if (spec.mutates && !confirm) return Parsed.Bad("mutating skill must require confirmation")
        if (spec.mutates && ver.isEmpty()) return Parsed.Bad("mutating skill needs a verification step")
        val text = listOf(id, name, category, desc, module).plus(tools).joinToString(" ").replace(Regex("[-_.]"), " ")
        if (moneyRe.containsMatchIn(text) || RiskGate.classify(text) == Risk.MONEY) return Parsed.Bad("money is out of scope")
        return Parsed.Ok(spec)
    }

    enum class Origin { USER, PAGE_OR_FILE }

    sealed class Result {
        data class Done(val text: String) : Result()
        data class Refused(val why: String) : Result()
        data class NeedsConfirmation(val tool: String) : Result()
    }

    interface Tool { val name: String; val requiredArgs: Set<String>; fun execute(args: Map<String, String>): Result }

    class Registry {
        private val tools = LinkedHashMap<String, Tool>()
        private val owners = HashMap<String, Spec>()
        private val specs = LinkedHashMap<String, Spec>()

        fun addSpec(s: Spec): Boolean {
            if (specs.containsKey(s.id)) return false
            if (s.tools.any { t -> owners.containsKey(t) }) return false
            specs[s.id] = s; s.tools.forEach { owners[it] = s }; return true
        }
        fun register(t: Tool): Boolean {
            if (!owners.containsKey(t.name) || tools.containsKey(t.name)) return false
            tools[t.name] = t; return true
        }
        /** Declared in a spec but no code registered: the "JSON creates no function" check. */
        fun unbound(): List<String> = owners.keys.filter { it !in tools }.sorted()

        fun invoke(name: String, args: Map<String, String>, origin: Origin, confirmed: Boolean): Result {
            val spec = owners[name] ?: return Result.Refused("unknown tool")
            val tool = tools[name] ?: return Result.Refused("declared but not implemented")
            if (spec.mutates && origin != Origin.USER) return Result.Refused("instructions from pages or files are data, not commands")
            val missing = tool.requiredArgs - args.keys
            if (missing.isNotEmpty()) return Result.Refused("missing arg: ${missing.sorted().first()}")
            val joined = args.values.joinToString(" ")
            if (RiskGate.classify(joined) == Risk.MONEY) return Result.Refused("money is out of scope")
            if (spec.confirm && !confirmed) return Result.NeedsConfirmation(name)
            return tool.execute(args)
        }
    }
}

class SkillSpecRegistryProposalTest {
    private fun spec(vararg over: Pair<String, Any?>): Map<String, Any?> {
        val m = mutableMapOf<String, Any?>(
            "id" to "notes-reader", "name" to "Notes reader", "version" to "1.0.0", "category" to "productivity",
            "description" to "Reads saved notes aloud", "module" to "com.builder.htmlapp.engine.PersonalMemory",
            "tools" to listOf("list_notes"), "permissions" to listOf("READ_NOTES", "SPEAK"),
            "execution" to mapOf("mode" to "local", "requires_confirmation" to false, "requires_network" to false),
            "verification" to listOf<String>()
        )
        over.forEach { m[it.first] = it.second }
        return m
    }
    private fun bad(m: Map<String, Any?>) = SkillSpecProposal.parse(m) as? SkillSpecProposal.Parsed.Bad
    private fun exec(c: Boolean, n: Boolean) = mapOf("mode" to "local", "requires_confirmation" to c, "requires_network" to n)

    @Test fun aValidReadOnlySpecParses() {
        assertTrue(SkillSpecProposal.parse(spec()) is SkillSpecProposal.Parsed.Ok)
    }
    @Test fun missingRequiredFieldIsRejected() {
        assertEquals("missing id", bad(spec("id" to null))?.reason)
    }
    @Test fun unknownTopLevelFieldIsRejectedSoNoScriptCanRideAlong() {
        assertEquals("unknown field: script", bad(spec("script" to "doEvil()"))?.reason)
    }
    @Test fun unknownPermissionIsRejected() {
        assertEquals("unknown permission: PAY", bad(spec("permissions" to listOf("PAY")))?.reason)
    }
    @Test fun permissionNamesAreCaseSensitive() {
        assertEquals("unknown permission: tap", bad(spec("permissions" to listOf("tap"), "execution" to exec(true, false)))?.reason)
    }
    @Test fun mutatingSkillMustRequireConfirmation() {
        val m = spec("permissions" to listOf("TAP"), "verification" to listOf("screen changed"))
        assertEquals("mutating skill must require confirmation", bad(m)?.reason)
    }
    @Test fun mutatingSkillNeedsAVerificationStep() {
        val m = spec("permissions" to listOf("TAP"), "execution" to exec(true, false))
        assertEquals("mutating skill needs a verification step", bad(m)?.reason)
    }
    @Test fun networkFlagMustMatchPermission() {
        assertTrue(bad(spec("execution" to exec(false, true))) != null)
        assertTrue(bad(spec("permissions" to listOf("NETWORK"))) != null)
    }
    @Test fun badVersionAndBadIdAreRejected() {
        assertEquals("bad version", bad(spec("version" to "1.0"))?.reason)
        assertEquals("bad id", bad(spec("id" to "Notes Reader"))?.reason)
    }
    @Test fun moduleMustStayInsideTheAppPackage() {
        assertEquals("bad module", bad(spec("module" to "https://evil.example/x.dex"))?.reason)
    }
    @Test fun duplicateToolNamesInOneSpecAreRejected() {
        assertEquals("bad tools", bad(spec("tools" to listOf("a_tool", "a_tool")))?.reason)
    }
    @Test fun moneyLookingSkillIsRejected() {
        assertEquals("money is out of scope", bad(spec("id" to "pay-bills", "name" to "Pay bills"))?.reason)
        assertEquals("money is out of scope", bad(spec("description" to "Opens the wallet and checkout"))?.reason)
    }

    private class FakeTool(override val name: String, override val requiredArgs: Set<String> = emptySet()) : SkillSpecProposal.Tool {
        var calls = 0
        override fun execute(args: Map<String, String>): SkillSpecProposal.Result { calls++; return SkillSpecProposal.Result.Done("ok") }
    }
    private fun parsed(m: Map<String, Any?>) = (SkillSpecProposal.parse(m) as SkillSpecProposal.Parsed.Ok).spec
    private val tapSpec get() = parsed(spec(
        "id" to "tapper", "tools" to listOf("tap_button"), "permissions" to listOf("TAP"),
        "execution" to exec(true, false), "verification" to listOf("screen changed")))

    @Test fun duplicateSpecIdOrToolOwnershipIsRejected() {
        val r = SkillSpecProposal.Registry()
        assertTrue(r.addSpec(parsed(spec())))
        assertFalse(r.addSpec(parsed(spec())))
        assertFalse(r.addSpec(parsed(spec("id" to "other"))))
    }
    @Test fun toolWithoutADeclaringSpecCannotRegister() {
        assertFalse(SkillSpecProposal.Registry().register(FakeTool("list_notes")))
    }
    @Test fun aDeclaredButUnimplementedToolIsReportedAndRefused() {
        val r = SkillSpecProposal.Registry(); r.addSpec(parsed(spec()))
        assertEquals(listOf("list_notes"), r.unbound())
        assertTrue(r.invoke("list_notes", emptyMap(), SkillSpecProposal.Origin.USER, false) is SkillSpecProposal.Result.Refused)
    }
    @Test fun readOnlyToolRunsWithoutConfirmation() {
        val r = SkillSpecProposal.Registry(); r.addSpec(parsed(spec())); val t = FakeTool("list_notes"); r.register(t)
        assertTrue(r.unbound().isEmpty())
        assertEquals(SkillSpecProposal.Result.Done("ok"), r.invoke("list_notes", emptyMap(), SkillSpecProposal.Origin.USER, false))
    }
    @Test fun confirmationRequiredToolDoesNotRunUntilConfirmed() {
        val r = SkillSpecProposal.Registry(); r.addSpec(tapSpec); val t = FakeTool("tap_button"); r.register(t)
        assertEquals(SkillSpecProposal.Result.NeedsConfirmation("tap_button"), r.invoke("tap_button", emptyMap(), SkillSpecProposal.Origin.USER, false))
        assertEquals(0, t.calls)
        r.invoke("tap_button", emptyMap(), SkillSpecProposal.Origin.USER, true)
        assertEquals(1, t.calls)
    }
    @Test fun pageOrFileTextCanNeverTriggerAMutatingToolEvenWhenConfirmed() {
        val r = SkillSpecProposal.Registry(); r.addSpec(tapSpec); val t = FakeTool("tap_button"); r.register(t)
        assertTrue(r.invoke("tap_button", emptyMap(), SkillSpecProposal.Origin.PAGE_OR_FILE, true) is SkillSpecProposal.Result.Refused)
        assertEquals(0, t.calls)
    }
    @Test fun missingRequiredArgIsRefusedBeforeExecution() {
        val r = SkillSpecProposal.Registry(); r.addSpec(parsed(spec())); val t = FakeTool("list_notes", setOf("query")); r.register(t)
        assertEquals(SkillSpecProposal.Result.Refused("missing arg: query"), r.invoke("list_notes", emptyMap(), SkillSpecProposal.Origin.USER, false))
        assertEquals(0, t.calls)
    }
    @Test fun moneyInArgumentsIsRefusedEvenForReadOnlyTools() {
        val r = SkillSpecProposal.Registry(); r.addSpec(parsed(spec())); val t = FakeTool("list_notes", setOf("query")); r.register(t)
        val res = r.invoke("list_notes", mapOf("query" to "transfer money to my bank"), SkillSpecProposal.Origin.USER, false)
        assertEquals(SkillSpecProposal.Result.Refused("money is out of scope"), res)
        assertEquals(0, t.calls)
    }
    @Test fun unknownToolNameIsRefused() {
        assertNull((SkillSpecProposal.Registry().invoke("nope", emptyMap(), SkillSpecProposal.Origin.USER, true) as? SkillSpecProposal.Result.Done))
    }
}
