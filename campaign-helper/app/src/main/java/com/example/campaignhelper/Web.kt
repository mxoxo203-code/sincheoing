package com.example.campaignhelper

import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONTokener
import kotlin.coroutines.resume

fun unquoteJs(raw: String?): String = try {
    (JSONTokener(raw ?: "null").nextValue() as? String) ?: ""
} catch (e: Exception) {
    ""
}

/** 웹뷰에서 자바스크립트를 실행하고 문자열 결과를 돌려준다. (메인 스레드에서 호출) */
suspend fun WebView.evalJs(js: String, timeoutMs: Long = 6000): String = withTimeoutOrNull(timeoutMs) {
    suspendCancellableCoroutine<String> { c ->
        this@evalJs.evaluateJavascript(js) { raw -> if (c.isActive) c.resume(unquoteJs(raw)) }
    }
} ?: ""

/** 웹뷰의 로그인 상태를 지우고, 저장해둔 계정 쿠키로 바꿔 끼운다. */
suspend fun restoreSession(site: Site, cookies: String) {
    val cm = CookieManager.getInstance()
    suspendCancellableCoroutine<Unit> { c -> cm.removeAllCookies { if (c.isActive) c.resume(Unit) } }
    WebStorage.getInstance().deleteAllData()
    cookies.split(";").map { it.trim() }.filter { it.contains("=") }
        .forEach { cm.setCookie(site.home, "$it; Path=/") }
    cm.flush()
}
