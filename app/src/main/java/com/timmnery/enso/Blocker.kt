package com.timmnery.enso

import kotlinx.coroutines.flow.MutableStateFlow
import mozilla.components.concept.engine.webextension.InstallationMethod
import mozilla.components.concept.engine.webextension.WebExtension

/** 꼼꼼한 광고 차단. 공개 확장인 uBlock Origin을 설치하고, 설치한 뒤에는 자동으로 업데이트돼요. 가벼운 차단은 [Sieve]가 맡아요. */
class Blocker(private val core: Core) {
    enum class Status { UNKNOWN, OFF, INSTALLING, ON, FAILED }
    val status = MutableStateFlow(Status.UNKNOWN)
    private val local get() = core.local.value

    fun ensure() = core.engine.listInstalledWebExtensions(
        onSuccess = { all ->
            val on = all.firstOrNull { it.id == ID }?.isEnabled()
            // 방법을 고를 수 있기 전부터 쓰던 사람은 쓰던 대로 둬요.
            if (local.ads.strong == null && local.welcomed) core.browser.set { it.copy(ads = it.ads.copy(strong = it.adblock || on == true)) }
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
