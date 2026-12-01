package com.builder.htmlapp.engine

/**
 * Text front end for `/memory`: list, add, delete, clear. The owner sees and controls everything.
 * Secrets and money text are refused by PersonalMemory itself. Clearing needs the word "yes".
 */
object MemoryCommand {
    fun handle(arg: String, mem: PersonalMemory): String {
        val a = arg.trim()
        val lower = a.lowercase()
        return when {
            a.isEmpty() || lower == "list" -> mem.viewText()
            lower.startsWith("add ") -> add(mem, PersonalMemory.Kind.PREFERENCE, a.substring(4))
            lower.startsWith("task ") -> add(mem, PersonalMemory.Kind.TASK, a.substring(5))
            lower.startsWith("delete ") -> {
                val id = a.substring(7).trim().removePrefix("#").toIntOrNull()
                if (id == null) "اكتب رقم الإدخال: /memory delete 3"
                else if (mem.delete(id)) "اتمسح #$id" else "مفيش إدخال بالرقم ده"
            }
            lower == "clear yes" -> { mem.clear(); "الذاكرة اتمسحت كلها." }
            lower == "clear" -> "ده بيمسح كل الذاكرة. اكتب: /memory clear yes"
            else -> "/memory [list] | add نص | task نص | delete رقم | clear yes"
        }
    }

    private fun add(mem: PersonalMemory, kind: PersonalMemory.Kind, text: String): String =
        when (val r = mem.add(kind, text)) {
            is PersonalMemory.Add.Ok -> "اتسجل #${r.id}"
            is PersonalMemory.Add.Refused -> "مش هحفظ: " + r.reason
        }
}
