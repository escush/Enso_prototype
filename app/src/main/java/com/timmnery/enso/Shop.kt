package com.timmnery.enso

import com.timmnery.enso.core.*
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import mozilla.components.concept.engine.webextension.EnableSource
import mozilla.components.concept.engine.webextension.InstallationMethod
import mozilla.components.concept.engine.webextension.WebExtension
import mozilla.components.concept.fetch.Request

/** 확장 상점의 확장 하나. [phone]이 false면 만든 사람이 폰에서 된다고 표시하지 않은 확장이에요. */
class Ware(val id: String, val name: String, val about: String, val icon: String?, val file: String, val users: Long, val phone: Boolean) {
    /** 설명까지 붙은 긴 이름에서 이름만. */
    val short get() = name.substringBefore(" - ").substringBefore(": ").substringBefore(" (").trim().ifEmpty { name }
}

/** 폰에서 잘 되는 확장을 쓰임새별로 골라 둔 것. 모두 만든 사람이 안드로이드에서 된다고 표시한 확장이에요. */
class Rack(val name: String, val all: List<Pair<String, String>>)
val RACKS = listOf(
    Rack(L("광고·추적 막기"), listOf(
        Blocker.ID to L("광고와 추적을 막아요. 가볍고 가장 많이 써요"),
        "gdpr@cavi.au.dk" to L("쿠키 동의 창을 대신 처리해요"),
        "{74145f27-f039-47ce-a470-a662b129930a}" to L("주소에 붙은 추적 꼬리표를 떼어 내요"),
        "jid1-MnnxcxisBPnSXQ@jetpack" to L("여러 사이트에서 따라다니는 추적기를 막아요"),
    )),
    Rack(L("유튜브"), listOf(
        "sponsorBlocker@ajay.app" to L("영상 속 협찬 부분을 건너뛰어요"),
        "myallychou@gmail.com" to L("추천 영상과 쇼츠, 댓글을 숨겨요"),
        "{7b1bf0b6-a1b9-42b0-b75d-252036438bdc}" to L("늘 정해 둔 화질로 재생해요"),
        "control-panel-for-youtube@jbscript.dev" to L("보고 싶지 않은 부분을 골라서 꺼요"),
    )),
    Rack(L("편하게 보기"), listOf(
        "addon@darkreader.org" to L("모든 사이트를 어두운 색으로 봐요"),
        "{58c32ac4-0d6c-4d6f-ae2c-96aaf8ffcb66}" to L("구글 검색을 크롬에서와 같은 모습으로 봐요"),
        "{2e5ff8c8-32fe-46d0-9fc8-6b8986621f3c}" to L("이미지로 비슷한 이미지를 찾아요"),
        "leechblockng@proginosko.com" to L("정해 둔 시간에는 고른 사이트를 막아요"),
    )),
)

/** 폰에서 안 되는 PC 확장 대신 쓸 것. [id]가 있으면 폰용 확장이고, 없으면 [say]대로 엔소나 폰의 기능을 쓰면 돼요. */
class Swap(val id: String?, val say: String = "")
val SWAPS: Map<String, Swap> = buildMap {
    fun put(swap: Swap, vararg ids: String) = ids.forEach { put(it, swap) }
    put(Swap(Blocker.ID), "jid1-NIfFY2CA8fy1tg@jetpack", "jid1-q4sG8pYhq8KGHs@jetpack")
    put(Swap("jid1-MnnxcxisBPnSXQ@jetpack"), "jid1-ZAdIEUB7XOzOJw@jetpack")
    put(Swap("{3c6bf0cc-3ae2-42fb-9993-0d33104fdcaf}"), "enhancerforyoutube@maximerf.addons.mozilla.org")
    put(Swap("{f4961478-ac79-4a18-87e9-d2fb8c0442c4}"), "{7be2ba16-0f1e-4d93-9ebc-5164397477a9}")
    put(Swap(null, L("폰에서는 비밀번호 앱이 로그인 칸을 채워요")), "{446900e4-71c2-419f-a6a7-df9c091e268b}", "{d634138d-c276-4fc8-924b-40a0ea21d284}", "support@lastpass.com")
    put(Swap(null, L("엔소에 들어 있는 번역을 쓰면 돼요")), "{036a55b4-5e72-4d05-a06c-cba2dfcc134a}", "jid1-93WyvpgvxzGATw@jetpack", "simple-translate@sienori")
    put(Swap(null, L("메뉴의 ‘동영상’에서 영상을 받을 수 있어요")), "{b9db16a4-6edc-47ec-a1f4-b86292ed211d}")
    put(Swap(null, L("메뉴의 ‘전체 캡처’로 찍을 수 있어요")), "easyscreenshot@mozillaonline.com")
    put(Swap(null, L("스페이스마다 로그인을 따로 둘 수 있어요")), "@testpilot-containers", "@contain-facebook")
}

/** 확장 프로그램. 모질라 확장 상점에서 찾고, PC 젠의 목록을 가져와 똑같이 설치해요. */
class Shop(private val core: Core) {
    private val api = "https://addons.mozilla.org/api/v5/addons/search/"

    private suspend fun ask(query: String): List<Ware> = withContext(Dispatchers.IO) {
        val text = core.client.fetch(Request("$api?$query&type=extension&lang=ko", connectTimeout = 10L to TimeUnit.SECONDS, readTimeout = 15L to TimeUnit.SECONDS, cookiePolicy = Request.CookiePolicy.OMIT)).use { check(it.status in 200..299) { "HTTP ${it.status}" }; it.body.string() }
        Json.parseToJsonElement(text).jsonObject["results"]!!.jsonArray.mapNotNull { runCatching { ware(it.jsonObject) }.getOrNull() }
    }

    private fun ware(o: JsonObject): Ware {
        fun words(k: String): String { val v = o[k]; return (v as? JsonPrimitive)?.contentOrNull ?: (v as? JsonObject)?.let { m -> m.str("ko") ?: m.str(m.str("_default") ?: "en-US") ?: m.values.firstNotNullOfOrNull { (it as? JsonPrimitive)?.contentOrNull } } ?: "" }
        val now = o["current_version"]!!.jsonObject; val file = now["file"]!!.jsonObject; val phone = now.obj("compatibility")?.obj("android")
        return Ware(o.str("guid")!!, words("name"), words("summary").replace(Regex("<[^>]*>"), "").trim(), o.str("icon_url"), file.str("url")!!, (o["average_daily_users"] as? JsonPrimitive)?.longOrNull ?: 0,
            phone != null && phone.str("max").let { it == null || it == "*" || (it.substringBefore('.').toIntOrNull() ?: 0) >= 113 })
    }

    /** 폰에서 되는 확장만 찾아요. [all]이면 PC용도 함께 보여줘요. */
    suspend fun search(text: String, all: Boolean) = ask("app=${if (all) "firefox" else "android"}&page_size=40&q=${URLEncoder.encode(text, "UTF-8")}").filter { all || it.phone }.sortedBy { !it.phone }
    /** 골라 둔 확장과 PC용 대신 쓸 확장의 이름과 파일. */
    suspend fun racks() = find((RACKS.flatMap { r -> r.all.map { it.first } } + SWAPS.values.mapNotNull { it.id }).distinct())
    suspend fun picks() = ask("app=android&promoted=recommended&sort=users&page_size=20").filter { it.phone }
    suspend fun find(ids: List<String>): List<Ware> = ids.chunked(20).flatMap { some -> ask("page_size=50&guid=${URLEncoder.encode(some.joinToString(","), "UTF-8")}") }

    suspend fun mine(): List<WebExtension> = suspendCancellableCoroutine { c -> core.engine.listInstalledWebExtensions(onSuccess = { all -> c.resume(all.filter { !it.isBuiltIn() }.sortedBy { it.getMetadata()?.name?.lowercase() }) }, onError = { c.resume(emptyList()) }) }

    /** 설치하고 결과를 알려줘요. null이면 잘 됐어요. */
    suspend fun install(file: String): Throwable? = suspendCancellableCoroutine { c -> core.engine.installWebExtension(file, InstallationMethod.MANAGER, onSuccess = { ext -> core.updates(listOf(ext)); c.resume(null) }, onError = { Log.w(it); c.resume(it) }) }
    suspend fun remove(ext: WebExtension): Boolean = suspendCancellableCoroutine { c -> core.engine.uninstallWebExtension(ext, onSuccess = { c.resume(true) }, onError = { _, _ -> c.resume(false) }) }
    suspend fun turn(ext: WebExtension, on: Boolean): Boolean = suspendCancellableCoroutine { c ->
        if (on) core.engine.enableWebExtension(ext, EnableSource.USER, onSuccess = { c.resume(true) }, onError = { c.resume(false) }) else core.engine.disableWebExtension(ext, EnableSource.USER, onSuccess = { c.resume(true) }, onError = { c.resume(false) })
    }

    /** 한 번에 여러 개를 설치하는 동안에는 하나하나 묻지 않아요. 먼저 목록을 보여주고 허락을 받아요. */
    @Volatile var trusted: Set<String> = emptySet()
}
