package com.builder.htmlapp.localbrain

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest

class LocalModelDownloaderTest {
    private val TOKEN = "hf_abcdefghijklmnopqrstuvwxyz0123"
    private val SIZE = 4096L

    private fun model(): ByteArray {
        val b = ByteArray(SIZE.toInt()) { (it % 251).toByte() }
        "LITERTLM".toByteArray().copyInto(b)
        for (i in 24 until 32) b[i] = 0
        b[24] = 64
        return b
    }
    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun tmp(): File = File.createTempFile("dlt", "").let { it.delete(); File(it.parentFile, it.name + "/gemma.litertlm") }

    class Call(val url: String, val headers: Map<String, String>)

    private fun opener(data: ByteArray, calls: MutableList<Call>, sha: String? = null, cut: Int = -1, rangeOk: Boolean = true) = HttpOpener { url, h ->
        calls.add(Call(url, h))
        when {
            url.startsWith("https://huggingface.co/") ->
                HttpReply(302, { n -> when (n) { "Location" -> "https://cdn-lfs.hf.co/signed?x=1"; "X-Linked-Etag" -> sha?.let { "\"$it\"" }; else -> null } }, null, {})
            url.startsWith("https://cdn-lfs.hf.co/") -> {
                val range = h["Range"]?.substringAfter("bytes=")?.substringBefore("-")?.toInt() ?: 0
                var slice = data.copyOfRange(range, data.size)
                if (cut >= 0) slice = slice.copyOf(cut)
                val code = if (range > 0 && rangeOk) 206 else 200
                if (code == 200) slice = data.let { if (cut >= 0) it.copyOf(cut) else it }
                HttpReply(code, { n ->
                    when (n) { "Content-Range" -> "bytes $range-${data.size - 1}/${data.size}"; else -> null }
                }, ByteArrayInputStream(slice), {})
            }
            else -> HttpReply(404, { null }, null, {})
        }
    }
    private fun dl(o: HttpOpener, pinned: String = "") =
        LocalModelDownloader(o, "https://huggingface.co/x/resolve/r/f.litertlm", SIZE, pinned, 100)

    @Test fun tokenGoesOnlyToHuggingFaceHost() {
        val calls = mutableListOf<Call>(); val d = model()
        val r = dl(opener(d, calls, sha(d))).download(TOKEN, tmp(), { 1L shl 30 })
        assertEquals(DlResult.Done, r)
        assertEquals("Bearer $TOKEN", calls[0].headers["Authorization"])
        assertNull(calls[1].headers["Authorization"])
        assertTrue(calls[1].url.startsWith("https://cdn-lfs.hf.co/"))
    }
    @Test fun badTokenFormatRefusedWithoutNetwork() {
        val calls = mutableListOf<Call>()
        assertEquals(DlResult.Refused("TOKEN_FORMAT"), dl(opener(model(), calls)).download("not a token", tmp(), { 1L shl 30 }))
        assertEquals(DlResult.Refused("TOKEN_FORMAT"), dl(opener(model(), calls)).download(null, tmp(), { 1L shl 30 }))
        assertTrue(calls.isEmpty())
    }
    @Test fun storageRefused() {
        val calls = mutableListOf<Call>()
        assertEquals(DlResult.Refused("STORAGE"), dl(opener(model(), calls)).download(TOKEN, tmp(), { 1000L }))
        assertTrue(calls.isEmpty())
    }
    @Test fun redirectToForeignHostIsRefused() {
        val o = HttpOpener { _, _ -> HttpReply(302, { n -> if (n == "Location") "https://evil.example.com/a" else null }, null, {}) }
        val r = dl(o).download(TOKEN, tmp(), { 1L shl 30 })
        assertEquals(DlResult.Failed("REDIRECT_REFUSED", false), r)
    }
    @Test fun redirectToHttpIsRefused() {
        val o = HttpOpener { _, _ -> HttpReply(302, { n -> if (n == "Location") "http://cdn-lfs.hf.co/a" else null }, null, {}) }
        assertEquals(DlResult.Failed("REDIRECT_REFUSED", false), dl(o).download(TOKEN, tmp(), { 1L shl 30 }))
    }
    @Test fun lookalikeHostsRejected() {
        assertFalse(LocalModelDownloader.allowedHost("evilhuggingface.co"))
        assertFalse(LocalModelDownloader.allowedHost("huggingface.co.evil.com"))
        assertTrue(LocalModelDownloader.allowedHost("cdn-lfs.hf.co"))
        assertFalse(LocalModelDownloader.allowedHost(null))
    }
    @Test fun interruptedKeepsPartAndResumes() {
        val calls = mutableListOf<Call>(); val d = model(); val dest = tmp()
        val dl1 = dl(opener(d, calls, sha(d), cut = 1000))
        val r1 = dl1.download(TOKEN, dest, { 1L shl 30 })
        assertEquals(DlResult.Failed("INTERRUPTED", true), r1)
        assertEquals(1000L, dl1.partFile(dest).length())
        calls.clear()
        val r2 = dl(opener(d, calls, sha(d))).download(TOKEN, dest, { 1L shl 30 })
        assertEquals(DlResult.Done, r2)
        assertEquals("bytes=1000-", calls[0].headers["Range"])
        assertEquals(sha(d), sha(dest.readBytes()))
        assertFalse(File(dest.path + ".part").exists())
    }
    @Test fun serverIgnoresRangeRestartsFromZero() {
        val calls = mutableListOf<Call>(); val d = model(); val dest = tmp()
        dl(opener(d, calls, sha(d), cut = 1000)).download(TOKEN, dest, { 1L shl 30 })
        val r = dl(opener(d, calls, sha(d), rangeOk = false)).download(TOKEN, dest, { 1L shl 30 })
        assertEquals(DlResult.Done, r)
        assertEquals(sha(d), sha(dest.readBytes()))
    }
    @Test fun hashMismatchDeletesPart() {
        val calls = mutableListOf<Call>(); val dest = tmp(); val d = model()
        val r = dl(opener(d, calls, "0".repeat(64))).download(TOKEN, dest, { 1L shl 30 })
        assertEquals(DlResult.Failed("HASH", false), r)
        assertFalse(dest.exists()); assertFalse(File(dest.path + ".part").exists())
    }
    @Test fun badHeaderDeletesPart() {
        val calls = mutableListOf<Call>(); val dest = tmp(); val d = ByteArray(SIZE.toInt())
        val r = dl(opener(d, calls)).download(TOKEN, dest, { 1L shl 30 })
        assertEquals(DlResult.Failed("BAD_FILE", false), r)
        assertFalse(File(dest.path + ".part").exists())
    }
    @Test fun authFailureIsReported() {
        val o = HttpOpener { _, _ -> HttpReply(401, { null }, null, {}) }
        assertEquals(DlResult.Failed("AUTH", false), dl(o).download(TOKEN, tmp(), { 1L shl 30 }))
    }
    @Test fun cancelKeepsPart() {
        val calls = mutableListOf<Call>(); val d = model(); val dest = tmp()
        val r = dl(opener(d, calls)).download(TOKEN, dest, { 1L shl 30 }, cancelled = { true })
        assertEquals(DlResult.Cancelled, r)
    }
    @Test fun deleteRemovesBoth() {
        val dest = tmp(); val dlr = dl(opener(model(), mutableListOf()))
        dest.parentFile!!.mkdirs(); dest.writeText("x"); dlr.partFile(dest).writeText("y")
        assertTrue(dlr.delete(dest)); assertFalse(dest.exists()); assertFalse(dlr.partFile(dest).exists())
    }
    @Test fun resultsNeverContainToken() {
        val o = HttpOpener { _, _ -> throw RuntimeException("boom $TOKEN") }
        val r = dl(o).download(TOKEN, tmp(), { 1L shl 30 })
        assertFalse(r.toString().contains(TOKEN))
    }

    @Test fun hashComesFromRedirectReplyAndCatchesCorruptMiddle() {
        val calls = mutableListOf<Call>(); val d = model(); val bad = d.copyOf(); bad[2000] = 99
        val r = dl(opener(bad, calls, sha(d))).download(TOKEN, tmp(), { 1L shl 30 })
        assertEquals(DlResult.Failed("HASH", false), r)
    }
    @Test fun completePartIsVerifiedAndRenamedNotRedownloaded() {
        val calls = mutableListOf<Call>(); val d = model(); val dest = tmp()
        dest.parentFile!!.mkdirs(); File(dest.path + ".part").writeBytes(d)
        val o = HttpOpener { url, h ->
            calls.add(Call(url, h))
            if (url.startsWith("https://huggingface.co/")) HttpReply(302, { n -> when (n) { "Location" -> "https://cdn-lfs.hf.co/s"; "X-Linked-Etag" -> "\"" + sha(d) + "\""; else -> null } }, null, {})
            else HttpReply(416, { null }, null, {})
        }
        assertEquals(DlResult.Done, dl(o).download(TOKEN, dest, { 1L shl 30 }))
        assertEquals(sha(d), sha(dest.readBytes()))
    }
    @Test fun completePartWithWrongHashIsDeleted() {
        val d = model(); val dest = tmp()
        dest.parentFile!!.mkdirs(); File(dest.path + ".part").writeBytes(d)
        val o = HttpOpener { url, _ ->
            if (url.startsWith("https://huggingface.co/")) HttpReply(302, { n -> when (n) { "Location" -> "https://cdn-lfs.hf.co/s"; "X-Linked-Etag" -> "\"" + "1".repeat(64) + "\""; else -> null } }, null, {})
            else HttpReply(416, { null }, null, {})
        }
        assertEquals(DlResult.Failed("HASH", false), dl(o).download(TOKEN, dest, { 1L shl 30 }))
        assertFalse(File(dest.path + ".part").exists())
    }
    @Test fun oversizedStreamStopsMidway() {
        val big = ByteArray((SIZE * 3).toInt()); model().copyInto(big)
        val o = HttpOpener { url, _ ->
            if (url.startsWith("https://huggingface.co/")) HttpReply(302, { n -> if (n == "Location") "https://cdn-lfs.hf.co/s" else null }, null, {})
            else HttpReply(200, { null }, ByteArrayInputStream(big), {})
        }
        val dest = tmp()
        assertEquals(DlResult.Failed("SIZE", false), dl(o).download(TOKEN, dest, { 1L shl 30 }))
        assertFalse(File(dest.path + ".part").exists())
    }
    @Test fun noSpaceMapsToStorage() {
        val d = model()
        val o = HttpOpener { url, _ ->
            if (url.startsWith("https://huggingface.co/")) HttpReply(302, { n -> if (n == "Location") "https://cdn-lfs.hf.co/s" else null }, null, {})
            else HttpReply(200, { null }, object : java.io.InputStream() { override fun read(): Int = throw java.io.IOException("write failed: ENOSPC (No space left on device)") }, {})
        }
        assertEquals(DlResult.Failed("STORAGE", true), dl(o).download(TOKEN, tmp(), { 1L shl 30 }))
    }
}
