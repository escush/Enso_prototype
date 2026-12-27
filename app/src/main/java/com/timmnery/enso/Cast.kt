package com.timmnery.enso

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.PowerManager
import com.timmnery.enso.core.Chromecast
import com.timmnery.enso.core.Reel
import com.timmnery.enso.core.Refused
import com.timmnery.enso.core.Relay
import com.timmnery.enso.core.Shown
import com.timmnery.enso.core.Tv
import com.timmnery.enso.core.Why
import java.net.Inet4Address
import java.net.InetAddress
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** TV로 보낼 영상. [url]이 스트리밍 목록이면 [stream]이에요. */
class Send(val film: Film, val title: String, val page: String?, val private: Boolean, val at: Double)
/** TV에서 보는 중인 것. [wait]면 아직 잇는 중이에요. [fixed]면 앞뒤로 갈 수 없어요. */
data class OnTv(val tv: Tv, val title: String, val shown: Shown = Shown(), val wait: Boolean = true, val fixed: Boolean = false)

/** 영상을 같은 와이파이의 TV에서 틀어요. 크롬캐스트와 구글 TV를 찾아요. 구글 서비스는 쓰지 않아요. */
class Cast(private val core: Core) {
    val tvs = MutableStateFlow<List<Tv>>(emptyList())
    val looking = MutableStateFlow(false)
    val now = MutableStateFlow<OnTv?>(null)
    private val app get() = core.app
    private var hunt: Job? = null; private var watch: Job? = null
    private var remote: Chromecast.Box? = null; private var relay: Relay? = null; private var sent: Send? = null

    /** 이 폰이 집 안에서 쓰는 주소. 와이파이가 아니면 없어요. */
    fun home(): InetAddress? = net()?.second
    private fun net(): Pair<Network, InetAddress>? {
        val m = app.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION") return m.allNetworks.filter { n -> m.getNetworkCapabilities(n)?.let { !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) && (it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || it.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) } == true }
            .firstNotNullOfOrNull { n -> m.getLinkProperties(n)?.linkAddresses?.map { it.address }?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }?.let { n to it } }
    }
    /** TV와는 와이파이로 바로 이야기해요. 광고 차단용 VPN이 이 길을 막아 두었으면 평소의 길로 가요. */
    private fun direct(): Network? = net()?.first?.takeIf { n -> runCatching { java.net.DatagramSocket().use(n::bindSocket) }.isSuccess }

    /** TV를 찾아요. 카드가 열려 있는 동안만 해요. */
    fun hunt() {
        if (hunt?.isActive == true) return
        if (home() == null) return
        fun add(t: Tv) = tvs.update { all -> (all.filter { it.id != t.id } + t).sortedBy { it.name } }
        looking.value = true
        hunt = core.scope.launch {
            val nsd = app.getSystemService(NsdManager::class.java); val wifi = app.applicationContext.getSystemService(WifiManager::class.java)
            val lock = runCatching { wifi.createMulticastLock("enso-tv").apply { setReferenceCounted(false); acquire() } }.getOrNull()
            val queue = kotlinx.coroutines.channels.Channel<NsdServiceInfo>(32)
            val ear = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(t: String) {}; override fun onDiscoveryStopped(t: String) {}
                override fun onStartDiscoveryFailed(t: String, e: Int) {}; override fun onStopDiscoveryFailed(t: String, e: Int) {}
                override fun onServiceFound(s: NsdServiceInfo) { queue.trySend(s) }; override fun onServiceLost(s: NsdServiceInfo) {}
            }
            val started = runCatching { nsd.discoverServices(Chromecast.TYPE, NsdManager.PROTOCOL_DNS_SD, ear) }.isSuccess
            // 안드로이드는 한 번에 하나씩만 자세히 물어볼 수 있어요.
            val ask = launch { for (s in queue) detail(nsd, s)?.let(::add) }
            try {
                if (BuildConfig.TEST) trial().forEach(::add)
                delay(12_000); looking.value = false; delay(60_000)
            } finally { looking.value = false; ask.cancel(); if (started) runCatching { nsd.stopServiceDiscovery(ear) }; runCatching { lock?.release() } }
        }
    }
    fun rest() { hunt?.cancel(); hunt = null; looking.value = false }
    /** 가상 폰에서는 TV를 찾을 수 없어서, 시험할 때만 적어 둔 주소의 TV를 더해요. */
    private fun trial(): List<Tv> = java.io.File(app.filesDir, "tv.txt").takeIf { it.exists() }?.readLines().orEmpty().filter { it.startsWith("cast ") }.map { l -> l.split(' ').let { Tv("cast", it.drop(3).joinToString(" "), it[1], it[2].toInt()) } }

    @Suppress("DEPRECATION")
    private suspend fun detail(m: NsdManager, s: NsdServiceInfo): Tv? = kotlinx.coroutines.withTimeoutOrNull(5_000) {
        kotlinx.coroutines.suspendCancellableCoroutine { c ->
            m.resolveService(s, object : NsdManager.ResolveListener {
                override fun onResolveFailed(i: NsdServiceInfo, e: Int) { if (c.isActive) c.resumeWith(Result.success(null)) }
                override fun onServiceResolved(i: NsdServiceInfo) {
                    fun word(k: String) = i.attributes[k]?.decodeToString()?.takeIf { it.isNotBlank() }
                    val host = i.host?.hostAddress; val screen = (word("ca")?.toIntOrNull() ?: 1) and 1 != 0
                    // 화면이 없는 스피커는 영상을 틀 수 없어서 빼요.
                    if (c.isActive) c.resumeWith(Result.success(if (host == null || !screen) null else Tv(word("id") ?: i.serviceName, word("fn") ?: i.serviceName, host, i.port)))
                }
            })
        }
    }

    /** 크롬캐스트는 저마다 스스로 만든 인증서를 써서 이름으로 확인할 수 없어요. 집 안에서 고른 기기 하나와만 이렇게 이어요. */
    @SuppressLint("CustomX509TrustManager", "TrustAllX509TrustManager")
    private fun join(tv: Tv): Chromecast.Box {
        val any = object : X509TrustManager { override fun checkClientTrusted(c: Array<X509Certificate>, a: String) {}; override fun checkServerTrusted(c: Array<X509Certificate>, a: String) {}; override fun getAcceptedIssuers() = emptyArray<X509Certificate>() }
        val s = SSLContext.getInstance("TLS").apply { init(null, arrayOf(any), null) }.socketFactory.createSocket()
        direct()?.bindSocket(s); s.connect(java.net.InetSocketAddress(tv.host, tv.port), 6_000); return Chromecast.Box(s)
    }

    fun play(tv: Tv, s: Send) {
        rest(); watch?.cancel(); val old = remote to relay; remote = null; relay = null
        now.value = OnTv(tv, s.title); sent = s
        watch = core.scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    old.first?.let { runCatching { it.stop(); it.close() } }; old.second?.close()
                    val home = home() ?: error("no wifi")
                    val door = Relay(home) { url, range, use -> core.shelf.pass(url, range, s.page, s.private, use) }; relay = door
                    val reel = reel(s, door); val r = join(tv); remote = r; r.load(reel)
                }
                app.startForegroundService(Intent(app, CastService::class.java)); now.update { it?.copy(wait = false) }
                var idle = 0
                while (isActive) {
                    val shown = withContext(Dispatchers.IO) { runCatching { remote?.look() }.getOrNull() }
                    if (shown == null) { if (++idle > 8) break } else {
                        idle = if (shown.over) idle + 1 else 0
                        now.update { it?.copy(shown = shown) }
                        if (idle >= 3) break
                    }
                    delay(1_000)
                }
                end(false)
            } catch (e: CancellationException) { throw e } catch (e: Throwable) { Log.w(e); end(false); core.browser.note(L("‘{0}’에서 이 영상을 틀지 못했어요", tv.name)) }
        }
    }

    /** 크롬캐스트가 알아듣는 모양으로 영상을 준비해요. */
    private suspend fun reel(s: Send, door: Relay): Reel {
        val f = s.film
        if (f.dash) return Reel(f.url, "application/dash+xml", s.title, s.at)
        if (!f.stream) return Reel(door.link(f.url), kind(f), s.title, s.at)
        val got = runCatching { core.shelf.track(core.shelf.takes(f, s.page, s.private).first(), s.page, s.private).first.kind }
        return Reel(door.link(f.url), "application/x-mpegURL", s.title, s.at, live = (got.exceptionOrNull() as? Refused)?.why == Why.LIVE, parts = got.getOrNull().orEmpty())
    }
    /** 사이트가 형식을 말해 주지 않으면 파일 이름의 끝을 봐요. */
    private fun kind(f: Film) = f.type.takeIf { it.startsWith("video/") || it.startsWith("audio/") } ?: when (f.url.substringBefore('?').substringBefore('#').substringAfterLast('.').lowercase()) {
        "webm" -> "video/webm"; "mp3" -> "audio/mpeg"; "m4a", "aac" -> "audio/mp4"; "ogg", "oga" -> "audio/ogg"; "wav" -> "audio/wav"; else -> if (f.audio) "audio/mpeg" else "video/mp4"
    }

    private fun act(go: (Chromecast.Box) -> Unit) { val r = remote ?: return; core.scope.launch(Dispatchers.IO) { runCatching { go(r) }.onFailure { Log.w(it) } } }
    fun toggle() { val on = now.value?.shown?.playing == true; now.update { it?.copy(shown = it.shown.copy(playing = !on)) }; act { if (on) it.pause() else it.play() } }
    fun seek(to: Double) { val at = to.coerceIn(0.0, now.value?.shown?.length?.takeIf { it > 0 } ?: to); now.update { it?.copy(shown = it.shown.copy(at = at)) }; act { it.seek(at) } }
    fun by(s: Double) { now.value?.let { seek(it.shown.at + s) } }
    fun volume(v: Float) { now.update { it?.copy(shown = it.shown.copy(volume = v)) }; act { it.volume(v) } }
    /** TV에서 그만 보고, 보던 자리부터 폰에서 이어 볼 수 있게 해요. */
    fun stop() = end(true)

    private fun end(tell: Boolean) {
        val r = remote; val d = relay; val n = now.value; val s = sent; remote = null; relay = null; sent = null; now.value = null
        core.scope.launch(Dispatchers.IO) { runCatching { if (tell) r?.stop() }; runCatching { r?.close() }; d?.close() }
        app.stopService(Intent(app, CastService::class.java)); if (tell) watch?.cancel()
        if (n != null && s != null && n.shown.at > 5 && core.browser.current?.content?.url == s.page) core.scope.launch { core.page.media("to", n.shown.at) }
    }
}

/** TV로 보내는 동안 폰이 영상을 계속 건네줄 수 있게 붙잡아 두고, 알림에 조작 버튼을 보여 줘요. */
class CastService : android.app.Service() {
    private var job: Job? = null; private var power: PowerManager.WakeLock? = null; private var wifi: WifiManager.WifiLock? = null
    override fun onBind(intent: Intent?) = null
    override fun onStartCommand(intent: Intent?, flags: Int, id: Int): Int {
        when (intent?.action) { "toggle" -> core.cast.toggle(); "stop" -> core.cast.stop() }
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("tv", L("TV로 보기"), NotificationManager.IMPORTANCE_LOW))
        val n = core.cast.now.value; show(n); if (n == null) { stopSelf(); return START_NOT_STICKY }
        if (job == null) {
            @Suppress("DEPRECATION") runCatching { power = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "enso:tv").apply { acquire(6 * 3600_000L) }; wifi = applicationContext.getSystemService(WifiManager::class.java).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "enso:tv").apply { acquire() } }
            job = core.scope.launch { var was: OnTv = n; core.cast.now.collect { x -> if (x != null && (x.shown.playing != was.shown.playing || x.title != was.title || x.tv != was.tv)) { was = x; show(x) } } }
        }
        return START_NOT_STICKY
    }
    private fun show(n: OnTv?) {
        fun act(a: String) = PendingIntent.getService(this, a.hashCode(), Intent(this, CastService::class.java).setAction(a), PendingIntent.FLAG_IMMUTABLE)
        val b = androidx.core.app.NotificationCompat.Builder(this, "tv").setSmallIcon(R.drawable.ic_mark).setContentTitle(n?.title ?: L("TV로 보기")).setContentText(n?.tv?.name).setOngoing(true).setOnlyAlertOnce(true)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .addAction(0, if (n?.shown?.playing == true) L("멈추기") else L("재생"), act("toggle")).addAction(0, L("그만 보기"), act("stop")).build()
        androidx.core.app.ServiceCompat.startForeground(this, 74, b, if (android.os.Build.VERSION.SDK_INT >= 29) android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0)
    }
    override fun onDestroy() { job?.cancel(); runCatching { power?.release() }; runCatching { wifi?.release() } }
}
