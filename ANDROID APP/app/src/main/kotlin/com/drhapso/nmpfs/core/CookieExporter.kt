package com.drhapso.nmpfs.core

import android.webkit.CookieManager
import java.io.File

object CookieExporter {
    private val defaultDomains = listOf(
        "https://www.youtube.com" to ".youtube.com",
        "https://music.youtube.com" to ".youtube.com",
        "https://accounts.google.com" to ".google.com",
        "https://www.google.com" to ".google.com",
        "https://soundcloud.com" to ".soundcloud.com",
        "https://www.tiktok.com" to ".tiktok.com",
        "https://www.instagram.com" to ".instagram.com",
        "https://x.com" to ".x.com",
    )

    fun exportToNetscapeFile(outputFile: File, extraUrls: List<Pair<String, String>> = emptyList()): Int {
        val cm = CookieManager.getInstance()
        cm.flush()
        val seen = linkedMapOf<String, String>()
        val expiry = (System.currentTimeMillis() / 1000L) + 365L * 24L * 3600L

        for ((url, domain) in defaultDomains + extraUrls) {
            val raw = cm.getCookie(url) ?: continue
            raw.split(';').forEach { pair ->
                val idx = pair.indexOf('=')
                if (idx <= 0) return@forEach
                val name = pair.substring(0, idx).trim()
                val value = pair.substring(idx + 1).trim()
                if (name.isEmpty()) return@forEach
                val key = "$domain|$name"
                seen[key] = "$domain\tTRUE\t/\tTRUE\t$expiry\t$name\t$value"
            }
        }

        outputFile.parentFile?.mkdirs()
        val content = buildString {
            appendLine("# Netscape HTTP Cookie File")
            appendLine("# Exported from NMPFS Android WebView")
            seen.values.forEach { appendLine(it) }
        }
        outputFile.writeText(content, Charsets.UTF_8)
        return seen.size
    }

    fun clearWebViewCookies() {
        val cm = CookieManager.getInstance()
        cm.removeAllCookies(null)
        cm.flush()
    }
}
