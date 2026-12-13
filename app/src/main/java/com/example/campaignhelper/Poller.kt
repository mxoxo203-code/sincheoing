package com.example.campaignhelper

import android.content.Context
import android.webkit.WebSettings
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.io.IOException
import java.util.concurrent.TimeUnit

object Poller {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private const val FALLBACK_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/124.0.0.0 Mobile Safari/537.36"

    /** 목록 페이지에서 키워드(예: 기자단)가 들어간 링크를 전부 찾아서 돌려준다. */
    fun fetch(ctx: Context, site: Site): List<Campaign> {
        Store.init(ctx)
        val keywords = Store.keywords.split(",", "\n").map { it.trim() }.filter { it.isNotEmpty() }
        val urls = Store.listUrls(site).lines().map { it.trim() }.filter { it.startsWith("http") }
        val cookie = Store.accounts().firstOrNull { it.site == site && it.cookies.isNotBlank() }?.cookies
        val ua = try {
            WebSettings.getDefaultUserAgent(ctx)
        } catch (e: Exception) {
            FALLBACK_UA
        }

        val out = LinkedHashMap<String, Campaign>()
        for (u in urls) {
            val req = Request.Builder().url(u)
                .header("User-Agent", ua)
                .header("Accept-Language", "ko-KR,ko;q=0.9")
                .apply { if (cookie != null) header("Cookie", cookie) }
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("HTTP ${resp.code} ($u)")
                val html = resp.body?.string() ?: ""
                val doc = Jsoup.parse(html, resp.request.url.toString())
                for (a in doc.select("a[href]")) {
                    val href = a.absUrl("href")
                    if (!href.startsWith("http")) continue
                    val title = contextText(a, keywords) ?: continue
                    out.putIfAbsent(href, Campaign(site, title, href))
                }
            }
        }
        return out.values.toList()
    }

    private fun contextText(a: Element, kw: List<String>): String? {
        var el: Element? = a
        for (depth in 0..3) {
            val e = el ?: break
            val t = e.text().replace(Regex("\\s+"), " ").trim()
            if (t.length > 300) break
            if (t.isNotEmpty() && kw.any { t.contains(it) }) {
                if (depth > 0) {
                    val distinct = e.select("a[href]").map { it.absUrl("href") }.toSet()
                    if (distinct.size > 2) return null
                }
                return t.take(80)
            }
            el = e.parent()
        }
        return null
    }
}
