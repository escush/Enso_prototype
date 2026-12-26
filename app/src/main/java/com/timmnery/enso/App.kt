package com.timmnery.enso

import android.app.Application
import android.content.Context
import mozilla.components.support.ktx.android.content.isMainProcess

class App : Application(), androidx.work.Configuration.Provider {
    val core by lazy { Core(this) }
    /** 예약 작업은 앱을 켤 때마다가 아니라 처음 쓸 때 준비해요. */
    override val workManagerConfiguration get() = androidx.work.Configuration.Builder().build()

    override fun onCreate() {
        super.onCreate()
        // 엔진은 웹페이지를 별도 프로세스에서 그려요. 거기서는 앱을 준비하지 않아요.
        if (isMainProcess()) {
            Lang.start(this); core.start()
            // 알림이나 예약 작업 때문에 화면 없이 깨어났으면 기다릴 첫 화면이 없어요.
            android.os.Handler(mainLooper).post { if (!core.opening) core.later() }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (isMainProcess()) core.trim(level)
    }
}

val Context.core: Core get() = (applicationContext as App).core
