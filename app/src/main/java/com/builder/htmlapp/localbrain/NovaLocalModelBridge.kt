package com.builder.htmlapp.localbrain

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.webkit.JavascriptInterface
import org.json.JSONObject

/**
 * JS bridge, registered later as "NovaLocalModel". Only small JSON strings cross it, never file bytes.
 * start(token) keeps the token in memory for the running download only.
 */
class NovaLocalModelBridge(private val ctx: Context) {
    @JavascriptInterface fun start(token: String?): String {
        if (!LocalModelDownloader.validToken(token)) return json("failed", "TOKEN_FORMAT")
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

    @JavascriptInterface fun cancel(): String { LocalModelState.cancel = true; return status() }

    @JavascriptInterface fun delete(): String {
        if (LocalModelService.isRunning()) return json("downloading", "BUSY")
        val ok = LocalModelDownloader().delete(LocalModelState.modelFile(ctx))
        LocalModelState.state = "idle"; LocalModelState.bytes = 0
        return json("idle", if (ok) "" else "DELETE_FAILED")
    }

    /** {state, bytes, total, free, installed, error}. state is one of idle, downloading, done, failed, cancelled. */
    @JavascriptInterface fun status(): String = json(LocalModelState.state, LocalModelState.error)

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
        return o.toString()
    }
}
