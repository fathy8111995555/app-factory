package com.fathyoman.appfactory

import com.builder.htmlapp.engine.*
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import org.junit.Assert.*
import org.junit.Test

class ModelDownloaderTest {
    private val data = "hello".toByteArray(Charsets.UTF_8)
    private val h = "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824"
    private fun dest(): File = File(File.createTempFile("nova-dl", ".d").also { it.delete() }.absolutePath + "/m.gguf")
    private val url = LlamaSource.URL

    @Test fun refusesWithoutTap() {
        val r = ModelDownloader.download(false, dest(), { ByteArrayInputStream(data) }, { 1L shl 40 }, url, 5L, h)
        assertTrue(r is ModelDownloader.Result.Refused)
    }

    @Test fun refusesOtherHosts() {
        val r = ModelDownloader.download(true, dest(), { ByteArrayInputStream(data) }, { 1L shl 40 }, "https://evil.example/x.gguf", 5L, h)
        assertTrue(r is ModelDownloader.Result.Refused)
        assertTrue(ModelDownloader.download(true, dest(), { ByteArrayInputStream(data) }, { 1L shl 40 }, "http://huggingface.co/x", 5L, h) is ModelDownloader.Result.Refused)
    }

    @Test fun refusesWhenNotEnoughSpace() {
        assertTrue(ModelDownloader.download(true, dest(), { ByteArrayInputStream(data) }, { 5L }, url, 5L, h) is ModelDownloader.Result.Refused)
    }

    @Test fun goodDownloadIsVerifiedAndSaved() {
        val d = dest(); var last = 0L
        val r = ModelDownloader.download(true, d, { ByteArrayInputStream(data) }, { 1L shl 40 }, url, 5L, h, { last = it })
        assertTrue(r is ModelDownloader.Result.Done); assertTrue(d.isFile); assertEquals(5L, last)
        assertFalse(File(d.absolutePath + ".part").exists())
        assertTrue(LlamaModel.verify(d, 5L, h))
    }

    @Test fun hashMismatchDeletesAndNeverInstalls() {
        val d = dest()
        val r = ModelDownloader.download(true, d, { ByteArrayInputStream("HELLO".toByteArray()) }, { 1L shl 40 }, url, 5L, h)
        assertTrue(r is ModelDownloader.Result.Failed); assertFalse(d.exists()); assertFalse(File(d.absolutePath + ".part").exists())
    }

    @Test fun tooBigAndCancelAndIoErrorLeaveNothing() {
        val d = dest()
        assertTrue(ModelDownloader.download(true, d, { ByteArrayInputStream(ByteArray(50)) }, { 1L shl 40 }, url, 5L, h) is ModelDownloader.Result.Failed)
        assertTrue(ModelDownloader.download(true, d, { ByteArrayInputStream(data) }, { 1L shl 40 }, url, 5L, h, {}, { true }) is ModelDownloader.Result.Failed)
        val bad = object : InputStream() { override fun read(): Int = throw IOException("x") }
        assertTrue(ModelDownloader.download(true, d, { bad }, { 1L shl 40 }, url, 5L, h) is ModelDownloader.Result.Failed)
        assertFalse(d.exists()); assertFalse(File(d.absolutePath + ".part").exists())
    }

    @Test fun readyToLoadRejectsUnverifiedFile() {
        val f = File.createTempFile("nova-fake", ".gguf"); f.writeText("not a model")
        assertFalse(ModelDownloader.readyToLoad(f)); f.delete()
    }

    @Test fun llamaFirstFallsBackOnFailureOrBlank() {
        val ok = object : ModelClient { override fun decide(system: String, user: String) = "ollama" }
        val boom = object : ModelClient { override fun decide(system: String, user: String): String = throw IllegalStateException("x") }
        val blank = object : ModelClient { override fun decide(system: String, user: String) = "  " }
        val good = object : ModelClient { override fun decide(system: String, user: String) = "llama" }
        assertEquals("ollama", LlamaFirstClient(boom, ok).decide("s", "u"))
        assertEquals("ollama", LlamaFirstClient(blank, ok).decide("s", "u"))
        assertEquals("llama", LlamaFirstClient(good, ok).decide("s", "u"))
    }

    @Test fun moneyActionProposedByLlamaIsStillRefusedByTheGate() {
        val a = Action("tap", 3, "pay the bank invoice", "pay")
        assertEquals(ApprovalGate.Decision.REFUSE, ApprovalGate.decide("tidy notes", a))
    }

    @Test fun routerStillUsesOllamaWhenNoLlama() {
        val c = ModelRouter.clientFor("open settings", ModelSettings.fromValues(null, null, null, null), null, null)
        assertNotNull(c)
    }

    @Test fun routerWrapsLlamaWhenGiven() {
        val llama = object : ModelClient { override fun decide(system: String, user: String) = "from-llama" }
        val c = ModelRouter.clientFor("open settings", ModelSettings.fromValues(null, null, null, null), null, null, null, llama)
        assertEquals("from-llama", c.decide("s", "u"))
    }
}
