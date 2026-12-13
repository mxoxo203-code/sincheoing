package com.example.campaignhelper

import android.graphics.Bitmap
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JsResult
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.coroutines.resume

/**
 * 선택한 계정들을 하나씩 차례로: 로그인 상태 복원 → 캠페인 페이지 열기 → 신청 양식 자동 입력 → 제출.
 * 웹뷰는 기본적으로 숨겨져 있고, '화면 보기'로 확인할 수 있다.
 */
class ApplyActivity : AppCompatActivity() {
    private lateinit var site: Site
    private lateinit var url: String
    private lateinit var web: WebView
    private lateinit var logView: TextView
    private lateinit var logScroll: ScrollView
    private lateinit var startBtn: Button
    private val picks = mutableListOf<Pair<CheckBox, Account>>()

    private var alertMsg: String? = null
    private var loading = false
    private var lastNavAt = 0L
    private var navCount = 0
    private var running = false
    private var applyJs = ""

    private data class Res(val icon: String, val text: String, val stop: Boolean = false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        val siteName = intent.getStringExtra("site")
        val u = intent.getStringExtra("url")
        if (siteName == null || u == null) {
            finish()
            return
        }
        site = Site.valueOf(siteName)
        url = u
        applyJs = assets.open("apply.js").bufferedReader().use { it.readText() }

        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        root.addView(TextView(this).apply {
            text = "[${site.label}] ${intent.getStringExtra("title") ?: ""}"
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
        })
        root.addView(TextView(this).apply {
            text = url
            textSize = 11f
        })

        val accs = Store.accounts().filter { it.site == site }
        if (accs.isEmpty()) {
            root.addView(TextView(this).apply { text = "\n이 사이트 계정이 없어요. 메인 화면에서 계정을 추가하세요." })
        }
        for (a in accs) {
            val ok = a.cookies.isNotBlank()
            val cb = CheckBox(this).apply {
                text = a.name + if (ok) "" else "  (로그인 필요)"
                isChecked = a.enabled && ok
                isEnabled = ok
            }
            picks.add(cb to a)
            root.addView(cb)
        }

        root.addView(CheckBox(this).apply {
            text = "시험 모드: 채우기만 하고 제출은 안 함"
            isChecked = Store.dryRun
            setOnCheckedChangeListener { _, c -> Store.dryRun = c }
        })

        startBtn = Button(this).apply { text = "신청 시작" }
        val showBtn = Button(this).apply { text = "화면 보기/숨기기" }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(startBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(showBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(row)

        logView = TextView(this).apply { textSize = 13f }
        logScroll = ScrollView(this).apply { addView(logView) }
        root.addView(logScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (130 * resources.displayMetrics.density).toInt()))

        web = WebView(this).apply { visibility = View.INVISIBLE }
        root.addView(web, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        setupWeb()
        startBtn.setOnClickListener { startRun() }
        showBtn.setOnClickListener {
            web.visibility = if (web.visibility == View.VISIBLE) View.INVISIBLE else View.VISIBLE
        }

        if (intent.getBooleanExtra("auto", false)) startRun()
    }

    private fun setupWeb() {
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.javaScriptCanOpenWindowsAutomatically = false
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(web, true)
        web.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                loading = true
                navCount++
                lastNavAt = System.currentTimeMillis()
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                loading = false
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val s = request?.url?.scheme
                return s != "http" && s != "https"
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onJsAlert(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                alertMsg = message
                result?.confirm()
                return true
            }

            override fun onJsConfirm(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                result?.confirm() // '신청하시겠습니까?' 같은 확인창은 승인
                return true
            }
        }
    }

    private fun log(s: String) {
        logView.append(s + "\n")
        logScroll.post { logScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun now() = System.currentTimeMillis()

    private fun startRun() {
        if (running) return
        val chosen = picks.filter { it.first.isChecked }.map { it.second }
        if (chosen.isEmpty()) {
            log("선택된 계정이 없어요.")
            return
        }
        running = true
        startBtn.isEnabled = false
        lifecycleScope.launch {
            val dry = Store.dryRun
            for ((i, acc) in chosen.withIndex()) {
                log("▶ ${acc.name}")
                val r = runOne(acc, dry)
                log("${r.icon} ${acc.name}: ${r.text}")
                if (r.stop) break
                if (i < chosen.lastIndex) delay((3000L..7000L).random())
            }
            log("끝.")
            running = false
            startBtn.isEnabled = true
        }
    }

    private fun showWeb() {
        web.visibility = View.VISIBLE
    }

    private fun needs(msg: String) = Res("⚠️", "직접 입력 필요: $msg")

    private fun classify(m: String): Res = when {
        Regex("이미").containsMatchIn(m) -> Res("☑️", "이미 신청함: $m")
        Regex("로그인").containsMatchIn(m) -> Res("❌", "로그인 필요: $m")
        Regex("마감|종료").containsMatchIn(m) -> Res("⚠️", "마감: $m")
        Regex("완료|신청되었|접수").containsMatchIn(m) && !Regex("실패|오류|불가|않").containsMatchIn(m) ->
            Res("✅", "신청 완료: $m")
        else -> needs(m)
    }

    private suspend fun runOne(acc: Account, dry: Boolean): Res {
        val cm = CookieManager.getInstance()
        suspendCancellableCoroutine<Unit> { c -> cm.removeAllCookies { c.resume(Unit) } }
        WebStorage.getInstance().deleteAllData()
        acc.cookies.split(";").map { it.trim() }.filter { it.contains("=") }
            .forEach { cm.setCookie(site.home, "$it; Path=/") }
        cm.flush()

        alertMsg = null
        loading = true
        lastNavAt = now()
        web.loadUrl("about:blank")
        delay(300)
        web.loadUrl(url)

        val cfg = JSONObject()
            .put("autoYes", Store.autoYes)
            .put("extra", Store.extra)
            .put("msg", Store.message)
            .put("dry", dry)
            .toString()

        var phase = 0
        var submitted = false
        var submitTries = 0
        var navAtSubmit = 0
        var submitAt = 0L
        var baseline = ""
        var waits = 0
        var noBtn = 0
        val t0 = now()

        while (now() - t0 < 70_000) {
            delay(900)
            if (loading && now() - lastNavAt < 12_000) continue

            if (!submitted) {
                val early = alertMsg
                if (early != null) return classify(early)
                val out = eval(applyJs.trim() + "(" + cfg + "," + phase + ")")
                when {
                    out == "LOGIN" -> return Res("❌", "로그인이 풀렸어요. 메인에서 다시 로그인하세요.")
                    out == "CLOSED" -> return Res("⚠️", "마감된 캠페인")
                    out == "NOBTN" -> if (++noBtn > 6) return needs("신청 버튼을 찾지 못함")
                    out == "OPENED" -> { phase = 1; waits = 0 }
                    out == "WAIT" -> if (++waits > 12) return needs("신청 화면이 열리지 않음")
                    out == "DRY" -> {
                        showWeb()
                        return Res("🧪", "시험 모드: 채우기까지 완료 (제출 안 함). 아래 화면을 확인하세요.", true)
                    }
                    out == "SUBMITTED" -> {
                        phase = 1
                        submitted = true
                        submitTries++
                        navAtSubmit = navCount
                        submitAt = now()
                        baseline = eval(STATUS_JS)
                    }
                    out.startsWith("NEEDS:") -> return needs(out.removePrefix("NEEDS:"))
                }
            } else {
                val a = alertMsg
                if (a != null) return classify(a)
                val st = eval(STATUS_JS)
                val navigated = navCount > navAtSubmit
                if (st == "ALREADY" && (navigated || baseline != "ALREADY")) return Res("☑️", "이미 신청한 캠페인")
                if (st == "DONE" && (navigated || baseline == "")) return Res("✅", "신청 완료")
                val el = now() - submitAt
                if (el > 7_000 && !navigated && submitTries < 2) {
                    submitted = false // 신청 양식을 여는 클릭이었을 수 있어서 한 번 더 시도
                } else if (el > 14_000) {
                    showWeb()
                    return Res("⚠️", "결과를 확인하지 못함. 화면에서 직접 확인하세요.", true)
                }
            }
        }
        showWeb()
        return Res("⚠️", "시간 초과. 화면에서 확인하세요.", true)
    }

    private suspend fun eval(js: String): String = withTimeoutOrNull(6000) {
        suspendCancellableCoroutine<String> { c ->
            web.evaluateJavascript(js) { raw -> if (c.isActive) c.resume(parse(raw)) }
        }
    } ?: ""

    private fun parse(raw: String?): String = try {
        (JSONTokener(raw ?: "null").nextValue() as? String) ?: ""
    } catch (e: Exception) {
        ""
    }

    override fun onDestroy() {
        if (::web.isInitialized) web.destroy()
        super.onDestroy()
    }

    companion object {
        private const val STATUS_JS =
            "(function(){var t=(document.body&&document.body.innerText)||'';" +
                "if(/이미\\s*(신청|참여)/.test(t))return 'ALREADY';" +
                "if(/신청이\\s*완료|신청\\s*완료|신청되었|접수되었/.test(t))return 'DONE';" +
                "return '';})()"
    }
}
