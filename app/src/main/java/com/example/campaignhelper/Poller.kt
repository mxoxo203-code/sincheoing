package com.example.campaignhelper

import android.content.Context
import android.webkit.WebSettings
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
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

    private val RE_SPACE = Regex("\\s+")
    private val RE_DDAY = Regex("(?i)D\\s*-?\\s*day|오늘\\s*마감|당일\\s*마감|마감\\s*당일")
    private val RE_D = Regex("(?i)(?<![A-Za-z])D\\s*-\\s*(\\d{1,3})")
    private val RE_LEFT = Regex("(\\d{1,3})\\s*일\\s*남")
    private val RE_HOURS = Regex("\\d{1,3}\\s*시간\\s*남")
    private val RE_YMD = Regex("(20\\d{2})\\s*[.\\-/년]\\s*(\\d{1,2})\\s*[.\\-/월]\\s*(\\d{1,2})")
    private val RE_MD1 = Regex("(?<!\\d)(\\d{1,2})\\s*월\\s*(\\d{1,2})\\s*일")
    private val RE_MD2 = Regex("(?:~|마감|까지)\\s*(\\d{1,2})\\s*[./]\\s*(\\d{1,2})(?!\\d)")
    private val RE_PRICE = Regex("\\d[\\d,]*\\s*(원|P|포인트)")
    private val RE_CLOSED = Regex("(모집|신청|캠페인)\\s*(마감|종료)|마감\\s*(되었|됨)|종료\\s*(되었|됨)")
    private val RE_SKIP = Regex("/(login|logout|join|member|mypage|notice|faq|terms|privacy)(/|\\?|$)")

    /** 사이트(출처) 하나의 목록을 빠르게(HTML만) 읽어온다. */
    fun fetchSource(ctx: Context, src: Src): List<Campaign> {
        Store.init(ctx)
        val url = Store.srcUrl(src).trim()
        if (!url.startsWith("http")) return emptyList()
        val cookie = Store.accounts().firstOrNull { it.site == src.site && it.cookies.isNotBlank() }?.cookies
        val ua = try {
            WebSettings.getDefaultUserAgent(ctx)
        } catch (e: Exception) {
            FALLBACK_UA
        }
        val req = Request.Builder().url(url)
            .header("User-Agent", ua)
            .header("Accept-Language", "ko-KR,ko;q=0.9")
            .apply { if (cookie != null) header("Cookie", cookie) }
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val html = resp.body?.string() ?: ""
            return parse(html, resp.request.url.toString(), src.site, src.tag)
        }
    }

    /** 감시 서비스용: 사이트 하나의 켜져 있는 목록들을 합쳐서 돌려준다. */
    fun fetch(ctx: Context, site: Site): List<Campaign> {
        val out = LinkedHashMap<String, Campaign>()
        for (src in Src.values()) {
            if (src.site != site || !Store.srcOn(src)) continue
            for (c in fetchSource(ctx, src)) out.putIfAbsent(c.url, c)
        }
        return out.values.toList()
    }

    /** HTML에서 캠페인 카드(링크+마감일/금액이 같이 있는 덩어리)를 찾아낸다. */
    fun parse(html: String, baseUrl: String, site: Site, tag: String): List<Campaign> {
        val kws = Store.keywords.split(",", "\n").map { it.trim() }.filter { it.isNotEmpty() }
        val doc = Jsoup.parse(html, baseUrl)
        val host = try {
            (java.net.URI(baseUrl).host ?: "").removePrefix("www.")
        } catch (e: Exception) {
            ""
        }
        val pageKey = baseUrl.substringBefore('#')
        val out = LinkedHashMap<String, Campaign>()

        for (a in doc.select("a[href]")) {
            val raw = a.attr("href").trim()
            if (raw.isEmpty() || raw.startsWith("#") || raw.startsWith("javascript", true) ||
                raw.startsWith("tel:") || raw.startsWith("mailto:")
            ) continue
            val href = a.absUrl("href")
            if (!href.startsWith("http")) continue
            if (host.isNotEmpty() && !href.contains(host)) continue
            if (href.substringBefore('#') == pageKey) continue
            if (RE_SKIP.containsMatchIn(href)) continue

            val card = cardOf(a)
            val text = card.text().replace(RE_SPACE, " ").trim()
            if (text.length < 6) continue
            val (days, dueText) = due(text)
            val ok = days != null || RE_PRICE.containsMatchIn(text) ||
                (text.length >= 15 && kws.any { text.contains(it) })
            if (!ok) continue

            var title: String? = card
                .select("h1,h2,h3,h4,h5,[class*=title],[class*=subject],[class$=tit],[class*=_tit],[class*=-tit]")
                .map { it.text().replace(RE_SPACE, " ").trim() }
                .firstOrNull { it.length in 4..100 }
            if (title == null) {
                title = card.select("a[href]").toList()
                    .filter { it.absUrl("href") == href }
                    .map { it.text().replace(RE_SPACE, " ").trim() }
                    .filter { it.length >= 4 }
                    .maxByOrNull { it.length.coerceAtMost(120) }
            }
            val finalTitle = (title ?: text).take(90)
            val closed = RE_CLOSED.containsMatchIn(text) || (days != null && days < 0)

            val prev = out[href]
            if (prev == null || finalTitle.length > prev.title.length) {
                out[href] = Campaign(site, finalTitle, href, tag, days, dueText, closed)
            }
        }
        return out.values.toList()
    }

    /** 링크가 속한 '카드' 덩어리: 링크가 3개 이하이고 글자 500자 이하인 가장 큰 상위 요소. */
    private fun cardOf(a: Element): Element {
        var best: Element = a
        var el: Element? = a
        for (d in 0..5) {
            val e = el ?: break
            if (e.text().length > 500) break
            val hrefs = e.select("a[href]").map { it.absUrl("href") }
                .filter { it.startsWith("http") }.toSet()
            if (hrefs.size > 3) break
            best = e
            el = e.parent()
        }
        return best
    }

    /** 카드 글에서 남은 일수와 표시 문구를 뽑는다. 못 찾으면 (null, ""). */
    fun due(text: String): Pair<Int?, String> {
        if (RE_DDAY.containsMatchIn(text)) return Pair(0, "오늘 마감")
        RE_D.find(text)?.let { m ->
            val n = m.groupValues[1].toInt()
            return Pair(n, if (n == 0) "오늘 마감" else "D-$n")
        }
        RE_LEFT.find(text)?.let { m ->
            val n = m.groupValues[1].toInt()
            return Pair(n, if (n == 0) "오늘 마감" else "D-$n")
        }
        if (RE_HOURS.containsMatchIn(text)) return Pair(0, "오늘 마감")

        val today = LocalDate.now(ZoneId.of("Asia/Seoul"))
        val tilde = text.indexOf('~')
        val segs = if (tilde >= 0) listOf(text.substring(tilde), text) else listOf(text)
        for (seg in segs) {
            try {
                val ymd = RE_YMD.find(seg)
                if (ymd != null) {
                    val d = LocalDate.of(
                        ymd.groupValues[1].toInt(), ymd.groupValues[2].toInt(), ymd.groupValues[3].toInt()
                    )
                    return dueLabel(d, today)
                }
                val md = RE_MD1.find(seg) ?: RE_MD2.find(seg)
                if (md != null) {
                    var d = LocalDate.of(today.year, md.groupValues[1].toInt(), md.groupValues[2].toInt())
                    if (d.isBefore(today.minusDays(180))) d = d.plusYears(1)
                    return dueLabel(d, today)
                }
            } catch (e: Exception) {
                // 잘못된 날짜 모양은 무시
            }
        }
        return Pair(null, "")
    }

    private fun dueLabel(d: LocalDate, today: LocalDate): Pair<Int?, String> {
        val n = ChronoUnit.DAYS.between(today, d).toInt()
        val s = when {
            n < 0 -> "마감"
            n == 0 -> "오늘 마감"
            else -> "${d.monthValue}/${d.dayOfMonth} 마감 (D-$n)"
        }
        return Pair(n, s)
    }
}
