package com.builder.htmlapp.localbrain

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.webkit.JavascriptInterface
import org.json.JSONObject

/**
 * JS bridge, registered later as "NovaLocalModel". Only small JSON strings cross it, never file bytes.
 * The token is saved natively by saveToken() and only read by start(); JS never sees it again.
 */
class NovaLocalModelBridge(private val ctx: Context, private val trusted: () -> Boolean) {
    private val untrusted = "{\"error\":\"UNTRUSTED\"}"

    private val prefs get() = ctx.getSharedPreferences("nova_local_model", Context.MODE_PRIVATE)

    /**
     * Saves the Hugging Face token in app-private storage. It is never returned to JS, never logged, never
     * put in localStorage. Returns {ok, hasToken, error}; the token value is not echoed.
     */
    @JavascriptInterface fun saveToken(token: String?): String {
        if (!trusted()) return untrusted
        if (!LocalModelDownloader.validToken(token)) return JSONObject().put("ok", false).put("hasToken", hasStored()).put("error", "TOKEN_FORMAT").toString()
        prefs.edit().putString("hf", token!!.trim()).apply()
        return JSONObject().put("ok", true).put("hasToken", true).put("error", "").toString()
    }

    /** Removes the saved token. */
    @JavascriptInterface fun clearToken(): String {
        if (!trusted()) return untrusted
        prefs.edit().remove("hf").apply()
        return JSONObject().put("ok", true).put("hasToken", false).put("error", "").toString()
    }

    @JavascriptInterface fun hasToken(): Boolean = trusted() && hasStored()

    private fun hasStored(): Boolean = LocalModelDownloader.validToken(prefs.getString("hf", null))

    /** Starts (or resumes) the download with the saved token. JS passes nothing. */
    @JavascriptInterface fun start(): String {
        if (!trusted()) return untrusted
        val token = prefs.getString("hf", null)
        if (!LocalModelDownloader.validToken(token)) return json("failed", "NO_TOKEN")
        if (LocalModelService.isRunning()) return json("downloading", "")
        LocalModelState.token = token!!.trim()
        LocalModelState.cancel = false
        LocalModelState.state = "downloading"
        LocalModelState.error = ""
        val i = Intent(ctx, LocalModelService::class.java).setAction(LocalModelService.ACTION_START)
        try {
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        } catch (e: Exception) {
            LocalModelState.token = null
            LocalModelState.state = "failed"; LocalModelState.error = "SERVICE_START"
        }
        return status()
    }

    @JavascriptInterface fun cancel(): String { if (!trusted()) return untrusted; LocalModelState.cancel = true; return status() }

    @JavascriptInterface fun delete(): String {
        if (!trusted()) return untrusted
        if (LocalModelService.isRunning()) return json("downloading", "BUSY")
        val ok = LocalModelDownloader().delete(LocalModelState.modelFile(ctx))
        LocalModelState.state = "idle"; LocalModelState.bytes = 0
        return json("idle", if (ok) "" else "DELETE_FAILED")
    }

    /** {state, bytes, total, free, installed, error}. state is one of idle, downloading, done, failed, cancelled. */
    @JavascriptInterface fun status(): String = if (!trusted()) untrusted else json(LocalModelState.state, LocalModelState.error)

    private fun json(state: String, err: String): String {
        val f = LocalModelState.modelFile(ctx)
        val part = LocalModelDownloader().partFile(f)
        val installed = ModelFileCheck.check(f).ok
        val o = JSONObject()
        o.put("state", if (installed && state != "downloading") "done" else state)
        o.put("installed", installed)
        o.put("bytes", if (installed) f.length() else if (LocalModelState.state == "downloading") LocalModelState.bytes else if (part.exists()) part.length() else 0L)
        o.put("total", GemmaSource.SIZE_BYTES)
        o.put("free", LocalModelState.freeBytes(ctx))
        o.put("error", err)
        o.put("hasToken", hasStored())
        return o.toString()
    }
}
