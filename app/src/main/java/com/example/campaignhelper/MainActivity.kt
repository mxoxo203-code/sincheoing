package com.example.campaignhelper

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.util.UUID

class MainActivity : AppCompatActivity() {
    private lateinit var root: LinearLayout
    private val urlEdits = mutableMapOf<Site, EditText>()
    private var kwEdit: EditText? = null
    private var intervalEdit: EditText? = null
    private var msgEdit: EditText? = null

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        Notifier.ensureChannels(this)
        askNotificationPermission()

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(32))
        }
        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() {
        super.onResume()
        build()
    }

    override fun onPause() {
        saveSettings()
        super.onPause()
    }

    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    // ---------- 작은 UI 도우미 ----------
    private fun label(s: String, size: Float = 14f, bold: Boolean = false) = TextView(this).apply {
        text = s
        textSize = size
        if (bold) setTypeface(null, Typeface.BOLD)
        setPadding(0, dp(6), 0, dp(2))
    }

    private fun button(s: String, onClick: () -> Unit) = Button(this).apply {
        text = s
        setOnClickListener { onClick() }
    }

    private fun edit(hint: String, value: String, multi: Boolean = false) = EditText(this).apply {
        this.hint = hint
        setText(value)
        if (multi) {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_VARIATION_URI
            minLines = 2
        }
    }

    private fun toggle(s: String, on: Boolean, onChange: (Boolean) -> Unit) = SwitchCompat(this).apply {
        text = s
        isChecked = on
        setOnCheckedChangeListener { _, c -> onChange(c) }
        setPadding(0, dp(8), 0, dp(8))
    }

    private fun build() {
        root.removeAllViews()
        urlEdits.clear()

        root.addView(label("캠페인 도우미", 22f, true))

        // ----- 감시 -----
        root.addView(label("■ 새 기자단 감시", 16f, true))
        root.addView(toggle("감시 켜기", Store.watch) { on ->
            saveSettings()
            Store.watch = on
            if (on) {
                ContextCompat.startForegroundService(this, Intent(this, WatchService::class.java))
            } else {
                stopService(Intent(this, WatchService::class.java))
            }
        })
        for (s in Site.values()) root.addView(label("${s.label}: ${Store.status(s)}", 13f))
        root.addView(button("배터리 제한 해제 설정 열기") {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        })

        // ----- 목록 주소 -----
        root.addView(label("■ 기자단 목록 주소 (사이트에서 기자단만 모아 본 화면의 주소를 붙여넣기)", 14f, true))
        for (s in Site.values()) {
            root.addView(label(s.label))
            val e = edit("https://...", Store.listUrls(s), true)
            urlEdits[s] = e
            root.addView(e)
            root.addView(button("${s.label} 테스트 (지금 찾아보기)") { testSite(s) })
        }
        root.addView(label("찾을 단어 (쉼표로 구분)"))
        kwEdit = edit("기자단", Store.keywords).also { root.addView(it) }
        root.addView(label("확인 주기 (분, 1~60)"))
        intervalEdit = edit("5", Store.intervalMin.toString()).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
        }.also { root.addView(it) }

        // ----- 신청 설정 -----
        root.addView(label("■ 신청 설정", 16f, true))
        root.addView(label("신청 한마디 (글 쓰는 칸에 자동 입력)"))
        msgEdit = edit("신청 한마디", Store.message).also { root.addView(it) }
        root.addView(toggle("'예 / 가능' 질문은 자동으로 예 선택", Store.autoYes) { Store.autoYes = it })
        root.addView(label("※ 2차 활용 동의, 기간 내 포스팅 가능 같은 약속이 여기에 포함돼요.", 12f))
        root.addView(toggle("'추가선정' 체크박스 자동 체크", Store.extra) { Store.extra = it })
        root.addView(toggle("시험 모드 (채우기만 하고 제출 안 함)", Store.dryRun) { Store.dryRun = it })

        // ----- 계정 -----
        root.addView(label("■ 계정", 16f, true))
        val all = Store.accounts()
        for (s in Site.values()) {
            root.addView(label(s.label, 14f, true))
            for (a in all.filter { it.site == s }) root.addView(accountRow(a))
            root.addView(button("+ ${s.label} 계정 추가") { addAccount(s) })
        }

        // ----- 수동 -----
        root.addView(label("■ 주소로 바로 신청 화면 열기 (테스트용)", 16f, true))
        val manual = edit("캠페인 주소 붙여넣기", "")
        root.addView(manual)
        root.addView(button("이 주소로 열기") {
            val u = manual.text.toString().trim()
            val s = when {
                u.contains("reviewplace") -> Site.RP
                u.contains("seoulouba") -> Site.SO
                else -> null
            }
            if (s == null) {
                Toast.makeText(this, "리뷰플레이스/서울오빠 주소만 지원해요", Toast.LENGTH_SHORT).show()
            } else {
                startActivity(
                    Intent(this, ApplyActivity::class.java)
                        .putExtra("site", s.name)
                        .putExtra("url", u)
                        .putExtra("title", "수동 신청")
                        .putExtra("auto", false)
                )
            }
        })
    }

    private fun accountRow(a: Account): LinearLayout {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val cb = CheckBox(this).apply {
            text = a.name + if (a.cookies.isBlank()) "  (로그인 필요)" else "  (로그인됨)"
            isChecked = a.enabled
            setOnCheckedChangeListener { _, c ->
                val list = Store.accounts()
                list.firstOrNull { it.id == a.id }?.enabled = c
                Store.saveAccounts(list)
            }
        }
        row.addView(cb, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(button("로그인") {
            startActivity(Intent(this, LoginActivity::class.java).putExtra("id", a.id))
        })
        row.addView(button("삭제") {
            AlertDialog.Builder(this)
                .setMessage("${a.name} 계정을 앱에서 삭제할까요?")
                .setPositiveButton("삭제") { _, _ ->
                    Store.saveAccounts(Store.accounts().filter { it.id != a.id })
                    build()
                }
                .setNegativeButton("취소", null)
                .show()
        })
        return row
    }

    private fun addAccount(site: Site) {
        val et = EditText(this).apply { hint = "계정 이름 (예: ${site.label} 1)" }
        AlertDialog.Builder(this)
            .setTitle("${site.label} 계정 추가")
            .setView(et)
            .setPositiveButton("로그인하러 가기") { _, _ ->
                val list = Store.accounts()
                val name = et.text.toString().ifBlank { "${site.label} ${list.count { it.site == site } + 1}" }
                val acc = Account(UUID.randomUUID().toString(), site, name)
                list.add(acc)
                Store.saveAccounts(list)
                startActivity(Intent(this, LoginActivity::class.java).putExtra("id", acc.id))
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun saveSettings() {
        if (urlEdits.isEmpty()) return
        for ((s, e) in urlEdits) Store.setListUrls(s, e.text.toString())
        kwEdit?.let { Store.keywords = it.text.toString().ifBlank { "기자단" } }
        intervalEdit?.let { Store.intervalMin = (it.text.toString().toIntOrNull() ?: 5).coerceIn(1, 60) }
        msgEdit?.let { Store.message = it.text.toString() }
    }

    private fun testSite(site: Site) {
        saveSettings()
        Toast.makeText(this, "찾는 중…", Toast.LENGTH_SHORT).show()
        Thread {
            val msg = try {
                val list = Poller.fetch(this, site)
                if (list.isEmpty()) {
                    "기자단 글을 못 찾았어요.\n주소가 '기자단 목록' 화면이 맞는지, 찾을 단어가 맞는지 확인해보세요."
                } else {
                    "${list.size}개 찾음\n\n" + list.take(10).joinToString("\n\n") { "• ${it.title}\n${it.url}" }
                }
            } catch (e: Exception) {
                "오류: ${e.message}"
            }
            runOnUiThread {
                AlertDialog.Builder(this)
                    .setTitle("${site.label} 테스트")
                    .setMessage(msg)
                    .setPositiveButton("확인", null)
                    .show()
            }
        }.start()
    }
}
