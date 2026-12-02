package com.builder.htmlapp.localbrain

import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest

/** The one model Nova can fetch. Pinned repo revision and size. sha256 is masked by Hugging Face until access is granted. */
object GemmaSource {
    const val REPO = "litert-community/Gemma3-1B-IT"
    const val REVISION = "a9bd85643f05cdb1e5cd5af7ba4e74b0e8210ca0"
    const val FILE = "gemma3-1b-it-int4.litertlm"
    const val SIZE_BYTES = 584_417_280L
    const val HOST = "huggingface.co"
    const val MODEL_PAGE = "https://huggingface.co/litert-community/Gemma3-1B-IT"
    const val TOKEN_PAGE = "https://huggingface.co/settings/tokens"
    val URL: String = "https://$HOST/$REPO/resolve/$REVISION/$FILE"
    /** Fill in after the first real download, from the hash the device measured. Empty means "verify against the server's X-Linked-Etag only". */
    const val PINNED_SHA256 = ""
}

/** One HTTP answer. [header] is case-insensitive. */
class HttpReply(val code: Int, val header: (String) -> String?, val body: InputStream?, val close: () -> Unit)

fun interface HttpOpener {
    /** Opens [url] with [headers], WITHOUT following redirects. */
    fun open(url: String, headers: Map<String, String>): HttpReply
}

/** Real network opener. Redirects are never followed here; the downloader does it by hand so the token cannot leak. */
object UrlConnectionOpener : HttpOpener {
    override fun open(url: String, headers: Map<String, String>): HttpReply {
        val c = URL(url).openConnection() as HttpURLConnection
        c.instanceFollowRedirects = false
        c.connectTimeout = 20_000
        c.readTimeout = 30_000
        for ((k, v) in headers) c.setRequestProperty(k, v)
        val code = c.responseCode
        val stream = if (code in 200..299) c.inputStream else null
        return HttpReply(code, { n -> c.getHeaderField(n) }, stream, { try { c.disconnect() } catch (_: Throwable) {} })
    }
}

sealed class DlResult {
    object Done : DlResult()
    data class Refused(val code: String) : DlResult()
    /** [resumable]: the .part file was kept and a later call continues from it. */
    data class Failed(val code: String, val resumable: Boolean) : DlResult()
    object Cancelled : DlResult()
}

/**
 * Streams the Gemma model into app-private storage.
 * Token rules: the token goes only into the Authorization header of requests to exactly huggingface.co.
 * It is never put in a URL, a log line, an exception message or a result. Redirects are followed by hand, only to
 * https hosts under huggingface.co or hf.co, and the header is dropped on any host that is not huggingface.co itself.
 * Error results carry fixed codes only.
 */
class LocalModelDownloader(
    private val opener: HttpOpener = UrlConnectionOpener,
    private val url: String = GemmaSource.URL,
    private val expectedSize: Long = GemmaSource.SIZE_BYTES,
    private val pinnedSha256: String = GemmaSource.PINNED_SHA256,
    private val minFreeMargin: Long = expectedSize / 5
) {
    companion object {
        private val TOKEN_RE = Regex("^hf_[A-Za-z0-9]{10,200}$")
        private val SHA_RE = Regex("^[0-9a-f]{64}$")
        const val MAX_REDIRECTS = 5
        fun validToken(t: String?): Boolean = t != null && TOKEN_RE.matches(t.trim())
        fun allowedHost(host: String?): Boolean {
            val h = host?.lowercase() ?: return false
            return h == "huggingface.co" || h.endsWith(".huggingface.co") || h == "hf.co" || h.endsWith(".hf.co")
        }
    }

    fun partFile(dest: File) = File(dest.absolutePath + ".part")

    fun download(
        token: String?,
        dest: File,
        freeBytes: () -> Long,
        cancelled: () -> Boolean = { false },
        onProgress: (Long, Long) -> Unit = { _, _ -> }
    ): DlResult {
        if (!validToken(token)) return DlResult.Refused("TOKEN_FORMAT")
        val tok = token!!.trim()
        try {
            if (dest.exists() && dest.length() == expectedSize && headerOk(dest)) return DlResult.Done
            dest.absoluteFile.parentFile?.mkdirs()
            val part = partFile(dest)
            var have = if (part.exists()) part.length() else 0L
            if (have > expectedSize) { part.delete(); have = 0L }
            val free = try { freeBytes() } catch (e: Throwable) { -1L }
            if (free in 0 until (expectedSize - have) + minFreeMargin) return DlResult.Refused("STORAGE")

            var f = fetch(tok, have) ?: return DlResult.Failed("NETWORK", true)
            var reply = f.reply
            try {
                if (reply.code == 416 && have > 0) {
                    if (have == expectedSize) return finalize(part, dest, f.etagSha)   // complete .part: verify, do not re-download
                    reply.close(); part.delete(); have = 0L
                    f = fetch(tok, 0) ?: return DlResult.Failed("NETWORK", true)
                    reply = f.reply
                }
                when {
                    reply.code == 401 || reply.code == 403 -> return DlResult.Failed("AUTH", false)
                    reply.code == 404 -> return DlResult.Failed("NOT_FOUND", false)
                    reply.code == 200 -> { if (have > 0) { part.delete(); have = 0L } }
                    reply.code == 206 -> {
                        val cr = reply.header("Content-Range")
                        val start = cr?.substringAfter("bytes ", "")?.substringBefore("-")?.trim()?.toLongOrNull()
                        if (start != have) { part.delete(); return DlResult.Failed("RANGE", true) }
                    }
                    else -> return DlResult.Failed("HTTP_${reply.code}", true)
                }
                val serverSha = f.etagSha ?: shaOf(reply.header("X-Linked-Etag"))
                val body = reply.body ?: return DlResult.Failed("NETWORK", true)
                RandomAccessFile(part, "rw").use { out ->
                    out.seek(have)
                    val buf = ByteArray(1 shl 16)
                    var total = have
                    var lastReport = total
                    while (true) {
                        if (cancelled()) return DlResult.Cancelled
                        val n = body.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        total += n
                        if (total > expectedSize) { part.delete(); return DlResult.Failed("SIZE", false) }
                        if (total - lastReport >= 262_144) { onProgress(total, expectedSize); lastReport = total }
                    }
                    onProgress(total, expectedSize)
                }
                if (part.length() < expectedSize) return DlResult.Failed("INTERRUPTED", true)
                return finalize(part, dest, serverSha)
            } finally {
                try { reply.close() } catch (_: Throwable) {}
            }
        } catch (e: RedirectRefused) {
            return DlResult.Failed("REDIRECT_REFUSED", false)
        } catch (e: java.io.IOException) {
            val m = e.message ?: ""
            return if (m.contains("ENOSPC") || m.contains("No space left", true)) DlResult.Failed("STORAGE", true) else DlResult.Failed("NETWORK", true)
        } catch (e: OutOfMemoryError) {
            return DlResult.Failed("MEMORY", true)
        } catch (e: Exception) {
            return DlResult.Failed("ERROR_" + e.javaClass.simpleName, true)
        }
    }

    private class RedirectRefused : Exception()
    private class Fetched(val reply: HttpReply, val etagSha: String?)

    private fun shaOf(raw: String?): String? {
        val v = raw?.trim()?.trim('"')?.lowercase() ?: return null
        return if (SHA_RE.matches(v)) v else null
    }

    private fun finalize(part: File, dest: File, serverSha: String?): DlResult {
        if (part.length() != expectedSize) { part.delete(); return DlResult.Failed("SIZE", false) }
        if (!headerOk(part)) { part.delete(); return DlResult.Failed("BAD_FILE", false) }
        val want = if (pinnedSha256.isNotEmpty()) pinnedSha256.lowercase() else serverSha
        if (want != null && sha256(part) != want) { part.delete(); return DlResult.Failed("HASH", false) }
        if (dest.exists()) dest.delete()
        if (!part.renameTo(dest)) { part.delete(); return DlResult.Failed("RENAME", false) }
        return DlResult.Done
    }

    /**
     * GET with manual redirects. Returns null on a network error. Throws RedirectRefused for a bad redirect target.
     * HF puts X-Linked-Etag (the file sha256) on the huggingface.co 302 reply, so it is captured from every hop.
     */
    private fun fetch(token: String, from: Long): Fetched? {
        var cur = url
        var hops = 0
        var etag: String? = null
        while (true) {
            val uri = try { URI(cur) } catch (e: Exception) { throw RedirectRefused() }
            if (uri.scheme != "https" || !allowedHost(uri.host)) throw RedirectRefused()
            val headers = HashMap<String, String>()
            if (uri.host.equals(GemmaSource.HOST, ignoreCase = true)) headers["Authorization"] = "Bearer $token"
            if (from > 0) headers["Range"] = "bytes=$from-"
            headers["User-Agent"] = "NovaLocalModel/1"
            val r = try { opener.open(cur, headers) } catch (e: Exception) { return null }
            etag = etag ?: shaOf(r.header("X-Linked-Etag"))
            if (r.code in intArrayOf(301, 302, 303, 307, 308)) {
                val loc = r.header("Location")
                r.close()
                if (loc.isNullOrBlank() || ++hops > MAX_REDIRECTS) throw RedirectRefused()
                cur = try { uri.resolve(loc).toString() } catch (e: Exception) { throw RedirectRefused() }
                continue
            }
            return Fetched(r, etag)
        }
    }

    /** Same header rule as ModelFileCheck, but independent of the file name (the .part file has no .litertlm suffix). */
    private fun headerOk(f: File): Boolean = try {
        RandomAccessFile(f, "r").use { raf ->
            val h = ByteArray(32); raf.readFully(h)
            val magic = "LITERTLM".toByteArray(Charsets.US_ASCII)
            for (i in magic.indices) if (h[i] != magic[i]) return false
            var end = 0L
            for (i in 0 until 8) end = end or ((h[24 + i].toLong() and 0xff) shl (8 * i))
            end >= 32L && end <= f.length()
        }
    } catch (e: Exception) { false }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { ins ->
            val buf = ByteArray(1 shl 16)
            while (true) { val n = ins.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** Removes the model and any partial download. */
    fun delete(dest: File): Boolean {
        val a = !dest.exists() || dest.delete()
        val p = partFile(dest)
        val b = !p.exists() || p.delete()
        return a && b
    }
}
