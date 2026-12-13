package com.example.campaignhelper

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray

object Store {
    private lateinit var plain: SharedPreferences
    private lateinit var secure: SharedPreferences

    fun init(ctx: Context) {
        if (::plain.isInitialized) return
        val app = ctx.applicationContext
        plain = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
        secure = try {
            val key = MasterKey.Builder(app).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
            EncryptedSharedPreferences.create(
                app,
                "secure_accounts",
                key,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Exception) {
            app.getSharedPreferences("secure_accounts_fallback", Context.MODE_PRIVATE)
        }
    }

    // ---------- 계정 (로그인 쿠키는 암호화 저장) ----------
    fun accounts(): MutableList<Account> {
        val raw = secure.getString("accounts", "[]") ?: "[]"
        val arr = JSONArray(raw)
        return MutableList(arr.length()) { Account.fromJson(arr.getJSONObject(it)) }
    }

    fun saveAccounts(list: List<Account>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        secure.edit().putString("accounts", arr.toString()).apply()
    }

    // ---------- 목록 주소 ----------
    fun srcUrl(s: Src): String = plain.getString("src_${s.name}", s.defaultUrl) ?: s.defaultUrl
    fun setSrcUrl(s: Src, v: String) = plain.edit().putString("src_${s.name}", v.trim()).apply()
    fun srcOn(s: Src): Boolean = plain.getBoolean("srcon_${s.name}", true)
    fun setSrcOn(s: Src, v: Boolean) = plain.edit().putBoolean("srcon_${s.name}", v).apply()

    // ---------- 목록 화면 필터 ----------
    var fSite: Int
        get() = plain.getInt("f_site", 0)
        set(v) { plain.edit().putInt("f_site", v).apply() }
    var fPrice: Int
        get() = plain.getInt("f_price", 0)
        set(v) { plain.edit().putInt("f_price", v).apply() }
    var fSort: Int
        get() = plain.getInt("f_sort", 0)
        set(v) { plain.edit().putInt("f_sort", v).apply() }
    var showClosed: Boolean
        get() = plain.getBoolean("showClosed", false)
        set(v) { plain.edit().putBoolean("showClosed", v).apply() }

    // ---------- 설정 ----------
    var keywords: String
        get() = plain.getString("keywords", "기자단") ?: "기자단"
        set(v) { plain.edit().putString("keywords", v).apply() }

    var intervalMin: Int
        get() = plain.getInt("interval", 5)
        set(v) { plain.edit().putInt("interval", v).apply() }

    var message: String
        get() = plain.getString("message", "성실하게 활동하겠습니다. 잘 부탁드립니다.") ?: ""
        set(v) { plain.edit().putString("message", v).apply() }

    /** '예 / 가능' 같은 확인사항 질문에 자동으로 긍정 선택 */
    var autoYes: Boolean
        get() = plain.getBoolean("autoYes", true)
        set(v) { plain.edit().putBoolean("autoYes", v).apply() }

    /** '추가선정' 체크박스 자동 체크 */
    var extra: Boolean
        get() = plain.getBoolean("extra", true)
        set(v) { plain.edit().putBoolean("extra", v).apply() }

    /** 시험 모드: 채우기만 하고 제출(또는 취소)은 안 함 */
    var dryRun: Boolean
        get() = plain.getBoolean("dryRun", true)
        set(v) { plain.edit().putBoolean("dryRun", v).apply() }

    var watch: Boolean
        get() = plain.getBoolean("watch", false)
        set(v) { plain.edit().putBoolean("watch", v).apply() }

    // ---------- 신청 기록 (계정별) ----------
    fun applied(): MutableSet<String> =
        (plain.getStringSet("applied", emptySet()) ?: emptySet()).toMutableSet()

    fun markApplied(accId: String, url: String, on: Boolean) {
        val s = applied()
        val k = "$accId|$url"
        if (on) s.add(k) else s.remove(k)
        plain.edit().putStringSet("applied", HashSet(s)).apply()
    }

    // ---------- 감시 상태 ----------
    fun seen(s: Site): MutableSet<String> =
        (plain.getStringSet("seen_${s.name}", emptySet()) ?: emptySet()).toMutableSet()

    fun setSeen(s: Site, v: Set<String>) =
        plain.edit().putStringSet("seen_${s.name}", HashSet(v)).apply()

    fun seeded(s: Site): Boolean = plain.getBoolean("seeded2_${s.name}", false)
    fun setSeeded(s: Site) = plain.edit().putBoolean("seeded2_${s.name}", true).apply()

    fun status(s: Site): String = plain.getString("status_${s.name}", "아직 확인 전") ?: ""
    fun setStatus(s: Site, v: String) = plain.edit().putString("status_${s.name}", v).apply()
}
