package fr.shellfox.pvemobile

import android.app.Application
import fr.shellfox.pvemobile.work.MonitorWorker

class PveApp : Application() {
    override fun onCreate() {
        super.onCreate()
        MonitorWorker.createChannel(this)
        fr.shellfox.pvemobile.data.AppPrefs.get(this) // applique la langue choisie (aussi pour le widget et les alertes)
        MonitorWorker.schedule(this)
        fr.shellfox.pvemobile.work.ScheduleStore.planAll(this)
    }
}
