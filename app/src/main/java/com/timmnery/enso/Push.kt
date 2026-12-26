package com.timmnery.enso

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.timmnery.enso.core.PushCrypto
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import mozilla.components.concept.engine.EngineSession
import mozilla.components.concept.engine.serviceworker.ServiceWorkerDelegate
import mozilla.components.concept.engine.webpush.WebPushDelegate
import mozilla.components.concept.engine.webpush.WebPushHandler
import mozilla.components.concept.engine.webpush.WebPushSubscription
import mozilla.components.feature.webnotifications.WebNotificationFeature
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject

/** 사이트 하나가 이 폰에 알림을 보낼 때 쓰는 주소와, 내용을 푸는 열쇠. */
@Serializable data class Post(val scope: String, val channel: String, val endpoint: String, val server: String? = null, val secret: String, val public: String, val auth: String)
@Serializable data class PostBox(val uaid: String = "", val all: List<Post> = emptyList())

/**
 * 웹사이트 알림. 데스크톱 파이어폭스와 같은 모질라 알림 서버에 직접 붙어요. 구글 푸시는 쓰지 않아요.
 *
 * 앱이 열려 있을 때는 바로 오고, 닫혀 있을 때는 15분쯤마다 모아서 와요.
 * [Mine.live]를 켜면 닫혀 있어도 연결을 붙잡아 둬서 바로 와요.
 */
class Push(private val core: Core) : WebPushDelegate {
    private val json = Json { ignoreUnknownKeys = true }
    private val saved = Saved(File(core.app.filesDir, "side").apply { mkdirs() }, "push", { b: PostBox -> Json.encodeToString(PostBox.serializer(), b) }, { json.decodeFromString(PostBox.serializer(), it) })
    val box = MutableStateFlow(saved.load() ?: PostBox())
    /** 사이트가 알림을 쓰기 시작했어요. 안드로이드의 알림 권한이 없으면 이때 물어봐요. */
    val began = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** 사이트보다 먼저 안드로이드에 알림 권한을 물어봐야 할 때 화면이 넣어 줘요. 이미 허용했으면 바로 true로 답해요. */
    var permit: ((done: (Boolean) -> Unit) -> Unit)? = null
    private val front = MutableStateFlow(false)
    private lateinit var handler: WebPushHandler
    private val lock = Mutex()
    private var line: Line? = null
    private var keeper: Job? = null

    fun start() {
        handler = core.engine.registerWebPushDelegate(this)
        core.engine.registerServiceWorkerDelegate(object : ServiceWorkerDelegate {
            override fun addNewTab(engineSession: EngineSession): Boolean { core.tabs.addTab(selectTab = true, engineSession = engineSession); return true }
        })
        WebNotificationFeature(core.app, core.engine, core.icons, R.drawable.ic_mark, core.permissions, MainActivity::class.java, notificationsDelegate = core.notifications)
        saved.follow(core.scope, box)
        core.scope.launch {
            combine(front, box.map { it.all.isNotEmpty() }, core.local.map { it.mine.live }) { f, any, live -> Triple(any && (f || live), any, any && live) }.distinctUntilChanged().collect { (keep, any, live) ->
                hold(keep); schedule(any); LiveService.set(core.app, live)
            }
        }
    }

    fun foreground(on: Boolean) { front.value = on }

    /** 연결을 붙잡아 두고, 끊기면 다시 붙어요. */
    private fun hold(on: Boolean) {
        keeper?.cancel(); keeper = null
        if (on) keeper = core.scope.launch {
            var rest = 5_000L
            while (true) {
                val l = join()
                if (l == null) { delay(rest); rest = (rest * 2).coerceAtMost(600_000) } else { rest = 5_000; l.over.await(); delay(3_000) }
            }
        } else core.scope.launch { delay(8_000); if (keeper == null) lock.withLock { line?.leave(); line = null } }
    }

    private fun schedule(on: Boolean) {
        val works = WorkManager.getInstance(core.app)
        if (!on) works.cancelUniqueWork("push")
        else works.enqueueUniquePeriodicWork("push", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<PushWork>(15, TimeUnit.MINUTES).setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build())
    }

    /** 앱이 닫혀 있을 때 밀린 알림을 받아 와요. */
    suspend fun poll() {
        if (box.value.all.isEmpty()) return
        val l = join() ?: return
        withTimeoutOrNull(25_000) { do { val n = l.count; delay(4_000) } while (n != l.count) }
        // 사이트의 코드가 알림을 띄울 시간을 줘요.
        if (l.count > 0) delay(6_000)
        if (keeper == null) lock.withLock { l.leave(); if (line === l) line = null }
    }

    private suspend fun join(): Line? = lock.withLock { line?.takeIf { !it.over.isCompleted } ?: Line().takeIf { it.open() }.also { line = it } }

    // ---- 사이트의 신청 ----

    private fun Post.out() = WebPushSubscription(scope, endpoint, server?.let(PushCrypto::bytes), PushCrypto.bytes(public), PushCrypto.bytes(auth))

    override fun onGetSubscription(scope: String, onSubscription: (WebPushSubscription?) -> Unit) = onSubscription(box.value.all.firstOrNull { it.scope == scope }?.out())

    override fun onSubscribe(scope: String, serverKey: ByteArray?, onSubscribe: (WebPushSubscription?) -> Unit) {
        val server = serverKey?.let(PushCrypto::text)
        box.value.all.firstOrNull { it.scope == scope }?.let { if (it.server == server) return onSubscribe(it.out()) }
        core.scope.launch {
            val channel = UUID.randomUUID().toString()
            val endpoint = join()?.register(channel, server)
            if (endpoint == null) { core.browser.note(L("알림 서버에 연결하지 못했어요")); onSubscribe(null); return@launch }
            val k = withContext(Dispatchers.Default) { PushCrypto.fresh() }
            val post = Post(scope, channel, endpoint, server, PushCrypto.text(k.secret), PushCrypto.text(k.public), PushCrypto.text(k.auth))
            box.update { b -> b.copy(all = b.all.filter { it.scope != scope } + post) }
            began.tryEmit(Unit); onSubscribe(post.out())
        }
    }

    override fun onUnsubscribe(scope: String, onUnsubscribe: (Boolean) -> Unit) { drop { it.scope == scope }; onUnsubscribe(true) }

    /** 신청을 거둬요. 알림 권한을 끈 사이트에도 써요. */
    fun drop(which: (Post) -> Boolean) {
        val gone = box.value.all.filter(which); if (gone.isEmpty()) return
        box.update { b -> b.copy(all = b.all - gone.toSet()) }
        core.scope.launch { join()?.let { l -> gone.forEach { l.forget(it.channel) } } }
    }

    // ---- 서버와의 연결 ----

    private val web by lazy { OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).pingInterval(4, TimeUnit.MINUTES).apply { if (address != SERVER) proxy(java.net.Proxy.NO_PROXY) }.build() }
    private val address get() = if (BuildConfig.TEST) File(core.app.filesDir, "push-url").takeIf { it.exists() }?.readText()?.trim() ?: SERVER else SERVER

    private inner class Line : WebSocketListener() {
        val over = CompletableDeferred<Unit>()
        @Volatile var count = 0
        private val hello = CompletableDeferred<Boolean>()
        private val waits = ConcurrentHashMap<String, CompletableDeferred<String?>>()
        private lateinit var socket: WebSocket

        suspend fun open(): Boolean {
            val client = core.guard.sockets.value?.let { (f, m) -> web.newBuilder().sslSocketFactory(f, m).build() } ?: web
            socket = client.newWebSocket(Request.Builder().url(address).build(), this)
            return (withTimeoutOrNull(30_000) { hello.await() } == true).also { if (!it) leave() }
        }
        fun leave() { socket.close(1000, null); over.complete(Unit) }
        private fun say(vararg p: Pair<String, Any?>) = socket.send(JSONObject(p.toMap()).toString())

        suspend fun register(channel: String, key: String?): String? {
            val wait = CompletableDeferred<String?>(); waits[channel] = wait
            say(*listOfNotNull("messageType" to "register", "channelID" to channel, key?.let { "key" to it }).toTypedArray())
            return withTimeoutOrNull(20_000) { wait.await() }.also { waits.remove(channel) }
        }
        fun forget(channel: String) { say("messageType" to "unregister", "channelID" to channel, "code" to 200) }

        override fun onOpen(webSocket: WebSocket, response: Response) {
            val id = box.value.uaid
            webSocket.send(JSONObject().put("messageType", "hello").put("broadcasts", JSONObject()).put("use_webpush", true).apply { if (id.isNotEmpty()) put("uaid", id) }.toString())
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val o = runCatching { JSONObject(text) }.getOrNull() ?: return
            core.scope.launch { got(o) }
        }

        private suspend fun got(o: JSONObject) {
            when (o.optString("messageType")) {
                "hello" -> {
                    if (o.optInt("status") != 200) { hello.complete(false); return }
                    val id = o.optString("uaid"); val before = box.value
                    if (id != before.uaid) {
                        // 서버가 우리를 잊었으면 예전 주소는 못 써요. 사이트가 다시 신청하게 알려요.
                        box.value = PostBox(id); before.all.forEach { handler.onSubscriptionChanged(it.scope) }
                    }
                    hello.complete(true)
                }
                "register" -> waits[o.optString("channelID")]?.complete(o.optString("pushEndpoint").takeIf { o.optInt("status") == 200 && it.isNotEmpty() })
                "notification" -> {
                    val channel = o.optString("channelID"); val post = box.value.all.firstOrNull { it.channel == channel }
                    count++
                    var code = 100
                    if (post == null) forget(channel) else runCatching {
                        val body = if (o.isNull("data") || o.optString("data").isEmpty()) null else withContext(Dispatchers.Default) {
                            val h = o.optJSONObject("headers"); val all = h?.keys()?.asSequence()?.associateWith { h.optString(it) }.orEmpty()
                            PushCrypto.open(PushCrypto.Keys(PushCrypto.bytes(post.secret), PushCrypto.bytes(post.public), PushCrypto.bytes(post.auth)), PushCrypto.bytes(o.getString("data")), all["encoding"] ?: "aes128gcm", all)
                        }
                        handler.onPushMessage(post.scope, body)
                    }.onFailure { Log.w(it); code = 101 }
                    say("messageType" to "ack", "updates" to org.json.JSONArray().put(JSONObject().put("channelID", channel).put("version", o.optString("version")).put("code", code)))
                }
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null); end() }
        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { Log.w(t); end() }
        private fun end() { over.complete(Unit); hello.complete(false); waits.values.forEach { it.complete(null) } }
    }

    private companion object { const val SERVER = "wss://push.services.mozilla.com/" }
}

/** 앱이 닫혀 있을 때 가끔 깨어나서 밀린 알림을 받아요. */
class PushWork(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result { withContext(Dispatchers.Main) { applicationContext.core.run { later(); push.poll() } }; return Result.success() }
}

/** ‘닫아도 바로 받기’를 켰을 때 연결을 붙잡아 두는 서비스. */
class LiveService : android.app.Service() {
    override fun onBind(intent: Intent?) = null
    override fun onStartCommand(intent: Intent?, flags: Int, id: Int): Int {
        val board = getSystemService(android.app.NotificationManager::class.java)
        board.createNotificationChannel(android.app.NotificationChannel("live", L("알림 연결"), android.app.NotificationManager.IMPORTANCE_MIN).apply { setShowBadge(false) })
        val n = androidx.core.app.NotificationCompat.Builder(this, "live").setSmallIcon(R.drawable.ic_mark).setContentTitle(L("웹사이트 알림을 바로 받고 있어요")).setOngoing(true).setPriority(androidx.core.app.NotificationCompat.PRIORITY_MIN)
            .setContentIntent(android.app.PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), android.app.PendingIntent.FLAG_IMMUTABLE)).build()
        androidx.core.app.ServiceCompat.startForeground(this, 72, n, if (android.os.Build.VERSION.SDK_INT >= 34) android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0)
        return START_STICKY
    }

    companion object {
        fun set(context: Context, on: Boolean) {
            val it = Intent(context, LiveService::class.java)
            if (on) runCatching { ContextCompat.startForegroundService(context, it) }.onFailure { Log.w(it) } else context.stopService(it)
        }
    }
}

/** 폰을 다시 켜면 앱이 깨어나요. ‘닫아도 바로 받기’를 켰다면 이때 연결도 다시 붙어요. */
class Wake : android.content.BroadcastReceiver() { override fun onReceive(context: Context, intent: Intent) = Unit }
