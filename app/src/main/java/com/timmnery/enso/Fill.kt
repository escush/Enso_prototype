package com.timmnery.enso

import android.content.Context
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.os.SystemClock
import android.text.InputType
import android.util.SparseArray
import android.view.View
import android.view.ViewGroup
import android.view.ViewStructure
import android.view.autofill.AutofillManager
import android.view.autofill.AutofillValue
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.net.URI
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.mozilla.geckoview.Autofill
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView

/** 칸이 페이지에서 차지한 자리. 단위는 CSS 픽셀이에요. */
class Spot(o: JSONObject) {
    private val x = o.num("x"); private val y = o.num("y"); private val w = o.num("w"); private val h = o.num("h")
    private val vx = o.num("vx"); private val vy = o.num("vy"); private val sx = o.num("sx"); private val sy = o.num("sy"); private val ratio = o.num("ratio", 1f); private val top = o.optBoolean("top")
    /** 화면에서의 자리. 프레임 안의 칸은 프레임이 알려 준 자리로 계산해요. */
    fun screen(session: GeckoSession): RectF {
        val r = RectF(x, y, x + w, y + h)
        if (top) { r.offset(-vx, -vy); Matrix().also(session::getClientToScreenMatrix).mapRect(r) } else r.set((sx + x) * ratio, (sy + y) * ratio, (sx + x + w) * ratio, (sy + y + h) * ratio)
        return r
    }
    private companion object { fun JSONObject.num(k: String, usual: Float = 0f) = optDouble(k, usual.toDouble()).toFloat() }
}

/** 로그인 칸 하나. [kind]는 id나 pw예요. */
class Slot(val n: Int, val id: String, val name: String, val type: String, val auto: String, val hint: String, val kind: String, val w: Int, val h: Int)

/** 페이지에서 커서가 있는 로그인 양식. assets/extensions/enso/login.js가 찾아서 알려 줘요. 페이지에 적힌 값은 들어 있지 않아요. */
class Form(o: JSONObject) {
    val tab = o.optInt("tab"); val doc: String = o.optString("doc"); val origin: String = o.optString("origin")
    /** 커서가 있는 칸. */
    val on = o.optInt("on")
    /** 직접 눌렀는지, 아니면 페이지가 스스로 커서를 뒀는지. */
    val tap = o.optBoolean("tap")
    /** 로그인 화면이 확실한지, 가입 화면인지. */
    val sure = o.optBoolean("sure"); val sign = o.optBoolean("sign")
    var spot = Spot(o.getJSONObject("spot"))
    val slots = o.getJSONArray("fields").let { a -> (0 until a.length()).map(a::getJSONObject) }.filter { it.optString("kind").isNotEmpty() }
        .map { Slot(it.getInt("n"), it.optString("id"), it.optString("name"), it.optString("type"), it.optString("auto"), it.optString("hint"), it.getString("kind"), it.optDouble("w", 0.0).toInt(), it.optDouble("h", 0.0).toInt()) }
    /** 아이디부터 묻고 비밀번호는 다음 화면에서 묻는 사이트. */
    val first get() = sure && !sign && slots.none { it.kind == "pw" }
}

/** 폰에서 쓰는 비밀번호 앱. */
class Helper(val id: String, val name: String)

/** 비밀번호 앱으로 채우기가 마지막에 어디까지 왔는지. */
enum class Step { NONE, SHOWN, EMPTY, GOT, DONE, LOST }

/**
 * 폰의 비밀번호 앱(1Password 등)과 주고받은 일을 지켜봐요. 받은 값은 기억하지 않아요.
 *
 * 1Password는 자기가 모르는 브라우저에는 사이트에 맞춘 로그인 정보를 보내지 않을 수 있어요. 그럴 때는 사이트 주소를 빼고,
 * 일반 앱의 로그인 칸처럼 보이게 바꿔서 사용자가 직접 고른 것을 받아요.
 *
 * @param ways 비밀번호 앱마다 정해 둔 방식: site(사이트 주소를 알려 줌), app(일반 앱처럼)
 */
class Fills(
    private val app: Context, private val scope: CoroutineScope, private val ways: () -> Map<String, String>, private val keep: (String, String) -> Unit,
    private val say: (String) -> Unit, private val put: suspend (form: Form, values: Map<Int, String>, secret: String?) -> Put?, private val next: suspend (form: Form, secret: String) -> Boolean,
) {
    /** 채운 결과. [left]는 채우지 못한 칸 수, [open]은 비밀번호를 아직 못 썼는지. */
    class Put(val left: Int, val open: Boolean)

    val helper = MutableStateFlow<Helper?>(null)
    val step = MutableStateFlow(Step.NONE)
    /** 엔소에서 패스키를 만들고 쓸 수 있는지. 안드로이드 14부터, 비트워든이 있을 때예요. */
    val passkeys = MutableStateFlow(false)
    /** 방식을 바꿨으니 목록을 다시 띄워 달라는 말. */
    val retry = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val plain get() = helper.value?.let { ways()[it.id] } == "app"
    private var asked = 0L; private var away = false; private var count = 0; private var waiting: Job? = null
    /** 엔소가 화면 맨 앞에 있는지. 비밀번호 앱의 확인 화면이 떠 있으면 false예요. */
    private val here = MutableStateFlow(true)
    /** 지금 화면에 있는 페이지들. 나눠 보기나 글랜스면 여러 개예요. */
    val panes = mutableSetOf<Fill>()
    /** 다음 화면의 비밀번호 칸을 기다리는 일. */
    private var held: Job? = null; private var site = ""

    /** 폰 설정에서 고른 비밀번호 앱을 다시 확인해요. */
    fun look() { scope.launch {
        helper.value = withContext(Dispatchers.IO) { find() }
        passkeys.value = Build.VERSION.SDK_INT >= 34 && app.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_CREDENTIALS) && has(BEST)
    } }
    private fun find(): Helper? {
        if (Build.VERSION.SDK_INT < 28) return null
        val id = try { app.getSystemService(AutofillManager::class.java)?.autofillServiceComponentName?.packageName } catch (e: RuntimeException) { null } ?: return null
        val name = try { app.packageManager.run { getApplicationLabel(getApplicationInfo(id, 0)).toString() } } catch (e: android.content.pm.PackageManager.NameNotFoundException) { id }
        return Helper(id, name)
    }

    private val watch = object : AutofillManager.AutofillCallback() {
        override fun onAutofillEvent(view: View, virtualId: Int, event: Int) { if (view is Fill && event == EVENT_INPUT_SHOWN) step.value = Step.SHOWN }
    }
    fun listen(manager: AutofillManager) { manager.registerCallback(watch) }

    /** 페이지에서 로그인 칸 소식이 왔어요. */
    fun heard(o: JSONObject) {
        if (helper.value == null) return
        if (o.optString("type") != "login") { panes.forEach { it.heard(o) }; return }
        val f = Form(o); if (f.slots.none { it.n == f.on }) return
        // 방금 고른 로그인 정보의 비밀번호를 넣을 차례면 목록을 또 띄우지 않아요.
        if (!f.tap && held?.isActive == true && f.origin == site && f.slots.any { it.kind == "pw" }) return
        (panes.firstOrNull { it.hasFocus() } ?: panes.singleOrNull())?.show(f)
    }

    /** 비밀번호 앱이 로그인 칸을 읽어 갔어요. */
    fun asked() { asked = SystemClock.elapsedRealtime() }
    /** 로그인 칸을 떠났어요. */
    fun quit() { if (!away) asked = 0 }
    /** 비밀번호 앱의 확인 화면 같은 것이 엔소를 가렸어요. */
    fun left() { here.value = false; waiting?.cancel(); away = away || asked != 0L && SystemClock.elapsedRealtime() - asked < 180_000 }
    fun back() {
        here.value = true; if (!away) return
        val before = count; waiting = scope.launch { delay(3000); away = false; if (count == before) none() }
    }
    private fun none() {
        step.value = Step.EMPTY
        val h = helper.value ?: return
        if (h.id !in PICKY || ways()[h.id] != null) return
        keep(h.id, "app"); say(L("{0}에서 받은 로그인 정보가 없어서 방식을 바꿨어요. 다시 골라 보세요", h.name)); retry.tryEmit(Unit)
    }

    /** 고른 로그인 정보를 받았어요. 엔소로 돌아온 뒤 페이지에 넣고, 비밀번호를 다음 화면에서 묻는 사이트면 그 칸이 나올 때까지 잠깐 들고 있어요. */
    fun got(form: Form, values: Map<Int, String>, secret: String?) {
        count++; away = false; waiting?.cancel(); held?.cancel(); step.value = Step.GOT
        helper.value?.let { if (ways()[it.id] == null) keep(it.id, "site") }
        val mine = count; site = form.origin
        held = scope.launch {
            withTimeoutOrNull(2_500) { here.first { it } }; delay(120)
            val r = put(form, values, secret); if (mine == count) step.value = if (r != null && r.left == 0) Step.DONE else Step.LOST
            if (r?.open == true && secret != null) withTimeoutOrNull(HOLD) { while (!next(form, secret)) delay(50) }?.also { panes.forEach(Fill::hide) }
        }
    }

    /** 권장하는 비밀번호 앱이 폰에 있는지. */
    fun has(id: String) = try { app.packageManager.getPackageInfo(id, 0); true } catch (e: android.content.pm.PackageManager.NameNotFoundException) { false }

    companion object {
        /** 비트워든. 모르는 브라우저도 사용자가 직접 믿기로 하면 패스키까지 보내 줘요. */
        const val BEST = "com.x8bit.bitwarden"
        /** 아는 브라우저에만 값을 보내는 앱. */
        private val PICKY = setOf("com.onepassword.android", "com.agilebits.onepassword")
        /** 비밀번호를 들고 기다리는 시간. 지나면 잊어요. */
        const val HOLD = 25_000L
    }
}

/**
 * 페이지를 감싸고, 그 안의 로그인 칸을 폰의 비밀번호 앱에 보여 줘요.
 *
 * 엔진도 로그인 칸을 알려 주지만 비밀번호 칸이 있는 양식만 알려 주고 칸의 순서도 뒤섞여 있어서, 칸은 login.js가 찾은 것을 써요.
 * 엔진에서는 로그인을 마쳤다는 소식만 받아서, 비밀번호 앱이 새 로그인을 저장할지 물어볼 수 있게 해요.
 */
class Fill(context: Context, private val fills: Fills) : FrameLayout(context), Autofill.Delegate {
    private var now: GeckoSession? = null
    /** 커서가 있는 양식과, 비밀번호 앱에 마지막으로 보여 준 양식과 그 첫 칸의 번호. */
    private var form: Form? = null
    private var sent: Form? = null; private var base = 0
    /** 목록을 띄운 자리. 띄우지 않았으면 null이에요. */
    private var at: Rect? = null
    private var soon: Job? = null
    private var life: CoroutineScope? = null
    private val manager: AutofillManager? by lazy { context.getSystemService(AutofillManager::class.java) }

    init { importantForAutofill = IMPORTANT_FOR_AUTOFILL_YES }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); fills.panes += this; life = MainScope().also { it.launch { fills.retry.collect { form?.let(::show) } } } }
    override fun onDetachedFromWindow() { fills.panes -= this; hide(); life?.cancel(); life = null; super.onDetachedFromWindow() }

    /** 화면에 그리는 페이지가 바뀌면 불러요. */
    fun attach() {
        val g = gecko(this); g?.autofillEnabled = false
        for (i in 0 until childCount) getChildAt(i).importantForAutofill = IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        val s = g?.session; if (s !== now) { hide(); form = null; sent = null }
        now?.takeIf { it !== s && it.autofillDelegate === this }?.autofillDelegate = null
        now = s; if (s != null && s.autofillDelegate !== this) s.autofillDelegate = this
    }

    // ---- 목록 띄우기 ----

    /** 로그인 칸에 커서가 왔어요. 누른 칸이면 늘, 저절로 커서가 간 칸은 로그인 화면이 확실할 때만 목록을 띄워요. */
    fun show(f: Form) {
        hide(); form = f; if (!f.tap && !f.sure) return
        // 키보드가 올라오면서 칸이 움직이니까, 다 올라온 뒤의 자리에 띄워요.
        soon = life?.launch { delay(if (ViewCompat.getRootWindowInsets(this@Fill)?.isVisible(WindowInsetsCompat.Type.ime()) == true) 60 else 380); open() }
    }
    fun hide() { soon?.cancel(); if (at != null) { at = null; tell { it.notifyViewExited(this, number()) }; fills.quit() } }

    fun heard(o: JSONObject) {
        val f = form?.takeIf { it.doc == o.optString("doc") } ?: return
        when (o.optString("type")) {
            "loginMoved" -> { f.spot = Spot(o.getJSONObject("spot")); move() }
            "loginTyped", "loginAway" -> hide()
            "loginOff" -> { hide(); form = null }
        }
    }

    private fun number() = base + (sent?.slots?.indexOfFirst { it.n == sent?.on } ?: 0)
    private fun rect(f: Form): Rect? {
        val s = now ?: return null; val me = IntArray(2).also(::getLocationOnScreen); val r = Rect().also(f.spot.screen(s)::roundOut)
        // 자리를 잘못 알았더라도 목록은 늘 페이지 안에 떠요.
        r.left = r.left.coerceIn(me[0], max(me[0], me[0] + width - 1)); r.top = r.top.coerceIn(me[1], max(me[1], me[1] + height - 1)); r.right = r.right.coerceIn(r.left + 1, max(r.left + 1, me[0] + width)); r.bottom = r.bottom.coerceIn(r.top + 1, max(r.top + 1, me[1] + height))
        return r
    }
    /** 직접 부른 것으로 알려야 목록이 칸 아래에 떠요. 그냥 알리면 키보드 위에 보내는데, 이 화면에는 키보드의 짝이 되는 칸이 없어서 보이지 않아요. */
    private fun open() {
        val f = form ?: return; val r = rect(f) ?: return
        sent = f; base = last; last += f.slots.size + 1; at = r
        tell { it.cancel(); fills.listen(it); it.requestAutofill(this, number(), r) }
    }
    /** 페이지가 움직였으면 이미 받은 목록을 새 자리로 옮겨요. */
    private fun move() {
        val old = at ?: return; val r = rect(sent?.takeIf { it === form } ?: return) ?: return; val far = 12 * resources.displayMetrics.density
        if (abs(r.left - old.left) < far && abs(r.top - old.top) < far && abs(r.width() - old.width()) < far) return
        at = r; tell { it.notifyViewExited(this, number()); it.notifyViewEntered(this, number(), r) }
    }

    // ---- 비밀번호 앱에 보여 줄 모습 ----

    override fun onProvideAutofillVirtualStructure(structure: ViewStructure, flags: Int) {
        val f = sent?.takeIf { at != null } ?: return; fills.asked()
        val plain = fills.plain; val more = f.first && fills.helper.value?.id == Fills.BEST
        structure.setClassName("android.view.ViewGroup"); structure.childCount = f.slots.size + if (more) 1 else 0
        if (!plain) { structure.setWebDomain(f.origin); structure.setHtmlInfo(structure.newHtmlInfoBuilder("form").build()) }
        f.slots.forEachIndexed { i, s -> slot(structure.newChild(i), base + i, s, f, plain) }
        // 비밀번호를 다음 화면에서 묻는 사이트에서도 한 번에 받아 두려고, 비밀번호 칸이 아래에 있는 것처럼 알려요.
        if (more) slot(structure.newChild(f.slots.size), base + f.slots.size, f.slots[0].run { Slot(0, "password", "password", "password", "current-password", "", "pw", w, h) }, f, plain)
    }

    /** [plain]이면 사이트 주소와 웹페이지 정보를 빼고, 앱의 로그인 칸처럼 알려 줘요. */
    private fun slot(v: ViewStructure, id: Int, s: Slot, f: Form, plain: Boolean) {
        v.setAutofillId(autofillId, id); v.setId(id, null, null, null); v.setClassName("android.widget.EditText"); v.setAutofillType(View.AUTOFILL_TYPE_TEXT); v.setAutofillValue(AutofillValue.forText(""))
        v.setDimens(0, 0, 0, 0, s.w, s.h); v.setEnabled(true); v.setFocusable(true); v.setFocused(s.n == f.on); v.setVisibility(View.VISIBLE)
        if (s.hint.isNotEmpty()) v.setHint(s.hint)
        val (hint, kind) = when {
            s.kind == "pw" -> View.AUTOFILL_HINT_PASSWORD to if (plain) InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            s.type == "email" -> View.AUTOFILL_HINT_EMAIL_ADDRESS to InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            else -> View.AUTOFILL_HINT_USERNAME to if (plain) InputType.TYPE_TEXT_VARIATION_NORMAL else InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT
        }
        v.setAutofillHints(arrayOf(hint)); v.setInputType(InputType.TYPE_CLASS_TEXT or kind)
        if (plain) return
        v.setWebDomain(f.origin)
        v.setHtmlInfo(v.newHtmlInfoBuilder("input").apply { listOf("type" to s.type, "id" to s.id, "name" to s.name, "autocomplete" to s.auto, "placeholder" to s.hint).forEach { (k, x) -> if (x.isNotEmpty()) addAttribute(k, x) } }.build())
    }

    override fun autofill(values: SparseArray<AutofillValue>) {
        val f = sent ?: return; val put = mutableMapOf<Int, String>(); var secret: String? = null
        for (i in 0 until values.size()) {
            val text = values.valueAt(i).takeIf { it.isText }?.textValue?.toString()?.takeIf { it.isNotEmpty() } ?: continue; val n = values.keyAt(i) - base
            if (n == f.slots.size) secret = text else f.slots.getOrNull(n)?.let { put[it.n] = text }
        }
        if (put.isEmpty() && secret == null) return
        at = null; soon?.cancel(); fills.got(f, put, secret)
    }

    override fun isVisibleToUserForAutofill(virtualId: Int) = true

    // ---- 로그인을 마치면 비밀번호 앱이 저장할지 물어볼 수 있게 해요 ----
    private fun tell(what: (AutofillManager) -> Unit) { val m = manager ?: return; try { what(m) } catch (e: SecurityException) { /* 업무용 프로필처럼 막힌 곳이에요. */ } }
    private fun Autofill.Node.each(): Sequence<Autofill.Node> = sequence { yield(this@each); children.forEach { yieldAll(it.each()) } }
    override fun onSessionCommit(session: GeckoSession, node: Autofill.Node, data: Autofill.NodeData) {
        val f = sent?.takeIf { session === now } ?: return; val s = session.autofillSession; val left = f.slots.toMutableList(); var any = false
        for (n in s.root.each().filter { it.tag == "input" && host(it.domain) == host(f.origin) }) {
            val text = s.dataFor(n).value.orEmpty(); if (text.isEmpty()) continue
            val i = left.firstOrNull { it.type == n.getAttribute("type").orEmpty().ifEmpty { "text" }.lowercase() && it.id == n.getAttribute("id").orEmpty() && it.name == n.getAttribute("name").orEmpty() } ?: continue
            left -= i; any = true; tell { it.notifyValueChanged(this, base + f.slots.indexOf(i), AutofillValue.forText(text)) }
        }
        sent = null; at = null; if (any) tell { it.commit() }
    }

    companion object {
        /** 칸 번호는 앱이 켜져 있는 동안 겹치지 않아요. */
        private var last = 1
        private fun host(url: String) = try { URI(if ("://" in url) url else "https://$url").host.orEmpty() } catch (e: java.net.URISyntaxException) { "" }
    }
}

fun gecko(v: View): GeckoView? = if (v is GeckoView) v else (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { gecko(g.getChildAt(it)) } }
