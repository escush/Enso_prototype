package com.timmnery.enso.ui

import com.timmnery.enso.L
import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.util.Size as Pixels
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.timmnery.enso.Account
import com.timmnery.enso.core.PrefResult
import com.timmnery.enso.core.SyncResult
import java.util.concurrent.Executors
import kotlinx.coroutines.launch
import mozilla.components.concept.sync.SyncEngine
import mozilla.components.browser.state.selector.findCustomTab

@Composable
fun ConnectScreen() {
    val ui = LocalUi.current; val account = ui.core.account; val scope = rememberCoroutineScope(); val context = LocalContext.current; val b = ui.browser
    val view by account.view.collectAsState(); val login = watch { it.findCustomTab(Account.LOGIN) != null }
    var scan by remember { mutableStateOf(false) }; var wait by remember { mutableStateOf(false) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) scan = true else b.notes.tryEmit(com.timmnery.enso.Note(L("카메라를 허용해야 QR 코드를 찍을 수 있어요"), { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) }, L("설정"))) }
    fun begin(url: String?) { scan = false; if (com.timmnery.enso.BuildConfig.PREVIEW) { b.note(L("동기화는 아직 확인하고 있어서 이 파일에서는 잠가 뒀어요")); return }; wait = true; scope.launch { if (!account.login(url)) b.note(L("연결을 시작하지 못했어요. 인터넷을 확인해 주세요")); wait = false } }
    // 이 화면을 나가면 하다 만 로그인도 닫아요.
    DisposableEffect(Unit) { onDispose { account.closeLogin() } }
    when {
        login -> Frame(L("PC 젠과 연결")) { LoginPane(Modifier.fillMaxSize()) }
        scan -> Frame(L("QR 코드 찍기")) { Scanner(Account::isPairing, L("PC 화면의 QR 코드를 네모 안에 맞춰 주세요")) { begin(it) } }
        view.signedIn && !view.needsLogin -> Status()
        else -> Frame(L("PC 젠과 연결")) {
            val ink = LocalInk.current
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp)) {
                Label(if (view.needsLogin) L("연결이 끊겼어요. 다시 한 번 연결해 주세요.") else L("PC의 젠 화면에 나오는 QR 코드를 찍으면 연결돼요."), ink.cardText, size = 17.sp, weight = FontWeight.Medium, lines = 3)
                Spacer(Modifier.height(22.dp))
                Step(1, L("PC에서 젠을 열고 설정 → 동기화로 가세요"), L("모질라 계정이 없으면 거기서 무료로 만들 수 있어요."))
                Step(2, L("‘다른 기기 연결’을 누르세요"), L("화면에 QR 코드가 나와요."))
                Step(3, L("아래 버튼을 눌러 QR 코드를 찍으세요"), L("PC와 폰에서 한 번씩 확인을 누르면 끝나요."))
                Spacer(Modifier.height(18.dp))
                Button(if (wait) L("여는 중...") else L("QR 코드 찍기"), Modifier.fillMaxWidth(), enabled = !wait) { if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == 0) scan = true else camera.launch(Manifest.permission.CAMERA) }
                Spacer(Modifier.height(10.dp))
                Button(L("이메일과 인증번호로 로그인"), Modifier.fillMaxWidth(), strong = false, enabled = !wait) { begin(null) }
                Label(L("스페이스와 탭은 폰에서 암호로 잠근 뒤 모질라 서버에 올라가요. 서버에서는 내용을 볼 수 없어요. 비밀번호는 모질라 로그인 페이지에만 입력하고, 이 앱은 받지 않아요."), ink.cardFaint, Modifier.padding(top = 22.dp, bottom = 24.dp), size = 13.sp, lines = 6)
            }
        }
    }
}

@Composable
private fun Step(n: Int, title: String, sub: String) {
    val ink = LocalInk.current
    Row(Modifier.padding(bottom = 16.dp)) {
        Box(Modifier.size(28.dp).background(ink.cardSoft, CircleShape), Alignment.Center) { Label("$n", ink.cardText, size = 14.sp, weight = FontWeight.SemiBold) }
        Spacer(Modifier.width(14.dp)); Column { Label(title, ink.cardText, lines = 2); Label(sub, ink.cardFaint, size = 13.sp, lines = 2) }
    }
}

private val ENGINES = listOf(SyncEngine.Bookmarks to L("북마크"), SyncEngine.History to L("방문 기록"), SyncEngine.Passwords to L("비밀번호"), SyncEngine.CreditCards to L("카드"), SyncEngine.Addresses to L("주소"))

@Composable
private fun Status() {
    val ui = LocalUi.current; val account = ui.core.account; val ink = LocalInk.current; val view by account.view.collectAsState(); val side by ui.core.side.collectAsState(); val lib = side.library
    val scope = rememberCoroutineScope(); val b = ui.browser; val local by b.local.collectAsState(); var engines by remember(view.busy) { mutableStateOf(account.engines()) }
    val ago = side.lastSynced.takeIf { it > 0 }?.let { ((System.currentTimeMillis() - it) / 60_000).let { m -> when { m < 1 -> L("방금 맞췄어요"); m < 60 -> L("{0}분 전에 맞췄어요", m); m < 1440 -> L("{0}시간 전에 맞췄어요", m / 60); else -> L("{0}일 전에 맞췄어요", m / 1440) } } }
    Frame(L("동기화")) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().background(ink.cardSoft, RoundedCornerShape(20.dp)).padding(20.dp)) {
                Label(view.email ?: L("연결됨"), ink.cardText, size = 17.sp, weight = FontWeight.SemiBold)
                Label(if (view.busy) L("맞추는 중이에요") else view.error ?: when (view.result) {
                    SyncResult.NotSetUp -> L("PC 젠이 아직 한 번도 동기화하지 않았어요. PC에서 젠을 켜 두고 잠시 뒤 다시 눌러 주세요.")
                    SyncResult.Waiting -> L("PC 젠의 목록을 기다리고 있어요. PC에서 젠을 켜 두면 그 목록을 그대로 가져와요.")
                    SyncResult.SpacesOff -> L("PC 젠에서 사이드바 동기화가 꺼져 있어요. 아래에서 켜면 PC에서도 함께 켜져요.")
                    SyncResult.NeedsUpdate -> L("PC 젠이 더 새로운 방식을 쓰고 있어요. 이 앱을 업데이트해야 해요.")
                    else -> ago ?: L("아직 맞추지 않았어요")
                }, if (view.error != null) ink.danger else ink.cardFaint, Modifier.padding(top = 4.dp), size = 14.sp, lines = 4)
                if (view.result is SyncResult.Done || view.result == null) Label(L("스페이스 {0}개 · 탭 {1}개 · 폴더 {2}개", lib.spaces.size, lib.tabs.size, lib.folders.size), ink.cardFaint, size = 14.sp)
                Spacer(Modifier.height(16.dp))
                if (view.result == SyncResult.SpacesOff) Button(L("사이드바 동기화 켜기"), Modifier.fillMaxWidth(), enabled = !view.busy) { account.sync(turnOn = true, user = true) }
                else Button(L("지금 맞추기"), Modifier.fillMaxWidth(), enabled = !view.busy) { account.sync(user = true) }
            }
            Spacer(Modifier.height(10.dp))
            Item(L("고정하지 않은 탭도 맞추기"), L("PC와 폰에서 열어 둔 탭이 서로 보여요. 켜고 끄면 PC 젠에서도 함께 바뀌어요")) { Switch(side.syncsNormalTabs) { on -> account.update { it.copy(normalTabs = on) }; account.sync() } }
            Head(L("맞출 항목"))
            Label(L("PC 젠의 ‘동기화할 항목’과 같은 자리라서, 여기서 바꾸면 PC에서도 함께 바뀌어요"), ink.cardFaint, Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp), size = 13.sp, lines = 3)
            Item(L("설정"), when { !local.tune -> L("엔소와 젠의 설정을 따로 둬요"); view.prefs == PrefResult.OFF -> L("PC 젠에서 꺼져 있어요. 켜면 PC에서도 함께 켜져요"); view.prefs == PrefResult.WAITING -> L("PC 젠의 설정을 기다리고 있어요"); else -> L("탭, 링크, 검색, 언어 설정을 젠과 똑같이 맞춰요") }) {
                Switch(local.tune && view.prefs != PrefResult.OFF) { on -> b.set { it.copy(tune = on) }; if (on) account.sync(user = true, settings = true) else account.forget() }
            }
            ENGINES.forEach { (engine, name) -> Item(name) { Switch(engines[engine] ?: true) { on -> engines = engines + (engine to on); account.engine(engine, on) } } }
            Label(L("맞추는 내용은 모두 폰에서 암호로 잠근 뒤에 올려요. 모질라도 볼 수 없어요."), ink.cardFaint, Modifier.padding(horizontal = 20.dp, vertical = 12.dp), size = 13.sp, lines = 3)
            Item(L("이 폰의 연결 끊기"), L("탭과 스페이스는 폰에 그대로 남아요"), onClick = { ui.sheet = Sheet.Confirm(L("연결을 끊을까요?"), L("이 폰의 스페이스와 탭은 그대로 남고, PC와 더 이상 맞추지 않아요."), L("연결 끊기")) { scope.launch { account.logout() } } })
        }
    }
}

/** 주소창에서 쓰는 QR 스캔. 주소면 열고, 글이면 검색해요. */
@Composable
fun ScanScreen() {
    val ui = LocalUi.current; val context = LocalContext.current; var ok by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == 0) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) ok = true else { ui.browser.note(L("카메라를 허용해야 QR 코드를 찍을 수 있어요")); ui.screens.removeLastOrNull() } }
    LaunchedEffect(Unit) { if (!ok) camera.launch(Manifest.permission.CAMERA) }
    Frame(L("QR 스캔")) { if (ok) Scanner({ true }, L("QR 코드를 네모 안에 맞춰 주세요")) { ui.screens.clear(); ui.browser.go(it, newTab = true) } }
}

/** 카메라 화면. [ok]인 QR 코드만 받아들여요. */
@Composable
private fun Scanner(ok: (String) -> Boolean, hint: String, found: (String) -> Unit) {
    val activity = LocalActivity.current; val ui = LocalUi.current; val ink = LocalInk.current; val context = LocalContext.current
    val preview = remember { PreviewView(context) }; var other by remember { mutableStateOf(false) }; val done by rememberUpdatedState(found)
    DisposableEffect(Unit) {
        val work = Executors.newSingleThreadExecutor(); val main = ContextCompat.getMainExecutor(context); var provider: ProcessCameraProvider? = null; var over = false
        val reader = MultiFormatReader().apply { setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE), DecodeHintType.TRY_HARDER to true)) }
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (over) return@addListener
            runCatching {
                val eye = future.get(); provider = eye
                val look = Preview.Builder().build().also { it.surfaceProvider = preview.surfaceProvider }
                val size = ResolutionSelector.Builder().setResolutionStrategy(ResolutionStrategy(Pixels(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build()
                val read = ImageAnalysis.Builder().setResolutionSelector(size).setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build().also { a ->
                    a.setAnalyzer(work) { image -> val text = image.use { decode(reader, it) }; if (text != null) main.execute { if (!over) { if (ok(text)) { over = true; done(text) } else other = true } } }
                }
                eye.unbindAll(); eye.bindToLifecycle(activity, CameraSelector.DEFAULT_BACK_CAMERA, look, read)
            }.onFailure { ui.browser.note(L("카메라를 열지 못했어요")) }
        }, main)
        onDispose { over = true; provider?.unbindAll(); work.shutdown() }
    }
    Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color.Black), Alignment.Center) {
            AndroidView({ preview }, Modifier.fillMaxSize()); Box(Modifier.size(230.dp).border(3.dp, Color.White.copy(alpha = .9f), RoundedCornerShape(26.dp)))
        }
        Label(if (other) L("이 QR 코드는 젠 연결용이 아니에요. PC 젠의 설정 → 동기화 → ‘다른 기기 연결’에 나오는 것을 찍어 주세요.") else hint, if (other) ink.danger else ink.cardFaint, Modifier.padding(16.dp), size = 14.sp, lines = 3)
    }
}

private fun decode(reader: MultiFormatReader, image: ImageProxy): String? = runCatching {
    val p = image.planes[0]; val bytes = ByteArray(p.buffer.remaining()).also { p.buffer.get(it) }
    val source = PlanarYUVLuminanceSource(bytes, p.rowStride, image.height, 0, 0, image.width, image.height, false)
    // 어두운 화면에서는 흑백이 뒤집힌 코드가 나올 수 있어서 둘 다 봐요.
    runCatching { reader.decodeWithState(BinaryBitmap(HybridBinarizer(source))).text }.getOrElse { reader.reset(); reader.decodeWithState(BinaryBitmap(HybridBinarizer(source.invert()))).text }
}.also { reader.reset() }.getOrNull()
