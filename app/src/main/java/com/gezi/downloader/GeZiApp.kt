package com.gezi.downloader

import android.app.Application
import android.content.Context
import com.gezi.downloader.download.DownloadManager
import com.gezi.downloader.store.AccountStore
import com.gezi.downloader.store.HistoryStore
import com.gezi.downloader.store.LegacyMigration
import com.gezi.downloader.store.SettingsStore
import com.gezi.downloader.util.LogStore
import com.gezi.downloader.util.SoundFx

class GeZiApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppContext.init(this)
    }
}

/** 全局应用上下文与单例服务。 */
object AppContext {
    lateinit var app: Application
        private set
    lateinit var accountStore: AccountStore
        private set
    lateinit var settingsStore: SettingsStore
        private set
    lateinit var historyStore: HistoryStore
        private set
    lateinit var downloadManager: DownloadManager
        private set

    fun init(app: Application) {
        this.app = app
        accountStore = AccountStore(app)
        settingsStore = SettingsStore(app)
        historyStore = HistoryStore(app)
        downloadManager = DownloadManager(app)
        LegacyMigration.run(app)
        LogStore.prime()
        SoundFx.init()
        SoundFx.enabled = settingsStore.uiSound
        LogStore.i("App", "启动 鸽子下载 v${BuildConfig.VERSION_NAME}，日志文件 ${LogStore.file.absolutePath}")
        // 任务列表来自磁盘，不依赖内存：上次没下完的继续，暂停的保持暂停
        downloadManager.restore()
    }

    val context: Context get() = app
}
