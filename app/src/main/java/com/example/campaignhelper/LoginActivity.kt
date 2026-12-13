package com.example.campaignhelper

import android.os.Bundle
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceRequest
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

/**
 * 사이트의 실제 로그인 화면에서 직접 로그인하면, 로그인 상태(쿠키)를 이 계정에 암호화해서 저장한다.
 * 비밀번호는 앱이 다루지 않는다.
 */
class LoginActivity : AppCompatActivity() {
    private lateinit var web: WebView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        val accId = intent.getStringExtra("id")
        val acc = Store.accounts().firstOrNull { it.id == accId }
        if (acc == null) {
            finish()
            return
        }

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val tip = TextView(this).apply {
            text = "[${acc.site.label}] ${acc.name}\n사이트에서 '로그인 유지'를 체크하고 로그인한 뒤, 아래 '로그인 완료'를 누르세요."
            setPadding(32, 24, 32, 24)
        }
        web = WebView(this)
        val done = Button(this).apply { text = "로그인 완료 → 저장" }
        root.addView(tip)
        root.addView(web, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(done)
        setContentView(root)

        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val s = request?.url?.scheme
                return s != "http" && s != "https"
            }
        }
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(web, true)
        // 이전 계정의 로그인 상태가 섞이지 않게 비우고 시작
        cm.removeAllCookies {
            WebStorage.getInstance().deleteAllData()
            web.loadUrl(acc.site.home)
        }

        done.setOnClickListener {
            val c = cm.getCookie(acc.site.home)
            if (c.isNullOrBlank()) {
                Toast.makeText(this, "로그인 정보가 없어요. 로그인부터 해주세요.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            cm.flush()
            val list = Store.accounts()
            list.firstOrNull { it.id == acc.id }?.cookies = c
            Store.saveAccounts(list)
            Toast.makeText(this, "저장했어요", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    override fun onDestroy() {
        if (::web.isInitialized) web.destroy()
        super.onDestroy()
    }
}
