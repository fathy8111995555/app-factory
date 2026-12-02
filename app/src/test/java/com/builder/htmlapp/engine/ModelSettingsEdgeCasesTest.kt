package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** innovator: ModelSettings.fromValues edge cases for what users type into the settings screen (JVM only). */
class ModelSettingsEdgeCasesTest {

    private fun s(provider: String? = null, url: String? = null, model: String? = null, key: String? = null) =
        ModelSettings.fromValues(provider, url, model, key)

    @Test fun providerIsTrimmedAndLowercased() {
        assertEquals("ollama", s(provider = "  OLLAMA ").provider)
    }

    @Test fun trailingSlashesAreTrimmedBeforeV1IsAdded() {
        assertEquals("http://10.0.0.5:11434/v1", s(url = "http://10.0.0.5:11434///").baseUrl)
        assertEquals("http://10.0.0.5:11434/v1", s(url = "http://10.0.0.5:11434/v1/").baseUrl)
    }

    @Test fun uppercaseV1IsNotDoubled() {
        assertEquals("http://10.0.0.5:11434/V1", s(url = "http://10.0.0.5:11434/V1").baseUrl)
    }

    @Test fun nonOllamaUrlIsLeftAlone() {
        assertEquals("https://api.example.com/openai", s(provider = "openai", url = "https://api.example.com/openai/").baseUrl)
    }

    @Test fun httpsIsKept() {
        assertEquals("https://host.example/v1", s(url = "https://host.example").baseUrl)
    }

    @Test fun blankModelAndKeyUseDefaults() {
        val r = s(model = "   ", key = "  ")
        assertEquals(ModelSettings.DEFAULT_MODEL, r.model)
        assertEquals("", r.apiKey)
    }

    @Test fun lineBreaksInTheApiKeyCannotReachAHeader() {
        val r = s(key = "sk-abc\r\nX-Evil: 1")
        assertFalse(r.apiKey, r.apiKey.contains('\n') || r.apiKey.contains('\r'))
    }

    @Test fun nonHttpSchemesFallBackToTheDefaultAddress() {
        for (u in listOf("file:///etc/passwd", "ftp://host/v1", "javascript:alert(1)")) {
            val r = s(url = u).baseUrl
            assertTrue("[" + u + "] -> " + r, r.startsWith("http://") || r.startsWith("https://"))
            assertFalse("[" + u + "] -> " + r, r.contains("file:") || r.contains("ftp:") || r.contains("javascript:"))
        }
    }

    @Test fun addressWithoutASchemeGetsHttp() {
        val r = s(url = "192.168.1.5:11434").baseUrl
        assertTrue(r, r.startsWith("http://") || r.startsWith("https://"))
    }
}
