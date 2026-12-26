package com.timmnery.enso

import mozilla.components.concept.base.crash.CrashReporting
import mozilla.components.feature.downloads.AbstractFetchDownloadService
import mozilla.components.feature.downloads.DefaultPackageNameProvider
import mozilla.components.feature.downloads.filewriter.DefaultDownloadFileWriter
import mozilla.components.feature.media.service.AbstractMediaSessionService

class DownloadService : AbstractFetchDownloadService() {
    override val httpClient by lazy { core.client }
    override val store by lazy { core.store }
    override val notificationsDelegate by lazy { core.notifications }
    override val fileSizeFormatter by lazy { core.sizes }
    override val downloadEstimator by lazy { core.estimator }
    override val packageNameProvider by lazy { DefaultPackageNameProvider(applicationContext) }
    override val downloadFileUtils by lazy { core.downloadFiles }
    override val downloadFileWriter by lazy { DefaultDownloadFileWriter(applicationContext, core.downloadFiles) }
}

class MediaService : AbstractMediaSessionService() {
    override val store by lazy { core.store }
    override val crashReporter: CrashReporting? = null
    override val notificationsDelegate by lazy { core.notifications }
}

/** 스트리밍 동영상을 받는 동안 앱이 멈추지 않게 붙잡아 둬요. */
class KeepService : android.app.Service() {
    override fun onBind(intent: android.content.Intent?) = null
    override fun onStartCommand(intent: android.content.Intent?, flags: Int, id: Int): Int {
        val board = getSystemService(android.app.NotificationManager::class.java)
        board.createNotificationChannel(android.app.NotificationChannel("keep", L("동영상 저장"), android.app.NotificationManager.IMPORTANCE_LOW))
        val n = androidx.core.app.NotificationCompat.Builder(this, "keep").setSmallIcon(R.drawable.ic_mark).setContentTitle(L("동영상을 받고 있어요")).setOngoing(true)
            .setContentIntent(android.app.PendingIntent.getActivity(this, 0, android.content.Intent(this, MainActivity::class.java), android.app.PendingIntent.FLAG_IMMUTABLE)).build()
        androidx.core.app.ServiceCompat.startForeground(this, 71, n, if (android.os.Build.VERSION.SDK_INT >= 29) android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
        return START_NOT_STICKY
    }
}
