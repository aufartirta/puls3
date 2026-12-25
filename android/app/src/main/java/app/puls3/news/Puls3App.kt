package app.puls3.news

import android.app.Application
import app.puls3.news.notify.BreakingNotifier
import app.puls3.news.sync.SyncWorker

class Puls3App : Application() {
    override fun onCreate() {
        super.onCreate()
        BreakingNotifier.ensureChannel(this)
        SyncWorker.schedulePeriodic(this)
    }
}
