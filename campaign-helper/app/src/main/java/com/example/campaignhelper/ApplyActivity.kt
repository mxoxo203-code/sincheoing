package com.example.campaignhelper

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JsResult
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * 선택한 계정들이 선택한 캠페인들을 차례로 신청(또는 신청취소)한다.
 * 계정마다: 로그인 상태 복원 → 캠페인마다 페이지 열기 → 양식 자동 입력 → 제출.
 * 웹뷰는 숨겨져 있고, '화면 보기'로 확인할 수 있다.
 */
class ApplyActivity : AppCompatActivity() {
    private val jobs = mutableListOf<Campaign>()
    private var mode = "apply"
    private lateinit var web: WebView
    private lateinit var logView: TextView
    private lateinit var logScroll: ScrollView
    private lateinit var statusLine: TextView
    private lateinit var startBtn: Button
    private lateinit var showBtn: Button
    private val picks = mutableListOf<Pair<CheckBox, Account>>()

    private var alertMsg: String? = null
    private var loading = false
    private var lastNavAt = 0L
    private var navCount = 0
    private var running = false
    private var applyJs = ""

    private data class Res(val icon: String, val text: String, val stop: Boolean = false)

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)

        val sites = intent.getStringArrayExtra("sites")
        val urls = intent.getStringArrayExtra("urls")
        val titles = intent.getStringArrayExtra("titles")
        if (sites != null && urls != null && titles != null && sites.size == urls.size && titles.size == urls.size) {
            for (i in urls.indices) jobs.add(Campaign(Site.valueOf(sites[i]), titles[i], urls[i]))
        } else {
            val s = intent.getStringExtra("site")
            val u = intent.getStringExtra("url")
            if (s != null && u != null) jobs.add(Campaign(Site.valueOf(s), intent.getStringExtra("title") ?: "", u))
        }
        if (jobs.isEmpty()) {
            finish()
            return
        }
        mode = intent.getStringExtra("mode") ?: "apply"
        applyJs = assets.open("apply.js").bufferedReader().use { it.readText() }

        val pad = dp(16)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        val what = if (mode == "cancel") "신청 취소" else "신청"
        root.addView(TextView(this).apply {
            text = if (jobs.size == 1) "[$what] [${jobs[0].site.label}] ${jobs[0].title}" else "[$what] 캠페인 ${jobs.size}개"
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
        })

        val siteSet = jobs.map { it.site }.toSet()
        val accs = Store.accounts().filter { it.site in siteSet }
        if (accs.isEmpty()) {
            root.addView(TextView(this).apply { text = "\n이 사이트 계정이 없어요. 설정에서 계정을 추가하세요." })
        }
        for (a in accs) {
            val ok = a.cookies.isNotBlank()
            val cb = CheckBox(this).apply {
                text = "${a.site.label} · ${a.name}" + if (ok) "" else "  (로그인 필요)"
                isChecked = a.enabled && ok
                isEnabled = ok
            }
            picks.add(cb to a)
            root.addView(cb)
        }

        root.addView(CheckBox(this).apply {
            text = "시험 모드: 채우기만 하고 제출/취소는 안 함"
            isChecked = Store.dryRun
            setOnCheckedChangeListener { _, c -> Store.dryRun = c }
        })

        startBtn = Button(this).apply { text = if (mode == "cancel") "취소 시작" else "신청 시작" }
        showBtn = Button(this).apply { text = "화면 보기" }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(startBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(showBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(row)

        statusLine = TextView(this).apply { textSize = 13f; setPadding(0, dp(4), 0, dp(4)) }
        root.addView(statusLine)

        val frame = FrameLayout(this)
        web = WebView(this).apply { visibility = View.INVISIBLE }
        frame.addView(web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        logView = TextView(this).apply { textSize = 13f; setPadding(dp(4), dp(4), dp(4), dp(4)) }
        logScroll = ScrollView(this).apply {
            setBackgroundColor(Color.WHITE)
            addView(logView)
        }
        frame.addView(logScroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        setupWeb()
        startBtn.setOnClickListener { startRun() }
        showBtn.setOnClickListener { if (web.visibility == View.VISIBLE) hideWeb() else showWeb() }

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

    private fun showWeb() {
        web.visibility = View.VISIBLE
        logScroll.visibility = View.GONE
        showBtn.text = "로그 보기"
    }

    private fun hideWeb() {
        web.visibility = View.INVISIBLE
        logScroll.visibility = View.VISIBLE
        showBtn.text = "화면 보기"
    }

    /** 캠페인이 1개일 때만 문제 화면을 바로 보여준다. */
    private fun peek() {
        if (jobs.size == 1) showWeb()
    }

    private fun startRun() {
        if (running) return
        val chosen = picks.filter { it.first.isChecked }.map { it.second }
        if (chosen.isEmpty()) {
            log("선택된 계정이 없어요.")
            return
        }
        running = true
        startBtn.isEnabled = false
        hideWeb()
        lifecycleScope.launch {
            val dry = Store.dryRun
            var okCount = 0
            var total = 0
            for ((ai, acc) in chosen.withIndex()) {
                val mine = jobs.filter { it.site == acc.site }
                if (mine.isEmpty()) continue
                log("▶ ${acc.name} (${mine.size}개)")
                restoreSession(acc.site, acc.cookies)
                for ((i, c) in mine.withIndex()) {
                    statusLine.text = "${acc.name} · ${i + 1}/${mine.size} 진행 중…"
                    log("  (${i + 1}/${mine.size}) ${c.title.take(30)}")
                    val r = if (mode == "cancel") runCancel(c.url, dry) else runApply(c.url, dry)
                    log("    ${r.icon} ${r.text}")
                    total++
                    if (r.icon == "✅") okCount++
                    if (r.icon == "✅" || r.icon == "☑️") Store.markApplied(acc.id, c.url, mode != "cancel")
                    if (r.stop) break
                    if (i < mine.lastIndex) delay((2500L..5000L).random())
                }
                if (ai < chosen.lastIndex) delay((3000L..6000L).random())
            }
            statusLine.text = "끝 · 성공 $okCount / 처리 $total"
            log("끝. 성공 $okCount / 처리 $total")
            running = false
            startBtn.isEnabled = true
        }
    }

    private fun needs(msg: String) = Res("⚠️", "직접 확인 필요: $msg")
    private fun loginLost() = Res("❌", "로그인이 풀렸어요. 설정에서 이 계정을 다시 로그인하세요.", true)

    private fun classify(m: String): Res = when {
        Regex("이미").containsMatchIn(m) -> Res("☑️", "이미 신청함: $m")
        Regex("로그인").containsMatchIn(m) -> Res("❌", "로그인 필요: $m", true)
        Regex("마감|종료").containsMatchIn(m) -> Res("⚠️", "마감: $m")
        Regex("완료|신청되었|접수").containsMatchIn(m) && !Regex("실패|오류|불가|않").containsMatchIn(m) ->
            Res("✅", "신청 완료: $m")
        else -> needs(m)
    }

    private fun classifyCancel(m: String): Res = when {
        Regex("로그인").containsMatchIn(m) -> Res("❌", "로그인 필요: $m", true)
        Regex("취소\\s*(되|완료|처리)").containsMatchIn(m) && !Regex("실패|오류|불가|않").containsMatchIn(m) ->
            Res("✅", "신청 취소 완료: $m")
        Regex("내역|없").containsMatchIn(m) -> Res("☑️", "취소할 신청 내역이 없어요: $m")
        else -> needs(m)
    }

    private suspend fun openPage(url: String) {
        alertMsg = null
        loading = true
        lastNavAt = now()
        web.loadUrl("about:blank")
        delay(300)
        web.loadUrl(url)
    }

    private fun cfgJson(dry: Boolean, m: String): String = JSONObject()
        .put("autoYes", Store.autoYes)
        .put("extra", Store.extra)
        .put("msg", Store.message)
        .put("dry", dry)
        .put("mode", m)
        .toString()

    private suspend fun runApply(url: String, dry: Boolean): Res {
        openPage(url)
        val cfg = cfgJson(dry, "apply")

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
                    out == "LOGIN" -> return loginLost()
                    out == "CLOSED" -> return Res("⚠️", "마감된 캠페인")
                    out == "NOBTN" -> {
                        if (eval(STATUS_JS) == "ALREADY" || eval(HAS_CANCEL_JS) == "Y") {
                            return Res("☑️", "이미 신청한 캠페인")
                        }
                        if (++noBtn > 6) {
                            peek()
                            return needs("신청 버튼을 찾지 못함")
                        }
                    }
                    out == "OPENED" -> { phase = 1; waits = 0 }
                    out == "WAIT" -> if (++waits > 12) { peek(); return needs("신청 화면이 열리지 않음") }
                    out == "DRY" -> {
                        peek()
                        return Res("🧪", "시험 모드: 채우기까지 완료 (제출 안 함)")
                    }
                    out == "SUBMITTED" -> {
                        phase = 1
                        submitted = true
                        submitTries++
                        navAtSubmit = navCount
                        submitAt = now()
                        baseline = eval(STATUS_JS)
                    }
                    out.startsWith("NEEDS:") -> { peek(); return needs(out.removePrefix("NEEDS:")) }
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
                    peek()
                    return Res("⚠️", "결과를 확인하지 못함. '화면 보기'로 직접 확인하세요.")
                }
            }
        }
        peek()
        return Res("⚠️", "시간 초과. '화면 보기'로 확인하세요.")
    }

    private suspend fun runCancel(url: String, dry: Boolean): Res {
        openPage(url)
        val cfg = cfgJson(dry, "cancel")

        var phase = 0
        var waits = 0
        var openAt = 0L
        var subAt = 0L
        val t0 = now()

        while (now() - t0 < 45_000) {
            delay(900)
            if (loading && now() - lastNavAt < 12_000) continue

            val a = alertMsg
            if (a != null) return classifyCancel(a)
            if (phase >= 1 && eval(CANCEL_STATUS_JS) == "DONE") return Res("✅", "신청 취소 완료")

            val out = eval(applyJs.trim() + "(" + cfg + "," + phase + ")")
            when {
                out == "LOGIN" -> return loginLost()
                out == "NOCANCEL" -> {
                    if (++waits > 5) return Res("☑️", "'신청취소' 버튼이 없어요 (신청 안 한 캠페인이거나 사이트에서 취소할 수 없는 상태)")
                }
                out == "DRY" -> return Res("🧪", "시험 모드: 신청취소 버튼 확인됨 (누르지 않음)")
                out == "OPENED" -> { phase = 1; waits = 0; openAt = now() }
                out == "CANCELSUBMITTED" -> { phase = 2; subAt = now() }
            }
            if (phase == 2 && now() - subAt > 8_000) {
                peek()
                return Res("⚠️", "결과를 확인하지 못함. '화면 보기'로 확인하세요.")
            }
            if (phase == 1 && now() - openAt > 8_000) {
                peek()
                return Res("⚠️", "취소 확인창/결과를 못 찾음. '화면 보기'로 확인하세요.")
            }
        }
        peek()
        return Res("⚠️", "시간 초과. '화면 보기'로 확인하세요.")
    }

    private suspend fun eval(js: String): String = web.evalJs(js)

    override fun onDestroy() {
        if (::web.isInitialized) web.destroy()
        super.onDestroy()
    }

    companion object {
        private const val STATUS_JS = """(function(){var t=(document.body&&document.body.innerText)||'';
if(/이미\s*(신청|참여)/.test(t))return 'ALREADY';
if(/신청이\s*완료|신청\s*완료|신청되었|접수되었/.test(t))return 'DONE';
return '';})()"""

        private const val CANCEL_STATUS_JS = """(function(){var t=(document.body&&document.body.innerText)||'';
if(/취소\s*(되었|완료|처리)/.test(t))return 'DONE';
return '';})()"""

        private const val HAS_CANCEL_JS = """(function(){
var b=document.querySelectorAll('button,a,input[type=button],input[type=submit],[role=button],.btn');
for(var i=0;i<b.length;i++){
  var t=((b[i].innerText||b[i].value||'')+'').replace(/\s+/g,'');
  if(t.length<=10&&/신청취소/.test(t)){var r=b[i].getBoundingClientRect();if(r.width>0&&r.height>0)return 'Y';}
}
return '';})()"""
    }
}
