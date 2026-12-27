package com.timmnery.enso

import android.Manifest
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.allViews
import androidx.lifecycle.lifecycleScope
import com.timmnery.enso.ui.Player
import com.timmnery.enso.ui.Sheet
import com.timmnery.enso.ui.Ui
import kotlinx.coroutines.launch
import mozilla.components.browser.state.state.content.DownloadState
import mozilla.components.concept.storage.Address
import mozilla.components.concept.storage.CreditCardEntry
import mozilla.components.concept.storage.Login
import mozilla.components.feature.downloads.DownloadsFeature
import mozilla.components.feature.downloads.manager.FetchDownloadManager
import mozilla.components.feature.prompts.PromptFeature
import mozilla.components.feature.prompts.address.AddressDelegate
import mozilla.components.feature.prompts.concept.AutocompletePrompt
import mozilla.components.feature.prompts.concept.SelectablePromptView
import mozilla.components.feature.prompts.creditcard.CreditCardDelegate
import mozilla.components.feature.prompts.login.LoginDelegate
import mozilla.components.feature.session.FullScreenFeature
import mozilla.components.feature.sitepermissions.SitePermissionsFeature
import mozilla.components.feature.sitepermissions.SitePermissionsRules
import mozilla.components.service.sync.logins.DefaultLoginValidationDelegate
import mozilla.components.support.base.feature.PermissionsFeature
import org.mozilla.geckoview.GeckoView

/** 웹페이지를 보여 주는 창이 함께 쓰는 것. 브라우저 화면([MainActivity])과 설치한 웹앱의 화면([Solo])이 있어요. */
abstract class Stage : AppCompatActivity() {
    lateinit var ui: Ui
        protected set
    protected lateinit var prompts: PromptFeature
    protected lateinit var downloads: DownloadsFeature
    protected lateinit var sites: SitePermissionsFeature
    protected lateinit var full: FullScreenFeature

    /** 이 주소를 보고 있는 탭. */
    abstract fun face(url: String): String?
    /** 시계 줄을 숨기고 쓰는 창이면 true. 전체 화면을 끝내도 다시 숨겨요. */
    protected open val bare get() = core.local.value.mine.clean
    /** 확장 프로그램과 페이지 도구에게 지금 보는 페이지가 어느 것인지 알려 줘요. */
    protected fun active(on: Boolean) { here()?.markActiveForWebExtensions(on) }
    /** 이 창에서 지금 보는 페이지. */
    protected abstract fun here(): mozilla.components.concept.engine.EngineSession?

    /** 화면을 꽉 채우려고 시계 줄을 숨겨요. 쓸어내리면 잠깐 보여요. */
    protected fun clean(on: Boolean) = WindowInsetsControllerCompat(window, window.decorView).run {
        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (on) hide(WindowInsetsCompat.Type.statusBars()) else show(WindowInsetsCompat.Type.statusBars())
    }

    /** 다른 엔소 창이 화면에 없으면 true. */
    protected val alone get() = shown == 0
    override fun onStart() { super.onStart(); shown++; if (::ui.isInitialized) front = ui }
    override fun onStop() { super.onStop(); shown--; if (::ui.isInitialized && front === ui) front = null }
    override fun onPause() { active(false); core.fills.left(); super.onPause() }
    companion object {
        private var shown = 0
        /** 지금 화면에 보이는 창. 웹앱에서 한 일의 알림이 엔소에도 뜨지 않게 해요. */
        var front: com.timmnery.enso.ui.Ui? = null; private set
    }

    /** 앱 잠금을 풀어요. */
    fun enter() = unlock(L("엔소 잠금 해제")) { core.guard.locked.value = false; if (core.browser.secret.value) core.guard.sealed.value = false }

    private fun asker(target: () -> PermissionsFeature) = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        target().onPermissionsResult(r.keys.toTypedArray(), r.values.map { if (it) 0 else -1 }.toIntArray())
    }
    private val promptAsk = asker { prompts }
    protected val downloadAsk = asker { downloads }
    private val siteAsk = asker { sites }

    protected var noticed: ((Boolean) -> Unit)? = null
    protected val noticeAsk = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> val done = noticed; noticed = null; done?.invoke(ok) }

    override fun onResume() { super.onResume(); active(true); core.fills.look(); core.fills.back(); core.page.press = { here()?.let(mozilla.components.browser.engine.gecko.PageView::touch) }; core.page.player = { ratio, url -> if (ratio != null) play(ratio, url) else unplay() } }

    /** [id]가 null이면 지금 고른 탭이에요. */
    protected fun prompts(id: String? = null) = PromptFeature(
        activity = this, store = core.store, customTabId = id, fragmentManager = supportFragmentManager, tabsUseCases = core.tabs,
        loginValidationDelegate = DefaultLoginValidationDelegate(core.logins),
        isLoginAutofillEnabled = { true }, isSaveLoginEnabled = { (id != null || !core.browser.secret.value) && core.local.value.safe.passwords }, loginDelegate = picker,
        creditCardValidationDelegate = core.wallet.check, isCreditCardAutofillEnabled = { core.local.value.safe.cards }, creditCardDelegate = cards,
        isAddressAutofillEnabled = { core.local.value.safe.addresses }, addressDelegate = places,
        isSuggestEmailMaskEnabled = { false }, isEmailMaskFeatureEnabled = { false },
        fileUploadsDirCleaner = core.uploads, onNeedToRequestPermissions = { promptAsk.launch(it) },
    )
    protected fun sites(id: String? = null) = SitePermissionsFeature(
        context = this, sessionId = id, storage = core.permissions, fragmentManager = supportFragmentManager, onNeedToRequestPermissions = { siteAsk.launch(it) },
        onShouldShowRequestPermissionRationale = { ActivityCompat.shouldShowRequestPermissionRationale(this, it) }, store = core.store, coroutineScope = lifecycleScope,
        sitePermissionsRules = rules(core.local.value),
        promptsStyling = SitePermissionsFeature.PromptsStyling(android.view.Gravity.BOTTOM, shouldWidthMatchParent = true),
    )

    /** 웹앱의 받기. 브라우저처럼 물어보고 받지만, 받은 다음에는 폰의 다른 앱으로 열어요. */
    protected fun loads(id: String) = DownloadsFeature(
        applicationContext, core.store, core.downloads, downloadFileUtils = core.downloadFiles, tabId = id, onNeedToRequestPermissions = { downloadAsk.launch(it) },
        downloadManager = FetchDownloadManager(applicationContext, core.store, DownloadService::class, notificationsDelegate = core.notifications),
        onDownloadStopped = { d, _, status -> when (status) {
            DownloadState.Status.COMPLETED -> core.scope.launch { val f = core.loads.tidy(d); core.browser.notes.tryEmit(Note(L("{0}을 받았어요", f.fileName ?: L("파일")), { core.downloadFiles.openFile(f.fileName, f.directoryPath, core.downloadFiles.getSafeContentType(f.fileName, f.contentType, null)) }, L("열기"))) }
            DownloadState.Status.FAILED -> core.browser.note(L("{0}을 받지 못했어요", d.fileName))
            else -> Unit
        } },
        customFirstPartyDownloadDialog = { d, same, ok, no, open ->
            val f = d.value; val name = f.fileName ?: L("파일")
            if (!core.local.value.mine.ask && same.value == null) ok.value(f) else ui.sheet = Sheet.Download(name, f.contentLength?.takeIf { it > 0 }?.let { core.sizes.formatSizeInBytes(it) }, same.value != null, { ok.value(f.copy(fileName = it)) }, null, { open.value() }, { no.value() })
        },
    )


    /** 사이트가 권한을 달라고 할 때의 기본 답. 영상 자동 재생은 접근성 설정에서 켜기 전까지 막아요. */
    protected fun rules(l: Local): SitePermissionsRules {
        val ask = SitePermissionsRules.Action.ASK_TO_ALLOW; val play = SitePermissionsRules.AutoplayAction.ALLOWED; val stop = SitePermissionsRules.AutoplayAction.BLOCKED
        return SitePermissionsRules(camera = ask, location = ask, notification = if (l.safe.notices) ask else SitePermissionsRules.Action.BLOCKED, microphone = ask,
            autoplayAudible = if (l.mine.auto && l.mine.loud) play else stop, autoplayInaudible = if (l.mine.auto) play else stop,
            persistentStorage = ask, mediaKeySystemAccess = ask, crossOriginStorageAccess = ask, localDeviceAccess = ask, localNetworkAccess = ask)
    }

    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (!prompts.onActivityResult(requestCode, data, resultCode)) super.onActivityResult(requestCode, resultCode, data)
    }

    fun window(flag: Int, on: Boolean) = if (on) window.addFlags(flag) else window.clearFlags(flag)

    fun fullscreen(on: Boolean) {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (on) hide(WindowInsetsCompat.Type.systemBars()) else show(WindowInsetsCompat.Type.systemBars())
        }
        ui.full = on
        // 화면이 돌 때 아직 그려지지 않은 자리가 하얗게 번쩍이지 않게, 전체 화면 동안에는 엔진의 바탕을 검게 해요.
        val ground = if (on) android.graphics.Color.BLACK else core.blank(if (core.dusk.value) true else core.local.value.dark)
        window.decorView.allViews.filterIsInstance<GeckoView>().forEach { it.session?.compositorController?.clearColor = ground }
        if (!on && bare) clean(true)
        window(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON, on || ui.awake)
    }

    fun leaveFullscreen() { if (ui.player != null) unplay() else full.onBackPressed() }


    /** 페이지가 영상을 화면 가득 띄웠어요. 옆으로 긴 영상이면 폰도 가로로 돌려요. 큰 화면은 안드로이드가 돌리지 않아서 그대로 둬요. */
    private fun play(ratio: Float, url: String) {
        val b = core.browser; val id = face(url) ?: return
        if (ui.player == null) fullscreen(true); ui.player = Player(id, ratio)
        if (turns && ratio > 1.05f) requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }
    /** 화면을 직접 돌릴 수 있는 크기인지. */
    val turns get() = resources.configuration.smallestScreenWidthDp < 600
    fun turn() { requestedOrientation = if (resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE }
    /** 플레이어를 끝내고 영상을 제자리에 돌려놔요. [pip]면 페이지 위의 작은 창으로 이어 봐요. */
    fun unplay(pip: Boolean = false) {
        if (ui.player == null) return
        core.page.tell("player", "off" to true, "pip" to pip); ui.player = null; fullscreen(false)
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    /** 이 주소를 다른 앱에서 열어요. */
    fun elsewhere(url: String, type: String? = null) {
        val view = Intent(Intent.ACTION_VIEW).apply { if (type != null) setDataAndType(android.net.Uri.parse(url), type) else data = android.net.Uri.parse(url); if (url.startsWith("content:")) addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        runCatching { startActivity(Intent.createChooser(view, null).putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(componentName))) }.onFailure { core.browser.note(L("열 수 있는 앱이 없어요")) }
    }

    /** 유튜브 주소를 유튜브 앱에서 열어요. 앱이 없으면 다른 앱을 골라요. */
    fun youtube(url: String) { runCatching { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).setPackage("com.google.android.youtube")) }.onFailure { elsewhere(url) } }

    /** 배경이 밝으면 시계와 배터리를 어둡게 그려요. */
    fun bars(dark: Boolean) = WindowCompat.getInsetsController(window, window.decorView).run { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark }

    fun notices() { if (android.os.Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != 0) noticeAsk.launch(Manifest.permission.POST_NOTIFICATIONS) }

    fun unlock(title: String = L("스페이스 잠금"), no: () -> Unit = {}, done: () -> Unit) {
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = done()
            override fun onAuthenticationError(code: Int, text: CharSequence) { if (code == BiometricPrompt.ERROR_NO_DEVICE_CREDENTIAL || code == BiometricPrompt.ERROR_NO_BIOMETRICS) core.browser.note(L("폰에 화면 잠금을 먼저 설정해 주세요")); no() }
        })
        prompt.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle(title).setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL).build())
    }

    private val picker = object : LoginDelegate {
        override val loginPickerView = Bar<Login> { ui.logins = it }
    }
    fun pick(login: Login) {
        fun fill() { picker.loginPickerView.selectablePromptListener?.onOptionSelect(login) }
        if (core.local.value.safe.askFill) unlock(L("비밀번호 채우기"), done = ::fill) else fill()
    }

    /** 카드. 고르면 지문을 확인한 다음에 넣어요. */
    private val cards = object : CreditCardDelegate {
        override val creditCardPickerView = Bar<CreditCardEntry> { ui.cards = it }
        override val onSelectCreditCard = {
            if (core.local.value.safe.askCard) unlock(L("카드 채우기"), { prompts.onBiometricResult(false) }) { prompts.onBiometricResult(true) } else prompts.onBiometricResult(true)
        }
    }
    fun pick(card: CreditCardEntry) { cards.creditCardPickerView.selectablePromptListener?.onOptionSelect(card) }

    private val places = object : AddressDelegate {
        override val addressPickerView = Bar<Address> { ui.places = it }
        override val onManageAddresses = { }
    }
    fun pick(address: Address) { places.addressPickerView.selectablePromptListener?.onOptionSelect(address); core.wallet.finish(address) }
}

/** 키보드 위에 고를 것을 띄우는 자리. 화면은 [Ui]가 그려요. */
private class Bar<T>(private val show: (List<T>) -> Unit) : AutocompletePrompt<T> {
    override var selectablePromptListener: SelectablePromptView.Listener<T>? = null
    override var isPromptDisplayed = false; private set
    override fun populate(options: List<T>) = show(options)
    override fun showPrompt() { isPromptDisplayed = true }
    override fun hidePrompt() { isPromptDisplayed = false; show(emptyList()) }
}
