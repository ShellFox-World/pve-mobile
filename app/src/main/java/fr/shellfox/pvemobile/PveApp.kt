package fr.shellfox.pvemobile

import android.app.Application
import fr.shellfox.pvemobile.work.MonitorWorker

class PveApp : Application() {
    override fun onCreate() {
        super.onCreate()
        MonitorWorker.createChannel(this)
        MonitorWorker.schedule(this)
    }
}
