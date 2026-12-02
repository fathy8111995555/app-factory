package com.builder.htmlapp.localbrain

import java.io.File
import java.io.RandomAccessFile

/**
 * Checks a LiteRT-LM model file before the engine is asked to open it.
 * A .litertlm file starts with the 8 bytes "LITERTLM", three uint32 version numbers,
 * 4 bytes of padding and a uint64 header-end offset (source: LiteRT-LM schema docs).
 * Pure java.io, no Android APIs.
 */
object ModelFileCheck {
    /** Size of gemma3-1b-it-int4.litertlm on Hugging Face, for display only. */
    const val KNOWN_GEMMA3_1B_INT4_BYTES = 584_417_280L
    const val MIN_BYTES = 50L * 1024 * 1024
    const val MAX_BYTES = 4L * 1024 * 1024 * 1024
    private val MAGIC = "LITERTLM".toByteArray(Charsets.US_ASCII)

    data class Result(val ok: Boolean, val reason: String, val sizeBytes: Long = 0L)

    fun check(file: File): Result {
        if (!file.exists()) return Result(false, "model file not found")
        if (!file.isFile) return Result(false, "model path is not a file")
        if (!file.canRead()) return Result(false, "model file is not readable")
        if (!file.name.endsWith(".litertlm")) return Result(false, "model file must end with .litertlm")
        val size = file.length()
        if (size < MIN_BYTES) return Result(false, "model file too small ($size bytes), probably a partial copy", size)
        if (size > MAX_BYTES) return Result(false, "model file too large ($size bytes)", size)
        return try {
            RandomAccessFile(file, "r").use { raf ->
                val head = ByteArray(32)
                raf.readFully(head)
                for (i in MAGIC.indices) {
                    if (head[i] != MAGIC[i]) return Result(false, "not a LiteRT-LM file (bad header)", size)
                }
                var headerEnd = 0L
                for (i in 0 until 8) headerEnd = headerEnd or ((head[24 + i].toLong() and 0xff) shl (8 * i))
                if (headerEnd < 32L || headerEnd > size) {
                    return Result(false, "damaged model file (header offset out of range)", size)
                }
            }
            Result(true, "ok", size)
        } catch (e: Exception) {
            Result(false, "could not read model header: ${e.javaClass.simpleName}", size)
        }
    }
}
