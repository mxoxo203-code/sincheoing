package com.example.campaignhelper

import org.json.JSONObject

enum class Site(val label: String, val home: String) {
    RP("리뷰플레이스", "https://www.reviewplace.co.kr/"),
    SO("서울오빠", "https://www.seoulouba.co.kr/")
}

data class Account(
    val id: String,
    val site: Site,
    var name: String,
    var cookies: String = "",
    var enabled: Boolean = true
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("site", site.name)
        .put("name", name)
        .put("cookies", cookies)
        .put("enabled", enabled)

    companion object {
        fun fromJson(o: JSONObject): Account = Account(
            o.getString("id"),
            Site.valueOf(o.getString("site")),
            o.getString("name"),
            o.optString("cookies", ""),
            o.optBoolean("enabled", true)
        )
    }
}

data class Campaign(val site: Site, val title: String, val url: String)
