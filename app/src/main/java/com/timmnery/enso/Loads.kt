package com.timmnery.enso

import android.app.DownloadManager
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.provider.DocumentsContract
import android.net.Uri
import android.net.NetworkCapabilities
import android.webkit.MimeTypeMap
import androidx.core.content.ContextCompat
import com.timmnery.enso.core.Names
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mozilla.components.browser.state.action.DownloadAction
import mozilla.components.browser.state.state.content.DownloadState
import mozilla.components.browser.state.state.content.DownloadState.Status
import mozilla.components.feature.downloads.AbstractFetchDownloadService.Companion.ACTION_CANCEL
import mozilla.components.feature.downloads.AbstractFetchDownloadService.Companion.ACTION_PAUSE
import mozilla.components.feature.downloads.AbstractFetchDownloadService.Companion.ACTION_RESUME
import mozilla.components.feature.downloads.AbstractFetchDownloadService.Companion.ACTION_TRY_AGAIN
import mozilla.components.concept.engine.DownloadDelegate
import mozilla.components.feature.downloads.INTENT_EXTRA_DOWNLOAD_ID
import mozilla.components.support.utils.DefaultDownloadFileUtils
import mozilla.components.support.utils.DownloadFileUtils
import mozilla.components.support.utils.DownloadUtils

/**
 * 받을 파일의 이름을 정해요. 사이트가 알려 준 이름이 먼저고, 없으면 주소와 종류를 보고 지어요.
 * 엔진에도 이걸 알려 줘야([mozilla.components.concept.engine.Settings.downloadDelegate]) 사이트가 알려 준 이름이 버려지지 않아요.
 */
class Files(private val app: android.content.Context, private val base: DownloadFileUtils = DefaultDownloadFileUtils(app), private val pick: () -> String = { "" }) : DownloadFileUtils by base, DownloadDelegate {
    // ---- 직접 고른 폴더 ----

    /** 고른 폴더. 폴더가 없어졌거나 허락이 풀렸으면 null이고, 그때는 원래의 다운로드 폴더에 받아요. */
    fun chosen(): String? = pick().takeIf { d -> d.isNotEmpty() && app.contentResolver.persistedUriPermissions.any { it.uri.toString() == d && it.isReadPermission && it.isWritePermission } && alive(d) }
    override val currentDownloadLocation: String get() = chosen() ?: base.currentDownloadLocation

    private fun alive(dir: String) = runCatching { val tree = Uri.parse(dir); app.contentResolver.query(DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)), arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null)?.use { it.moveToFirst() } == true }.getOrDefault(false)
    private fun mine(dir: String) = dir.startsWith("content://")
    /** 폴더 안의 파일을 한 번에 훑어요. 부품이 하는 방식은 파일마다 따로 물어봐서, 파일이 많으면 한참 걸려요. */
    private fun rows(dir: String, hit: (android.database.Cursor) -> Boolean): Uri? {
        val tree = Uri.parse(dir); val at = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        return app.contentResolver.query(at, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            while (c.moveToNext()) if (hit(c)) return@use DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)); null
        }
    }
    private fun find(dir: String, name: String?): Uri? = if (name == null) null else runCatching { rows(dir) { it.getString(1).equals(name, true) } }.getOrNull()
    override fun findDownloadFileUri(fileName: String?, directoryPath: String) = if (mine(directoryPath)) find(directoryPath, fileName) else base.findDownloadFileUri(fileName, directoryPath)
    override fun findShareableDownloadFileUri(fileName: String?, directoryPath: String) = if (mine(directoryPath)) find(directoryPath, fileName) else base.findShareableDownloadFileUri(fileName, directoryPath)
    override fun fileExists(directoryPath: String, fileName: String?) = if (mine(directoryPath)) find(directoryPath, fileName) != null else base.fileExists(directoryPath, fileName)
    override fun uniqueFileName(directoryPath: String, fileName: String): String {
        if (!mine(directoryPath)) return base.uniqueFileName(directoryPath, fileName)
        val there = hashSetOf<String>(); runCatching { rows(directoryPath) { there += it.getString(1).orEmpty().lowercase(); false } }
        val end = fileName.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }; val stem = fileName.removeSuffix(end)
        return generateSequence(0) { it + 1 }.map { if (it == 0) fileName else "$stem($it)$end" }.first { it.lowercase() !in there }
    }
    override fun createOpenFileIntent(fileName: String?, directoryPath: String, downloadContentType: String?): Intent? {
        if (!mine(directoryPath)) return base.createOpenFileIntent(fileName, directoryPath, downloadContentType)
        val at = find(directoryPath, fileName) ?: return null
        return Intent(Intent.ACTION_VIEW).setDataAndType(at, getSafeContentType(fileName, downloadContentType, at)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    override fun openFile(fileName: String?, directoryPath: String, contentType: String?): Boolean =
        if (!mine(directoryPath)) base.openFile(fileName, directoryPath, contentType) else createOpenFileIntent(fileName, directoryPath, contentType)?.let { i -> runCatching { app.startActivity(i) }.isSuccess } == true
    override fun renameFile(directoryPath: String, oldName: String?, newName: String): Boolean =
        if (!mine(directoryPath)) base.renameFile(directoryPath, oldName, newName) else find(directoryPath, oldName)?.let { at -> runCatching { DocumentsContract.renameDocument(app.contentResolver, at, newName); true }.getOrDefault(false) } == true
    override fun deleteMediaFile(contentResolver: android.content.ContentResolver, fileName: String?, directoryPath: String): Boolean =
        if (!mine(directoryPath)) base.deleteMediaFile(contentResolver, fileName, directoryPath) else find(directoryPath, fileName)?.let { at -> runCatching { DocumentsContract.deleteDocument(contentResolver, at) }.getOrDefault(false) } == true

    /** 받은 파일이 아직 그 자리에 있는지. */
    fun there(d: DownloadState) = if (mine(d.directoryPath)) fileExists(d.directoryPath, d.fileName) else File(d.filePath).exists()
    /** 내용을 들여다볼 수 있는 파일. 고른 폴더에 있으면 잠깐 베껴 와요. 너무 크면 베끼지 않아요. */
    fun <T> look(d: DownloadState, then: (File) -> T): T? {
        if (!mine(d.directoryPath)) return then(File(d.filePath))
        if ((d.contentLength ?: d.currentBytesCopied) > 80_000_000) return null
        val at = find(d.directoryPath, d.fileName) ?: return null; val copy = File.createTempFile("look", null, app.cacheDir)
        return try { app.contentResolver.openInputStream(at)?.use { i -> copy.outputStream().use(i::copyTo) }; then(copy) } finally { copy.delete() }
    }

    /** 도구가 만든 파일을 고른 폴더에 넣어요. 고른 폴더가 없으면 null이에요. */
    suspend fun put(name: String, type: String, write: suspend (java.io.OutputStream) -> Unit): Triple<String, String, Long>? {
        val dir = chosen() ?: return null; val tree = Uri.parse(dir); val r = app.contentResolver
        val at = DocumentsContract.createDocument(r, DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)), type, uniqueFileName(dir, name)) ?: return null
        try { (r.openOutputStream(at, "w") ?: error("no stream")).buffered(1 shl 16).use { write(it) } } catch (e: Throwable) { runCatching { DocumentsContract.deleteDocument(r, at) }; throw e }
        return r.query(at, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_SIZE), null, null, null)?.use { c -> if (c.moveToFirst()) Triple(dir, c.getString(0), c.getLong(1)) else null } ?: Triple(dir, name, 0L)
    }

    override fun guessFileName(contentDisposition: String?, url: String?, mimeType: String?): String {
        val told = contentDisposition?.let { DownloadUtils.extractFileNameFromUrlOrNull(it, null) }
        // 페이지가 직접 만든 파일의 주소에는 쓸 만한 이름이 없어요.
        val at = url?.takeUnless { it.startsWith("data:") || it.startsWith("blob:") }
        val sure = if (told != null) !Names.vague(told) else DownloadUtils.extractFileNameFromUrlOrNull(null, at)?.let(Names::solid) == true
        val dir = chosen(); val name = (if (dir == null) base else bare).guessFileName(contentDisposition, at, if (sure) UNKNOWN else mimeType)
        return if (dir == null) name else uniqueFileName(dir, name)
    }

    /** 이름의 끝말과 종류가 다르면 안드로이드가 끝말을 하나 더 붙여요(엔소.apk.zip). 그래서 끝말로 종류를 정해요. */
    override fun getSafeContentType(fileName: String?, contentType: String?, uri: android.net.Uri?): String {
        val name = fileName?.takeIf(Names::solid) ?: return base.getSafeContentType(fileName, contentType, uri)
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(Names.ending(name)) ?: UNKNOWN
    }

    /** 이름만 짓고, 같은 이름이 있는지는 보지 않아요. */
    private val bare by lazy { DefaultDownloadFileUtils(app) { "" } }

    companion object {
        private const val UNKNOWN = "application/octet-stream"
        /** 화면에 보여 줄 폴더 이름. */
        fun name(dir: String): String = runCatching { DocumentsContract.getTreeDocumentId(Uri.parse(dir)).substringAfter(':').trim('/').ifEmpty { L("저장 공간") } }.getOrDefault(L("고른 폴더"))
    }
}

/** 파일 받기: 멈추고 이어 받기, 와이파이 기다리기, 이름 바꾸기. */
class Loads(private val core: Core) {
    private val app get() = core.app
    /** 데이터 요금이 드는 연결이면 true. */
    val metered = MutableStateFlow(false)
    val front = MutableStateFlow(false)

    fun start() {
        val net = app.getSystemService(ConnectivityManager::class.java)
        metered.value = net.isActiveNetworkMetered; var cut = net.activeNetwork == null
        net.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, c: NetworkCapabilities) { metered.value = !c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) }
            override fun onLost(network: Network) { metered.value = true; cut = true }
            // 끊겼다가 다시 이어지면, 그사이 열지 못한 페이지를 다시 열어요.
            override fun onAvailable(network: Network) { if (cut) { cut = false; core.scope.launch { delay(900); core.browser.online() } } }
        })
        // 와이파이가 되면 기다리던 것을 받아요.
        core.scope.launch { combine(metered, front, core.local.map { it.waiting.isNotEmpty() }) { m, f, any -> !m && f && any }.distinctUntilChanged().collect { go -> if (go) { delay(1_500); if (!metered.value) core.local.value.waiting.forEach(::now) } } }
    }

    fun wait(d: DownloadState) { core.browser.set { l -> l.copy(waiting = l.waiting.filter { it.url != d.url } + Wait(d.url, d.fileName, d.contentType, d.referrerUrl, d.contentLength)) }; core.browser.note(L("와이파이에 연결되면 받을게요")) }
    fun forget(w: Wait) = core.browser.set { it.copy(waiting = it.waiting - w) }
    fun now(w: Wait) { forget(w); core.store.dispatch(DownloadAction.AddDownloadAction(DownloadState(w.url, w.name, w.type, w.size, referrerUrl = w.page, userAgent = core.engine.settings.userAgentString))) }

    private fun tell(action: String, d: DownloadState) = app.sendBroadcast(Intent(action).setPackage(app.packageName).putExtra(INTENT_EXTRA_DOWNLOAD_ID, d.id))
    private fun status(d: DownloadState) = core.store.state.downloads[d.id]?.status

    fun pause(d: DownloadState) = tell(ACTION_PAUSE, d)
    fun cancel(d: DownloadState) { tell(ACTION_CANCEL, d); core.scope.launch { delay(400); if (status(d) in listOf(Status.PAUSED, Status.FAILED, Status.DOWNLOADING, Status.INITIATED)) core.downloads.removeDownload(d.id, true) } }

    /** 이어 받거나 다시 받아요. 앱이 꺼졌다 켜진 뒤에도 받던 자리부터 이어져요. */
    fun again(d: DownloadState) {
        tell(if (d.status == Status.PAUSED) ACTION_RESUME else ACTION_TRY_AGAIN, d)
        core.scope.launch {
            delay(500); if (status(d) !in listOf(Status.PAUSED, Status.FAILED)) return@launch
            val there = withContext(Dispatchers.IO) { core.downloadFiles.there(d) }
            if (!there) core.store.dispatch(DownloadAction.UpdateDownloadAction(d.copy(currentBytesCopied = 0)))
            runCatching { ContextCompat.startForegroundService(app, Intent(app, DownloadService::class.java).setAction(ACTION_TRY_AGAIN).putExtra(DownloadManager.EXTRA_DOWNLOAD_ID, d.id)) }.onFailure { Log.w(it); core.browser.note(L("다시 받지 못했어요")) }
        }
    }

    private fun named(d: DownloadState, name: String) = d.copy(fileName = name, contentType = core.downloadFiles.getSafeContentType(name, d.contentType, null)).also { core.store.dispatch(DownloadAction.UpdateDownloadAction(it)) }

    /** 이름만으로는 무슨 파일인지 알 수 없으면(.bin처럼) 내용을 보고 알맞은 이름으로 바꿔요. */
    suspend fun tidy(d: DownloadState): DownloadState {
        val now = d.fileName?.takeIf(Names::vague) ?: return d
        val to = withContext(Dispatchers.IO) { runCatching {
            core.downloadFiles.look(d, Names::sniff)?.let { core.downloadFiles.uniqueFileName(d.directoryPath, Names.with(now, it)) }?.takeIf { core.downloadFiles.renameFile(d.directoryPath, now, it) }
        }.onFailure { Log.w(it) }.getOrNull() }
        return if (to == null) d else named(d, to)
    }

    suspend fun rename(d: DownloadState, name: String) {
        val to = Names.keep(d.fileName.orEmpty(), core.shelf.clean(name))
        if (to == d.fileName) return
        val ok = withContext(Dispatchers.IO) { runCatching { !core.downloadFiles.there(d.copy(fileName = to)) && core.downloadFiles.renameFile(d.directoryPath, d.fileName, to) }.getOrDefault(false) }
        if (ok) named(d, to) else core.browser.note(L("같은 이름의 파일이 있거나 바꿀 수 없는 파일이에요"))
    }
}
