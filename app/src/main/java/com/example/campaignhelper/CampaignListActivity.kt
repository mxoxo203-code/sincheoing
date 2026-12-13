package com.example.campaignhelper

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 메인 화면: 기자단 캠페인 목록을 불러와서 체크 → 신청 / 신청취소 / 전체 한번에 신청.
 * 설정(계정·주소·옵션)은 오른쪽 위 ⋮ 메뉴에 있다.
 */
class CampaignListActivity : AppCompatActivity() {
    private lateinit var listBox: LinearLayout
    private lateinit var statusView: TextView
    private lateinit var loadWeb: WebView
    private lateinit var spSite: Spinner
    private lateinit var spPrice: Spinner
    private lateinit var spSort: Spinner
    private lateinit var btnApply: Button
    private lateinit var btnCancel: Button

    private var ready = false
    private var loading = false
    private var loadedOnce = false

    @Volatile
    private var pageDone = false
    private var all: List<Campaign> = emptyList()
    private var shown: List<Campaign> = emptyList()
    private val checked = LinkedHashSet<String>()
    private var diag = ""

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        Notifier.ensureChannels(this)
        askNotificationPermission()
        title = "캠페인 목록"

        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val filters = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(8), dp(6), dp(8), 0)
        }
        spSite = spinner(listOf("전체 사이트", "리뷰플레이스", "서울오빠"), Store.fSite)
        spPrice = spinner(listOf("전체 금액", "2,500원", "10,000원 이상"), Store.fPrice)
        spSort = spinner(listOf("마감 임박순", "사이트 순서"), Store.fSort)
        for (s in listOf(spSite, spPrice, spSort)) {
            filters.addView(s, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        content.addView(filters)

        statusView = TextView(this).apply {
            textSize = 13f
            setPadding(dp(14), dp(6), dp(14), dp(6))
        }
        content.addView(statusView)

        listBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), 0, dp(8), dp(8))
        }
        content.addView(
            ScrollView(this).apply { addView(listBox) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        )

        val bar1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        bar1.addView(btn("전체선택") { toggleAll() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        btnApply = btn("선택 신청") { startJob(selected(), "apply") }
        bar1.addView(btnApply, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        btnCancel = btn("선택 신청취소") { startJob(selected(), "cancel") }
        bar1.addView(btnCancel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        content.addView(bar1)
        content.addView(btn("⚡ 지금 보이는 전체 한번에 신청") { autoAll() })

        // 목록을 읽어오는 숨은 웹뷰 (화면에는 안 보이고 자리도 안 차지함)
        loadWeb = WebView(this).apply {
            visibility = View.INVISIBLE
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    if (url != null && url != "about:blank") pageDone = true
                }

                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val s = request?.url?.scheme
                    return s != "http" && s != "https"
                }
            }
        }
        val frame = FrameLayout(this)
        frame.addView(loadWeb, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        frame.addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(frame)

        ready = true
    }

    override fun onResume() {
        super.onResume()
        invalidateOptionsMenu()
        if (!loadedOnce) {
            loadedOnce = true
            refresh()
        } else {
            render() // 신청 결과(신청함 표시) 갱신
        }
    }

    override fun onDestroy() {
        if (::loadWeb.isInitialized) loadWeb.destroy()
        super.onDestroy()
    }

    // ---------- 작은 UI 도우미 ----------
    private fun spinner(items: List<String>, initial: Int): Spinner = Spinner(this).apply {
        adapter = ArrayAdapter(this@CampaignListActivity, android.R.layout.simple_spinner_dropdown_item, items)
        setSelection(initial.coerceIn(0, items.size - 1), false)
        onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (!ready) return
                Store.fSite = spSite.selectedItemPosition
                Store.fPrice = spPrice.selectedItemPosition
                Store.fSort = spSort.selectedItemPosition
                render()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
    }

    private fun btn(s: String, onClick: () -> Unit) = Button(this).apply {
        text = s
        textSize = 13f
        isAllCaps = false
        setOnClickListener { onClick() }
    }

    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    // ---------- 메뉴 (오른쪽 위) ----------
    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(0, M_REFRESH, 0, "새로고침").setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
        menu.add(0, M_WATCH, 1, "새 글 감시").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        menu.add(0, M_CLOSED, 2, "마감 캠페인").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        menu.add(0, M_DIAG, 3, "목록 진단").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        menu.add(0, M_SETTINGS, 4, "설정 (계정·주소·옵션)").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        menu.findItem(M_WATCH)?.title = if (Store.watch) "새 글 감시 끄기" else "새 글 감시 켜기"
        menu.findItem(M_CLOSED)?.title = if (Store.showClosed) "마감된 캠페인 숨기기" else "마감된 캠페인도 보기"
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            M_REFRESH -> refresh()
            M_WATCH -> {
                Store.watch = !Store.watch
                if (Store.watch) {
                    ContextCompat.startForegroundService(this, Intent(this, WatchService::class.java))
                    Toast.makeText(this, "새 글 감시를 켰어요 (배터리 제한 해제는 설정에서)", Toast.LENGTH_SHORT).show()
                } else {
                    stopService(Intent(this, WatchService::class.java))
                    Toast.makeText(this, "새 글 감시를 껐어요", Toast.LENGTH_SHORT).show()
                }
                invalidateOptionsMenu()
            }
            M_CLOSED -> {
                Store.showClosed = !Store.showClosed
                invalidateOptionsMenu()
                render()
            }
            M_DIAG -> showDiag()
            M_SETTINGS -> startActivity(Intent(this, MainActivity::class.java))
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    private fun showDiag() {
        val sample = all.take(3).joinToString("\n") { "· ${it.title} / ${it.dueText.ifEmpty { "마감일 못 읽음" }}" }
        val msg = (if (diag.isEmpty()) "아직 불러오지 않았어요." else diag) +
            (if (sample.isNotEmpty()) "\n읽은 예시:\n$sample" else "") +
            "\n\n0개이거나 마감일이 안 읽히면, 이 화면을 캡처해서 알려주세요."
        AlertDialog.Builder(this).setTitle("목록 진단").setMessage(msg).setPositiveButton("확인", null).show()
    }

    // ---------- 목록 불러오기 ----------
    private fun refresh() {
        if (loading) return
        loading = true
        statusView.text = "불러오는 중…"
        val sb = StringBuilder()
        lifecycleScope.launch {
            val map = LinkedHashMap<String, Campaign>()
            for (src in Src.values()) {
                if (!Store.srcOn(src)) continue
                val url = Store.srcUrl(src).trim()
                if (!url.startsWith("http")) {
                    sb.append("• ${src.label}: 주소 없음\n")
                    continue
                }
                var list: List<Campaign> = emptyList()
                var how = "빠른 읽기"
                try {
                    list = withContext(Dispatchers.IO) { Poller.fetchSource(this@CampaignListActivity, src) }
                } catch (e: Exception) {
                    how = "빠른 읽기 실패(${e.message})"
                }
                if (list.isEmpty()) {
                    try {
                        val html = loadHtml(src, url)
                        list = withContext(Dispatchers.Default) { Poller.parse(html, url, src.site, src.tag) }
                        how += " → 화면 읽기(HTML ${html.length}자)"
                    } catch (e: Exception) {
                        how += " → 화면 읽기 실패(${e.message})"
                    }
                }
                sb.append("• ${src.label}: ${list.size}개 [$how]\n")
                for (c in list) map.putIfAbsent(c.url, c)
            }
            all = map.values.toList()
            diag = sb.toString()
            loading = false
            render()
        }
    }

    /** 숨은 웹뷰로 목록 페이지를 열어서 (스크립트로 그려지는 목록도) 완성된 HTML을 읽는다. */
    private suspend fun loadHtml(src: Src, url: String): String {
        val acc = Store.accounts().firstOrNull { it.site == src.site && it.cookies.isNotBlank() }
        if (acc != null) restoreSession(src.site, acc.cookies)
        loadWeb.loadUrl("about:blank")
        delay(300)
        pageDone = false
        loadWeb.loadUrl(url)
        val t0 = System.currentTimeMillis()
        while (!pageDone && System.currentTimeMillis() - t0 < 20_000) delay(300)
        delay(2000)
        loadWeb.evalJs("window.scrollTo(0, document.body.scrollHeight); ''")
        delay(1200)
        return loadWeb.evalJs("document.documentElement.outerHTML", 10_000)
    }

    // ---------- 화면 그리기 ----------
    private fun render() {
        if (!ready || loading) return
        val siteSel = spSite.selectedItemPosition
        val priceSel = spPrice.selectedItemPosition
        val sortSel = spSort.selectedItemPosition

        var list = all.filter { c ->
            val siteOk = siteSel == 0 || (siteSel == 1 && c.site == Site.RP) || (siteSel == 2 && c.site == Site.SO)
            val priceTag = if (priceSel == 1) Src.SO_2500.tag else Src.SO_10000.tag
            val priceOk = priceSel == 0 || c.site != Site.SO || c.tag == priceTag
            siteOk && priceOk
        }
        val hiddenClosed = list.count { it.closed }
        if (!Store.showClosed) list = list.filter { !it.closed }
        if (sortSel == 0) {
            list = list.sortedWith(compareBy<Campaign>({ it.closed }, { it.days ?: Int.MAX_VALUE }))
        }
        shown = list

        val applied = Store.applied()
        val accounts = Store.accounts()

        listBox.removeAllViews()
        if (shown.isEmpty()) {
            listBox.addView(TextView(this).apply {
                text = if (all.isEmpty()) {
                    "불러온 캠페인이 없어요.\n\n오른쪽 위 ⋮ 메뉴 → '목록 진단'에서 이유를 확인하고, '설정'에서 목록 주소와 로그인 상태를 확인해보세요."
                } else {
                    "조건에 맞는 캠페인이 없어요."
                }
                setPadding(dp(14), dp(24), dp(14), dp(24))
            })
        }
        for (c in shown) {
            val ids = accounts.filter { it.site == c.site }.map { it.id }
            val n = ids.count { "$it|${c.url}" in applied }
            listBox.addView(row(c, n))
        }
        updateCounts(hiddenClosed)
    }

    private fun row(c: Campaign, appliedN: Int): CheckBox = CheckBox(this).apply {
        val meta = listOf(c.dueText, c.tag, if (appliedN > 0) "✅ 신청함($appliedN)" else "")
            .filter { it.isNotEmpty() }.joinToString(" · ")
        text = "[${c.site.label}] ${c.title}" + if (meta.isNotEmpty()) "\n$meta" else ""
        textSize = 14f
        setPadding(dp(4), dp(10), dp(4), dp(10))
        if (c.closed) alpha = 0.5f
        isChecked = c.url in checked
        setOnCheckedChangeListener { _, on ->
            if (on) checked.add(c.url) else checked.remove(c.url)
            updateCounts(null)
        }
        setOnLongClickListener {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(c.url)))
            true
        }
    }

    private var lastHidden = 0

    private fun updateCounts(hiddenClosed: Int?) {
        if (hiddenClosed != null) lastHidden = hiddenClosed
        val sel = selected().size
        statusView.text = "${shown.size}개 표시 · 선택 ${sel}개" +
            (if (!Store.showClosed && lastHidden > 0) " · 마감 ${lastHidden}개 숨김" else "") +
            "\n(길게 누르면 사이트에서 열어봐요)"
        btnApply.text = "선택 신청 ($sel)"
        btnCancel.text = "선택 신청취소 ($sel)"
    }

    private fun selected(): List<Campaign> = shown.filter { it.url in checked }

    private fun toggleAll() {
        val urls = shown.map { it.url }
        if (urls.isNotEmpty() && urls.all { it in checked }) checked.removeAll(urls.toSet()) else checked.addAll(urls)
        render()
    }

    // ---------- 신청 / 취소 실행 ----------
    private fun fullyApplied(c: Campaign, applied: Set<String>, accounts: List<Account>): Boolean {
        val ids = accounts.filter { it.site == c.site && it.cookies.isNotBlank() && it.enabled }.map { it.id }
        return ids.isNotEmpty() && ids.all { "$it|${c.url}" in applied }
    }

    private fun autoAll() {
        val applied = Store.applied()
        val accounts = Store.accounts()
        val targets = shown.filter { !it.closed && !fullyApplied(it, applied, accounts) }
        if (targets.isEmpty()) {
            Toast.makeText(this, "신청할 캠페인이 없어요 (이미 신청했거나 마감)", Toast.LENGTH_SHORT).show()
            return
        }
        startJob(targets, "apply")
    }

    private fun startJob(list: List<Campaign>, mode: String) {
        if (list.isEmpty()) {
            Toast.makeText(this, "캠페인을 먼저 체크하세요", Toast.LENGTH_SHORT).show()
            return
        }
        val dry = Store.dryRun
        val what = if (mode == "cancel") "신청 취소" else "신청"
        val msg = "${list.size}개 캠페인을 $what 할까요?\n\n" +
            if (dry) "🧪 시험 모드가 켜져 있어요. 양식만 채우고 실제로 제출/취소는 하지 않아요."
            else "⚠️ 시험 모드가 꺼져 있어요. 실제로 ${what}돼요."
        AlertDialog.Builder(this)
            .setTitle("$what 시작")
            .setMessage(msg)
            .setPositiveButton("시작") { _, _ -> launchJob(list, mode) }
            .setNeutralButton(if (dry) "시험 끄고 실제로" else "시험 켜고") { _, _ ->
                Store.dryRun = !dry
                launchJob(list, mode)
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun launchJob(list: List<Campaign>, mode: String) {
        startActivity(
            Intent(this, ApplyActivity::class.java)
                .putExtra("sites", list.map { it.site.name }.toTypedArray())
                .putExtra("urls", list.map { it.url }.toTypedArray())
                .putExtra("titles", list.map { it.title }.toTypedArray())
                .putExtra("mode", mode)
                .putExtra("auto", true)
        )
    }

    companion object {
        private const val M_REFRESH = 1
        private const val M_WATCH = 2
        private const val M_CLOSED = 3
        private const val M_DIAG = 4
        private const val M_SETTINGS = 5
    }
}
