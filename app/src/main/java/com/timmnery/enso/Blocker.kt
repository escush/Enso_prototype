package com.timmnery.enso

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import mozilla.components.concept.engine.webextension.InstallationMethod
import mozilla.components.concept.engine.webextension.WebExtension

/** 꼼꼼한 광고 차단. 공개 확장인 uBlock Origin을 설치하고, 설치한 뒤에는 자동으로 업데이트돼요. 가벼운 차단은 [Sieve]가 맡아요. */
class Blocker(private val core: Core) {
    enum class Status { UNKNOWN, OFF, INSTALLING, ON, FAILED }
    val status = MutableStateFlow(Status.UNKNOWN)
    private val local get() = core.local.value

    // ---- 앱을 막 켰을 때 ----
    // 엔진은 확장보다 페이지를 먼저 열 수 있어요. 그러면 첫 페이지에는 광고 차단 코드가 들어가지 않고, 유튜브 영상은 시작하지 않을 때가 있어요.
    private val asleep = setOf(ID, Boosts.ID).toMutableSet(); private val up = CompletableDeferred<Unit>()
    /** 엔진이 확장 하나를 준비했을 때. 이때부터는 확장이 다 켜지기 전이라도 엔진이 페이지를 붙잡아 둬요. 엔소의 도구가 이미 돌고 있으면 모두 준비된 거예요. */
    fun ready(id: String?) { if (id == null) asleep.clear() else asleep -= id; if (asleep.isEmpty()) up.complete(Unit) }
    /** 유튜브를 열기 전에 기다려야 하는지. */
    val sleepy get() = !up.isCompleted && status.value.let { it == Status.UNKNOWN || it == Status.ON } && local.adblock && local.ads.strong == true
    suspend fun wake() { withTimeoutOrNull(3_000 * SLOW) { up.await() }; up.complete(Unit) }

    fun ensure() = core.engine.listInstalledWebExtensions(
        onSuccess = { all ->
            val on = all.firstOrNull { it.id == ID }?.isEnabled()
            // 방법을 고를 수 있기 전부터 쓰던 사람은 쓰던 대로 둬요.
            if (local.ads.strong == null) core.browser.set { it.copy(ads = it.ads.copy(strong = on == true)) }
            // 0.16부터는 광고 차단이 기본이에요. 전에 꺼져 있던 사람도 한 번 켜 줘요. 그 뒤에 끄면 꺼진 채로 둬요.
            if ("ads" !in local.offered) core.browser.set { it.copy(offered = it.offered + "ads", adblock = true, ads = it.ads.copy(strong = on == true)) }
            when {
                on == true -> status.value = Status.ON
                on == null && local.adblock && local.ads.strong == true -> install()
                else -> { status.value = Status.OFF; if (on == false && local.light.not() && local.adblock) core.browser.set { it.copy(adblock = false) } }
            }
        },
        onError = { status.value = Status.FAILED },
    )

    fun want(on: Boolean, strong: Boolean = local.ads.strong == true) {
        core.browser.set { it.copy(adblock = on, ads = it.ads.copy(strong = strong)) }
        find { ext ->
            when {
                ext == null -> if (on && strong) install() else status.value = Status.OFF
                on && strong -> core.engine.enableWebExtension(ext, onSuccess = { status.value = Status.ON }, onError = { status.value = Status.FAILED })
                else -> core.engine.disableWebExtension(ext, onSuccess = { status.value = Status.OFF }, onError = { status.value = Status.FAILED })
            }
        }
    }

    /** 확장 화면에서 직접 켜거나 껐을 때. 둘이 함께 막으면 페이지가 깨질 수 있어서 하나만 써요. */
    fun turned(on: Boolean) {
        core.browser.set { if (on) it.copy(adblock = true, ads = it.ads.copy(strong = true)) else if (it.ads.strong == true) it.copy(adblock = false) else it }
        status.value = if (on) Status.ON else Status.OFF
    }

    /** 확장 화면에서 직접 지웠을 때. 다시 저절로 설치되지 않게 해요. */
    fun gone() = turned(false)

    private fun find(use: (WebExtension?) -> Unit) = core.engine.listInstalledWebExtensions(onSuccess = { all -> use(all.firstOrNull { it.id == ID }) }, onError = { use(null) })

    /** 실패하면 다음에 앱을 켤 때 다시 해 봐요. */
    private fun install() {
        status.value = Status.INSTALLING
        core.engine.installWebExtension(SOURCE, InstallationMethod.MANAGER, onSuccess = { core.updates(listOf(it)); status.value = Status.ON }, onError = { Log.w(it); status.value = Status.FAILED })
    }

    companion object {
        const val ID = "uBlock0@raymondhill.net"
        private const val SOURCE = "https://addons.mozilla.org/firefox/downloads/latest/ublock-origin/latest.xpi"
    }
}
