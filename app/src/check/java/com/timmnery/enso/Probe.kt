package com.timmnery.enso

import android.app.Activity
import android.app.Application
import android.content.ContentProvider
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import java.lang.ref.WeakReference

/** 화면에 보이는 글자와 버튼의 자리를 알려주는 시험용 도우미. */
class Probe : ContentProvider(), Application.ActivityLifecycleCallbacks {
    private var top = WeakReference<Activity>(null)
    companion object { var me: Probe? = null }
    override fun onCreate(): Boolean { me = this; (context!!.applicationContext as? Application ?: return true).registerActivityLifecycleCallbacks(this); return true }

    fun ui(): String { val out = StringBuilder(); top.get()?.window?.decorView?.let { look(it, out) }; return out.toString() }
    private fun look(v: View, out: StringBuilder) {
        if (v.visibility != View.VISIBLE) return
        if (v is RootForTest) { val at = IntArray(2).also(v::getLocationOnScreen); walk(v.semanticsOwner.unmergedRootSemanticsNode, at, out) }
        if (v is ViewGroup) for (i in 0 until v.childCount) look(v.getChildAt(i), out)
    }
    private fun walk(n: SemanticsNode, at: IntArray, out: StringBuilder) {
        val c = n.config; val b = n.boundsInRoot
        val t = c.getOrNull(SemanticsProperties.EditableText)?.text?.ifEmpty { null } ?: c.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text } ?: c.getOrNull(SemanticsProperties.ContentDescription)?.joinToString("")
        if (!t.isNullOrBlank() && b.width > 0 && b.height > 0) out.append("${b.left.toInt() + at[0]},${b.top.toInt() + at[1]},${b.right.toInt() + at[0]},${b.bottom.toInt() + at[1]}|${t.replace('\n', ' ').replace('|', '/')}¦")
        n.children.forEach { walk(it, at, out) }
    }

    override fun onActivityResumed(a: Activity) { top = WeakReference(a) }
    override fun onActivityCreated(a: Activity, b: Bundle?) = Unit
    override fun onActivityStarted(a: Activity) = Unit
    override fun onActivityPaused(a: Activity) = Unit
    override fun onActivityStopped(a: Activity) = Unit
    override fun onActivitySaveInstanceState(a: Activity, b: Bundle) = Unit
    override fun onActivityDestroyed(a: Activity) = Unit
    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = null
    override fun getType(u: Uri) = null
    override fun insert(u: Uri, v: ContentValues?) = null
    override fun delete(u: Uri, s: String?, a: Array<String>?) = 0
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
}

/** adb에서 물어보면 화면의 글자를 답하고, 시키면 떠 있는 알림을 누르거나(-a press --es t 제목) 이름에 그 글자가 든 엔진 프로세스를 끄거나(-a cut --es t extension) 그 주소를 웹앱으로 열어요(-a app --es t 주소). */
class Ask : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        // 폰이 메모리가 모자라서 확장이 도는 자리만 내렸을 때를 흉내 내요. 앱 자신은 끄지 않아요.
        if (i.action == "cut") {
            val all = c.getSystemService(android.app.ActivityManager::class.java).runningAppProcesses.orEmpty().filter { it.pid != android.os.Process.myPid() }
            val hit = all.filter { i.getStringExtra("t").orEmpty() in it.processName.substringAfter(':', "") }.takeIf { !i.getStringExtra("t").isNullOrEmpty() }.orEmpty()
            hit.forEach { android.os.Process.killProcess(it.pid) }; resultData = if (hit.isEmpty()) "없음: " + all.joinToString { it.processName } else "껐음: " + hit.joinToString { it.processName }; return
        }
        // 로그인 창 같은 것을 우리 시험 페이지로 볼 수 있게, 안전한 연결이 아닌 주소도 웹앱으로 넣고 열어요. 홈 화면에는 놓지 않아요.
        if (i.action == "app") {
            val url = i.getStringExtra("t") ?: return; val app = WebApp(WebApp.key(url), "시험 앱", url, url.substringBeforeLast('/') + "/", at = System.currentTimeMillis())
            c.core.apps.add(app); c.core.apps.open(app, c.applicationContext); resultData = "열었음: ${app.id}"; return
        }
        // 속도를 잴 때: 카메라로 찍은 것만큼 큰 사진을 만들어 시작 페이지의 배경으로 둬요.
        if (i.action == "photo") {
            val b = android.graphics.Bitmap.createBitmap(4000, 3000, android.graphics.Bitmap.Config.ARGB_8888); val k = android.graphics.Canvas(b); val p = android.graphics.Paint(); val r = java.util.Random(3)
            repeat(6000) { p.color = r.nextInt() or (0xFF shl 24); k.drawCircle(r.nextInt(4000).toFloat(), r.nextInt(3000).toFloat(), 20f + r.nextInt(90), p) }
            val from = java.io.File(c.cacheDir, "photo.jpg"); from.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }; b.recycle()
            c.core.browser.set { it.copy(mine = it.mine.copy(tab = "page", home = it.mine.home.copy(parts = listOf("clock", "search"), back = "photo", at = System.currentTimeMillis()))) }
            // 고른 사진을 저장하는 길을 그대로 지나가고, 예전 방법과 지금 방법으로 푸는 시간을 재요. 세워 찍은 사진도 바로 서는지 봐요.
            val m = c.resources.displayMetrics; val w = m.widthPixels; val h = m.heightPixels; val f = java.io.File(c.filesDir, "home.jpg"); val side = java.io.File(c.cacheDir, "side.jpg")
            fun took(go: () -> Unit): List<Long> = List(5) { val s = System.nanoTime(); go(); (System.nanoTime() - s) / 1_000_000 }
            fun size(x: java.io.File) = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true; android.graphics.BitmapFactory.decodeFile(x.path, this) }.let { "${it.outWidth}x${it.outHeight}" }
            android.media.ExifInterface(from.path).apply { setAttribute(android.media.ExifInterface.TAG_ORIENTATION, "6"); saveAttributes() }; com.timmnery.enso.ui.keep(c, Uri.fromFile(from), side, maxOf(w, h))
            android.media.ExifInterface(from.path).apply { setAttribute(android.media.ExifInterface.TAG_ORIENTATION, "1"); saveAttributes() }; com.timmnery.enso.ui.keep(c, Uri.fromFile(from), f, maxOf(w, h))
            resultData = "화면 ${w}x$h 저장 ${size(f)} 세워 찍은 것 ${size(side)} / 예전 ${took { android.graphics.BitmapFactory.decodeFile(from.path) }} / 지금 ${took { com.timmnery.enso.ui.unfold(f, w, h) }} / 예전에 저장한 사진 ${took { com.timmnery.enso.ui.unfold(from, w, h) }}"; return
        }
        // 속도를 잴 때: 고정한 탭을 많이 넣어요(-a many --es t 200).
        if (i.action == "many") {
            val n = i.getStringExtra("t")?.toIntOrNull() ?: 200; val b = c.core.browser; val at = b.space
            b.edit { l -> (1..n).fold(l) { x, k -> x.addTab("https://ko.wikipedia.org/wiki/$k", "시험 탭 $k", com.timmnery.enso.core.Place(at), pinned = true) } }; resultData = "넣었음: $n"; return
        }
        if (i.action != "press") { resultData = Probe.me?.ui().orEmpty(); return }
        val all = c.getSystemService(android.app.NotificationManager::class.java).activeNotifications.map { it.notification }
        val n = all.firstOrNull { i.getStringExtra("t").orEmpty() in it.extras.getCharSequence("android.title").toString() }
        n?.contentIntent?.send(); resultData = n?.let { "눌렀음" } ?: all.joinToString { it.extras.getCharSequence("android.title").toString() }
    }
}
