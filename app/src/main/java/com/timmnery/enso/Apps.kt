package com.timmnery.enso

import android.app.ActivityManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.net.toUri
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import mozilla.components.browser.icons.extension.toIconRequest
import mozilla.components.browser.state.state.SessionState
import mozilla.components.concept.engine.manifest.WebAppManifest
import mozilla.components.concept.engine.manifest.WebAppManifest.DisplayMode
import mozilla.components.concept.engine.manifest.WebAppManifest.Icon.Purpose

/** 폰에 설치한 웹앱 하나. [scope]로 시작하는 주소가 이 앱의 안쪽이에요. [display]는 사이트가 바라는 창 모양이에요. */
@Serializable
data class WebApp(val id: String, val name: String, val start: String, val scope: String, val display: String = "STANDALONE", val color: Int? = null, val back: Int? = null, val at: Long = 0) {
    fun holds(url: String) = within(scope, url)

    companion object {
        fun of(m: WebAppManifest, name: String? = null) = WebApp(key(m.startUrl), (name ?: m.shortName?.ifBlank { null } ?: m.name).trim(), m.startUrl, scope(m), m.display.name, m.themeColor, m.backgroundColor, System.currentTimeMillis())
        fun key(start: String) = MessageDigest.getInstance("SHA-1").digest(start.toByteArray()).take(8).joinToString("") { "%02x".format(it) }
        /** 사이트가 정하지 않았으면 처음 주소가 들어 있는 폴더까지예요. */
        fun scope(m: WebAppManifest) = m.scope?.takeIf { within(it, m.startUrl) } ?: m.startUrl.substringBefore('?').substringBefore('#').let { if (it.count { c -> c == '/' } < 3) "$it/" else it.substringBeforeLast('/') + "/" }
        fun within(scope: String, url: String): Boolean {
            val s = scope.toUri(); val u = url.toUri()
            return s.scheme == u.scheme && s.host.equals(u.host, true) && s.port == u.port && (u.path.orEmpty().ifEmpty { "/" }).startsWith(s.path.orEmpty().ifEmpty { "/" })
        }
    }
}

/**
 * 설치한 웹앱들. 홈 화면의 아이콘을 누르면 주소창 없이 [Solo]에서 따로 열리고, 최근 앱에도 따로 보여요.
 * 로그인과 광고 차단, 확장 프로그램은 엔소와 같이 써요.
 */
class Apps(private val core: Core) {
    private val json = Json { ignoreUnknownKeys = true }
    private val list = File(core.app.filesDir, "apps.json")
    private fun picture(id: String) = File(File(core.app.filesDir, "apps").apply { mkdirs() }, "$id.png")
    val all = MutableStateFlow(runCatching { json.decodeFromString<List<WebApp>>(list.readText()) }.getOrDefault(emptyList()))

    operator fun get(id: String?) = all.value.firstOrNull { it.id == id }
    /** 이 주소가 들어 있는 앱. 여럿이면 범위가 가장 좁은 앱이에요. */
    fun holding(url: String) = all.value.filter { it.holds(url) }.maxByOrNull { it.scope.length }
    fun icon(app: WebApp): Bitmap? = runCatching { BitmapFactory.decodeFile(picture(app.id).path) }.getOrNull()

    private fun save() { val now = all.value; runCatching { val t = File(list.path + ".new"); t.writeText(json.encodeToString(now)); check(t.renameTo(list)) }.onFailure { Log.w(it) } }

    /** 크롬과 같은 조건: 안전하게 연결된 사이트가 이름과 큰 아이콘, 앱처럼 열리겠다는 뜻을 밝혀 뒀을 때예요. */
    fun manifest(tab: SessionState?): WebAppManifest? {
        val c = tab?.content ?: return null; val m = c.webAppManifest ?: return null
        val big = m.icons.any { i -> (Purpose.ANY in i.purpose || Purpose.MASKABLE in i.purpose) && (i.sizes.any { it.minLength >= 144 } || i.type == "image/svg+xml" || i.src.substringBefore('?').endsWith(".svg")) }
        return m.takeIf { !c.private && c.url.startsWith("https://") && it.display != DisplayMode.BROWSER && big && WebApp.within(WebApp.scope(m), m.startUrl) && WebApp.within(m.startUrl.toUri().let { u -> "${u.scheme}://${u.encodedAuthority}/" }, c.url) }
    }

    /** 앱 서랍의 다른 아이콘과 크기가 맞게 여백을 줘요. 가장자리까지 색이 찬 그림은 그 색으로 끝까지 채워요. */
    suspend fun draw(m: WebAppManifest): Bitmap? {
        val got = runCatching { core.icons.loadIcon(m.toIconRequest()).await() }.getOrNull() ?: return null
        return withContext(Dispatchers.Default) {
            val i = got.bitmap.takeUnless { it.isRecycled }?.copy(Bitmap.Config.ARGB_8888, false) ?: return@withContext null
            val n = 432; val out = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
            val edge = (i.width * .03f).toInt().coerceAtLeast(1); val ends = listOf(edge to edge, i.width - 1 - edge to edge, edge to i.height - 1 - edge, i.width - 1 - edge to i.height - 1 - edge).map { (x, y) -> i.getPixel(x, y) }
            val filled = got.maskable || ends.all { Color.alpha(it) > 250 }
            val side = (n * if (got.maskable) .74f else if (filled) .68f else .46f).toInt(); val at = (n - side) / 2
            Canvas(out).apply { drawColor(if (filled) ends[0] or (0xFF shl 24) else Color.WHITE); drawBitmap(i, null, Rect(at, at, at + side, at + side), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)) }
            out
        }
    }

    /** 홈 화면에 아이콘을 놓아 달라고 해요. 폰이 물어보고, 놓은 다음에야 [Pinned]가 설치한 것으로 적어요. */
    suspend fun install(m: WebAppManifest, name: String, picture: Bitmap?): Boolean {
        val app = WebApp.of(m, name.ifBlank { null }); val icon = picture ?: draw(m)
        withContext(Dispatchers.IO) { if (icon != null) runCatching { picture(app.id).outputStream().use { icon.compress(Bitmap.CompressFormat.PNG, 100, it) } } }
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(core.app)) { add(app); return false }
        val done = PendingIntent.getBroadcast(core.app, app.id.hashCode(), Intent(core.app, Pinned::class.java).putExtra("app", json.encodeToString(app)), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return ShortcutManagerCompat.requestPinShortcut(core.app, shortcut(app, icon), done.intentSender).also { if (!it) add(app) }
    }

    private fun shortcut(app: WebApp, icon: Bitmap?) = ShortcutInfoCompat.Builder(core.app, "app-${app.id}").setShortLabel(app.name).setLongLabel(app.name).setIntent(intent(app))
        .setIcon(icon?.let { IconCompat.createWithAdaptiveBitmap(it) } ?: IconCompat.createWithResource(core.app, R.mipmap.ic_launcher)).build()

    /** 설치했지만 홈 화면에서 아이콘을 지웠을 때 다시 놓아요. */
    fun pin(app: WebApp) = ShortcutManagerCompat.isRequestPinShortcutSupported(core.app) && ShortcutManagerCompat.requestPinShortcut(core.app, shortcut(app, icon(app)), null)

    fun add(app: WebApp) { all.value = all.value.filter { it.id != app.id } + app; save() }

    /** 사이트가 색이나 범위를 바꿨으면 따라가요. 이름은 직접 바꿨을 수 있어서 그대로 둬요. */
    fun fresh(app: WebApp, m: WebAppManifest) {
        if (WebApp.key(m.startUrl) != app.id) return; val new = WebApp.of(m, app.name).copy(at = app.at)
        if (new != app && this[app.id] != null) { all.value = all.value.map { if (it.id == app.id) new else it }; save() }
    }

    /** 홈 화면의 아이콘은 앱이 스스로 지울 수 없어서, 눌러도 열리지 않게만 해 둬요. */
    fun remove(app: WebApp) {
        all.value = all.value.filter { it.id != app.id }; save(); picture(app.id).delete()
        runCatching { ShortcutManagerCompat.disableShortcuts(core.app, listOf("app-${app.id}"), L("엔소에서 지운 웹앱이에요")) }
        core.app.getSystemService(ActivityManager::class.java).appTasks.filter { runCatching { it.taskInfo?.baseIntent?.data == address(app) }.getOrDefault(false) }.forEach { it.finishAndRemoveTask() }
    }

    private fun address(app: WebApp) = "enso-app:${app.id}".toUri()
    fun intent(app: WebApp): Intent = Intent(Intent.ACTION_VIEW, address(app), core.app, Solo::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    fun open(app: WebApp, from: Context) = from.startActivity(intent(app))
}

/** 홈 화면에 웹앱의 아이콘을 놓았다는 소식. */
class Pinned : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = runCatching { Json.decodeFromString<WebApp>(intent.getStringExtra("app")!!) }.getOrNull() ?: return; val core = context.core
        core.apps.add(app); core.browser.notes.tryEmit(Note(L("‘{0}’을 설치했어요", app.name), { core.apps.open(app, context.applicationContext) }, L("열기")))
    }
}
