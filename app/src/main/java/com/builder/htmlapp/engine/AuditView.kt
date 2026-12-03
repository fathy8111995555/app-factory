package com.builder.htmlapp.engine

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Pure logic for the audit log screen: read the two JSONL logs, merge them, filter them and
 * turn them into text or CSV for export. No Android classes, so it is unit-tested on the JVM.
 *
 * nova-audit.jsonl   : {"ts":..,"cmd":"..","result":".."}            (every chat command)
 * nova-actions.jsonl : {"ts":..,"tool":"..","args":"..","outcome":"..","detail":".."}  (agent tool steps)
 */
data class AuditRow(val ts: Long, val source: String, val title: String, val detail: String, val outcome: String)

object AuditView {

    const val SRC_CMD = "command"
    const val SRC_TOOL = "tool"
    const val MAX_ROWS = 500
    const val MAX_EXPORT_CHARS = 200000

    /** Reads one flat JSON object (string and number values only). Returns null for a damaged line. */
    fun parseFlat(line: String): Map<String, String>? {
        val s = line.trim()
        if (s.length < 2 || s[0] != '{' || s[s.length - 1] != '}') return null
        val out = HashMap<String, String>()
        var i = 1
        val n = s.length - 1
        fun skipWs() { while (i < n && s[i].isWhitespace()) i++ }
        fun readString(): String? {
            if (i >= n || s[i] != '"') return null
            i++
            val sb = StringBuilder()
            while (i < n) {
                val c = s[i]
                if (c == '\\') {
                    if (i + 1 >= n) return null
                    val e = s[i + 1]
                    when (e) {
                        'n' -> sb.append('\n'); 't' -> sb.append('\t'); 'r' -> sb.append('\r')
                        'b' -> sb.append('\b'); 'f' -> sb.append('\u000C')
                        '"' -> sb.append('"'); '\\' -> sb.append('\\'); '/' -> sb.append('/')
                        'u' -> {
                            if (i + 5 >= n) return null
                            val hex = s.substring(i + 2, i + 6)
                            val cp = hex.toIntOrNull(16) ?: return null
                            sb.append(cp.toChar())
                            i += 4
                        }
                        else -> return null
                    }
                    i += 2
                } else if (c == '"') {
                    i++
                    return sb.toString()
                } else { sb.append(c); i++ }
            }
            return null
        }
        skipWs()
        if (i >= n) return out
        while (i < n) {
            skipWs()
            val k = readString() ?: return null
            skipWs()
            if (i >= n || s[i] != ':') return null
            i++
            skipWs()
            val v: String
            if (i < n && s[i] == '"') {
                v = readString() ?: return null
            } else {
                val st = i
                while (i < n && s[i] != ',') i++
                v = s.substring(st, i).trim()
            }
            out[k] = v
            skipWs()
            if (i < n && s[i] == ',') i++
        }
        return out
    }

    fun parseLines(lines: List<String>): List<AuditRow> {
        val rows = ArrayList<AuditRow>()
        for (l in lines) {
            val m = parseFlat(l) ?: continue
            val ts = m["ts"]?.toLongOrNull() ?: continue
            if (m.containsKey("cmd")) {
                val result = m["result"] ?: ""
                val outcome = if (result.startsWith("مرفوض")) "REFUSED" else "OK"
                rows.add(AuditRow(ts, SRC_CMD, m["cmd"] ?: "", result, outcome))
            } else if (m.containsKey("tool")) {
                rows.add(AuditRow(ts, SRC_TOOL, (m["tool"] ?: "") + " " + (m["args"] ?: ""), m["detail"] ?: "", m["outcome"] ?: "UNKNOWN"))
            }
        }
        return rows
    }

    /** Newest first, at most `limit` rows after filtering. */
    fun select(rows: List<AuditRow>, text: String, outcome: String, limit: Int): List<AuditRow> {
        val q = text.trim().lowercase()
        val o = outcome.trim().uppercase()
        val lim = limit.coerceIn(1, MAX_ROWS)
        return rows.asSequence()
            .filter { o.isEmpty() || o == "ALL" || it.outcome.uppercase() == o }
            .filter { q.isEmpty() || (it.title + " " + it.detail).lowercase().contains(q) }
            .sortedByDescending { it.ts }
            .take(lim)
            .toList()
    }

    fun time(ts: Long): String = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(ts))

    private fun csvCell(raw: String): String {
        var v = raw.replace("\r", " ").replace("\n", " ")
        // spreadsheets run a cell that starts with = + - @ as a formula
        if (v.isNotEmpty() && (v[0] == '=' || v[0] == '+' || v[0] == '-' || v[0] == '@')) v = "'" + v
        return "\"" + v.replace("\"", "\"\"") + "\""
    }

    fun toCsv(rows: List<AuditRow>): String {
        val sb = StringBuilder("time,source,outcome,title,detail\n")
        for (r in rows) {
            sb.append(csvCell(time(r.ts))).append(',').append(csvCell(r.source)).append(',').append(csvCell(r.outcome))
                .append(',').append(csvCell(r.title)).append(',').append(csvCell(r.detail)).append('\n')
            if (sb.length > MAX_EXPORT_CHARS) break
        }
        return if (sb.length > MAX_EXPORT_CHARS) sb.substring(0, MAX_EXPORT_CHARS) else sb.toString()
    }

    fun toText(rows: List<AuditRow>): String {
        if (rows.isEmpty()) return "السجل فاضي"
        return rows.joinToString("\n") { time(it.ts) + "  " + it.outcome + "  " + it.title + (if (it.detail.isNotEmpty()) "  ->  " + it.detail else "") }
    }

    /** Keeps the newest `keep` lines when the file grew past `keep`. */
    fun trimmed(lines: List<String>, keep: Int): List<String> = if (lines.size <= keep) lines else lines.takeLast(keep)
}
