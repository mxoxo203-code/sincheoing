package com.example.campaignhelper

import org.json.JSONObject

enum class Site(val label: String, val home: String) {
    RP("리뷰플레이스", "https://www.reviewplace.co.kr/"),
    SO("서울오빠", "https://www.seoulouba.co.kr/")
}

/** 캠페인 목록을 가져올 주소(출처). 설정에서 주소를 바꿀 수 있다. */
enum class Src(val site: Site, val label: String, val tag: String, val defaultUrl: String, val hint: String) {
    RP_TEXT(
        Site.RP, "리뷰플레이스 원고형", "",
        "https://www.reviewplace.co.kr/pr/?ct1=reporter&ct2=%EC%9B%90%EA%B3%A0%ED%98%95",
        "기자단 > 원고형 목록 주소"
    ),
    SO_2500(
        Site.SO, "서울오빠 2,500원", "2,500원",
        "https://www.seoulouba.co.kr/campaign/?q=&q1=&q2=&ar1=&ar2=&sort=&pt=2500",
        "서울오빠에서 2,500원 필터를 고른 목록 주소"
    ),
    SO_10000(
        Site.SO, "서울오빠 10,000원 이상", "10,000원 이상",
        "https://www.seoulouba.co.kr/campaign/?q=&q1=&q2=&ar1=&ar2=&sort=&pt=10000",
        "서울오빠에서 10,000원 이상 필터를 고른 목록 주소 (필터를 고른 뒤 주소창 주소를 붙여넣으면 가장 정확해요)"
    )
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

data class Campaign(
    val site: Site,
    val title: String,
    val url: String,
    val tag: String = "",
    val days: Int? = null,
    val dueText: String = "",
    val closed: Boolean = false
)
