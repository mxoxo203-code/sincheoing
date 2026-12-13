package com.example.campaignhelper

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.MenuItem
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
import androidx.core.content.ContextCompat
import java.util.UUID

/** 설정 화면: 계정 · 목록 주소 · 새 글 감시 · 신청 옵션 */
class MainActivity : AppCompatActivity() {
    private lateinit var root: LinearLayout
    private val urlEdits = mutableMapOf<Src, EditText>()
    private var kwEdit: EditText? = null
    private var intervalEdit: EditText? = null
    private var msgEdit: EditText? = null

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        title = "설정"
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(32))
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

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    // ---------- 작은 UI 도우미 ----------
    private fun section(s: String) = TextView(this).apply {
        text = s
        textSize = 17f
        setTypeface(null, Typeface.BOLD)
        setPadding(0, dp(22), 0, dp(4))
    }

    private fun label(s: String, size: Float = 14f, bold: Boolean = false) = TextView(this).apply {
        text = s
        textSize = size
        if (bold) setTypeface(null, Typeface.BOLD)
        setPadding(0, dp(6), 0, dp(2))
    }

    private fun button(s: String, onClick: () -> Unit) = Button(this).apply {
        text = s
        isAllCaps = false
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

        // ----- 계정 -----
        root.addView(section("계정"))
        root.addView(label("사이트 화면에서 직접 로그인('로그인 유지' 체크)하면 로그인 상태만 암호화 저장돼요. 비밀번호는 저장하지 않아요.", 12f))
        val all = Store.accounts()
        for (s in Site.values()) {
            root.addView(label(s.label, 14f, true))
            for (a in all.filter { it.site == s }) root.addView(accountRow(a))
            root.addView(button("+ ${s.label} 계정 추가") { addAccount(s) })
        }

        // ----- 목록 주소 -----
        root.addView(section("캠페인 목록 주소"))
        root.addView(label("사이트에서 원하는 필터(원고형, 2,500원 등)를 고른 뒤 주소창의 주소를 복사해 붙여넣으세요.", 12f))
        for (s in Src.values()) {
            root.addView(toggle("${s.label} 불러오기", Store.srcOn(s)) { Store.setSrcOn(s, it) })
            root.addView(label(s.hint, 12f))
            val e = edit("https://...", Store.srcUrl(s), true)
            urlEdits[s] = e
            root.addView(e)
        }
        root.addView(button("주소를 기본값으로 되돌리기") {
            AlertDialog.Builder(this)
                .setMessage("목록 주소를 모두 기본값으로 되돌릴까요?")
                .setPositiveButton("되돌리기") { _, _ ->
                    for (s in Src.values()) Store.setSrcUrl(s, s.defaultUrl)
                    build()
                }
                .setNegativeButton("취소", null)
                .show()
        })

        // ----- 신청 설정 -----
        root.addView(section("신청 설정"))
        root.addView(label("신청 한마디 (글 쓰는 칸에 자동 입력)"))
        msgEdit = edit("신청 한마디", Store.message).also { root.addView(it) }
        root.addView(toggle("'예 / 가능' 질문은 자동으로 예 선택", Store.autoYes) { Store.autoYes = it })
        root.addView(label("※ 2차 활용 동의, 기간 내 포스팅 가능 같은 약속이 여기에 포함돼요. 지킬 수 있을 때만 켜세요.", 12f))
        root.addView(toggle("'추가선정' 체크박스 자동 체크", Store.extra) { Store.extra = it })
        root.addView(toggle("시험 모드 (채우기만 하고 제출/취소 안 함)", Store.dryRun) { Store.dryRun = it })

        // ----- 새 글 감시 -----
        root.addView(section("새 글 알림 (감시)"))
        root.addView(toggle("감시 켜기", Store.watch) { on ->
            saveSettings()
            Store.watch = on
            if (on) {
                ContextCompat.startForegroundService(this, Intent(this, WatchService::class.java))
            } else {
                stopService(Intent(this, WatchService::class.java))
            }
        })
        for (s in Site.values()) root.addView(label("${s.label}: ${Store.status(s)}", 12f))
        root.addView(label("확인 주기 (분, 1~60)"))
        intervalEdit = edit("5", Store.intervalMin.toString()).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
        }.also { root.addView(it) }
        root.addView(label("목록을 읽을 때 참고할 단어 (쉼표로 구분)"))
        kwEdit = edit("기자단", Store.keywords).also { root.addView(it) }
        root.addView(button("배터리 제한 해제 설정 열기") {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        })

        // ----- 도구 -----
        root.addView(section("도구"))
        root.addView(label("캠페인 주소로 바로 신청 화면 열기 (테스트용)"))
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
        for ((s, e) in urlEdits) Store.setSrcUrl(s, e.text.toString())
        kwEdit?.let { Store.keywords = it.text.toString().ifBlank { "기자단" } }
        intervalEdit?.let { Store.intervalMin = (it.text.toString().toIntOrNull() ?: 5).coerceIn(1, 60) }
        msgEdit?.let { Store.message = it.text.toString() }
    }
}
