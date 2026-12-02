package com.builder.htmlapp.localbrain

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** The only seam to the native runtime. Tests use a fake; the app uses [LiteRtLmEngine]. */
interface LlmEngine {
    fun load(modelPath: String, cacheDir: String?, maxTokens: Int?)
    /** Blocking. Calls [onChunk] for each streamed piece. Returns the full reply. */
    fun generate(system: String?, prompt: String, timeoutMs: Long, onChunk: (String) -> Unit): String
    fun close()
}

/** LiteRT-LM 0.8.0 (Kotlin API): Engine, Conversation, MessageCallback. CPU backend only. */
class LiteRtLmEngine : LlmEngine {
    @Volatile private var engine: Engine? = null

    override fun load(modelPath: String, cacheDir: String?, maxTokens: Int?) {
        val e = Engine(EngineConfig(modelPath = modelPath, backend = Backend.CPU, maxNumTokens = maxTokens, cacheDir = cacheDir))
        try {
            e.initialize()
        } catch (t: Throwable) {
            try { e.close() } catch (_: Throwable) {}
            throw t
        }
        engine = e
    }

    override fun generate(system: String?, prompt: String, timeoutMs: Long, onChunk: (String) -> Unit): String {
        val e = engine ?: throw IllegalStateException("engine not loaded")
        val cfg = if (system.isNullOrBlank()) ConversationConfig() else ConversationConfig(systemMessage = Message.of(system))
        val conv = e.createConversation(cfg)
        try {
            val sb = StringBuilder()
            val latch = CountDownLatch(1)
            var failure: Throwable? = null
            conv.sendMessageAsync(Message.of(prompt), object : MessageCallback {
                override fun onMessage(message: Message) {
                    val piece = message.contents.filterIsInstance<Content.Text>().joinToString("") { it.text }
                    if (piece.isNotEmpty()) {
                        synchronized(sb) { sb.append(piece) }
                        onChunk(piece)
                    }
                }
                override fun onDone() { latch.countDown() }
                override fun onError(throwable: Throwable) { failure = throwable; latch.countDown() }
            })
            if (!latch.await(timeoutMs, TimeUnit.MILLISECONDS)) {
                try { conv.cancelProcess() } catch (_: Throwable) {}
                throw TimeoutException("generation timed out after $timeoutMs ms")
            }
            failure?.let { throw it }
            return synchronized(sb) { sb.toString() }
        } finally {
            try { conv.close() } catch (_: Throwable) {}
        }
    }

    override fun close() {
        val e = engine
        engine = null
        try { e?.close() } catch (_: Throwable) {}
    }
}
