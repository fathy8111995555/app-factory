package com.builder.htmlapp.localbrain

/** Memory numbers read from the running process. Real values only; never estimated. */
data class MemorySnapshot(val pssKb: Long, val javaHeapUsedKb: Long, val nativeHeapKb: Long)

fun interface MemoryProbe { fun snapshot(): MemorySnapshot }

data class LoadMetrics(val loadMs: Long, val before: MemorySnapshot?, val after: MemorySnapshot?)

/**
 * Timings of one reply. Token counts are not exposed by the runtime API, so only
 * characters are counted. [charsPerSec] is a measured character rate, not tokens/sec.
 */
data class ReplyMetrics(
    val firstChunkMs: Long,
    val totalMs: Long,
    val chunks: Int,
    val chars: Int,
    val memory: MemorySnapshot?
) {
    val charsPerSec: Double? get() = if (totalMs > 0) chars * 1000.0 / totalMs else null
}

/** Bounded in-memory log of what happened, for the developer screen and tests. */
class BrainLog(private val max: Int = 200, private val sink: (String) -> Unit = {}) {
    private val lines = ArrayList<String>()
    @Synchronized fun add(line: String) {
        if (lines.size >= max) lines.removeAt(0)
        lines.add(line)
        try { sink(line) } catch (_: Throwable) {}
    }
    @Synchronized fun all(): List<String> = lines.toList()
    @Synchronized fun clear() { lines.clear() }
}
