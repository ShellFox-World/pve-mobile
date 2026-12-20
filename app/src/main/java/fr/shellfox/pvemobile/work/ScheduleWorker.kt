package fr.shellfox.pvemobile.work

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import fr.shellfox.pvemobile.MainActivity
import fr.shellfox.pvemobile.R
import fr.shellfox.pvemobile.api.GuestType
import fr.shellfox.pvemobile.api.PveClient
import fr.shellfox.pvemobile.data.AuthMode
import fr.shellfox.pvemobile.data.ServerStore
import fr.shellfox.pvemobile.tr
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Action planifiée depuis le téléphone (Proxmox n'a pas de planificateur de démarrage/arrêt). */
@Serializable
data class ScheduledAction(
    val id: String = UUID.randomUUID().toString(),
    val serverId: String,
    val node: String,
    val type: String, // "qemu" | "lxc"
    val vmid: Int,
    val name: String,
    val action: String, // start | shutdown | stop | reboot | snapshot
    val hour: Int,
    val minute: Int,
    val days: Set<Int>, // 1 = lundi … 7 = dimanche
    val enabled: Boolean = true,
    val lastRun: Long = 0,
    val lastResult: String = "",
) {
    /** Prochaine occurrence (heure locale du téléphone), ou null si aucun jour choisi. */
    fun next(from: LocalDateTime = LocalDateTime.now()): LocalDateTime? {
        if (days.isEmpty()) return null
        var d = from.withHour(hour).withMinute(minute).withSecond(0).withNano(0)
        if (!d.isAfter(from)) d = d.plusDays(1)
        repeat(8) { if (d.dayOfWeek.value in days) return d; d = d.plusDays(1) }
        return null
    }
}

object ScheduleStore {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private fun sp(ctx: Context) = ctx.getSharedPreferences("schedule", Context.MODE_PRIVATE)

    fun all(ctx: Context): List<ScheduledAction> =
        runCatching { json.decodeFromString<List<ScheduledAction>>(sp(ctx).getString("actions", "[]")!!) }.getOrDefault(emptyList())

    private fun save(ctx: Context, list: List<ScheduledAction>) { sp(ctx).edit().putString("actions", json.encodeToString(list)).apply() }

    fun upsert(ctx: Context, a: ScheduledAction) {
        save(ctx, all(ctx).filter { it.id != a.id } + a)
        ScheduleWorker.plan(ctx, a)
    }

    fun remove(ctx: Context, id: String) {
        save(ctx, all(ctx).filter { it.id != id })
        WorkManager.getInstance(ctx).cancelUniqueWork("sched-$id")
    }

    internal fun update(ctx: Context, id: String, f: (ScheduledAction) -> ScheduledAction) =
        save(ctx, all(ctx).map { if (it.id == id) f(it) else it })

    /** Replanifie tout (au démarrage de l'appli). */
    fun planAll(ctx: Context) = all(ctx).forEach { ScheduleWorker.plan(ctx, it) }
}

class ScheduleWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val id = inputData.getString("id") ?: return Result.success()
        val a = ScheduleStore.all(ctx).firstOrNull { it.id == id } ?: return Result.success()
        if (!a.enabled) return Result.success()
        // Déclenchement trop en avance (WorkManager rejoué) : on replanifie sans agir.
        val due = a.next(LocalDateTime.now().minusMinutes(30))
        if (due != null && due.isAfter(LocalDateTime.now().plusMinutes(10))) { plan(ctx, a); return Result.success() }

        val server = ServerStore.get(ctx).get(a.serverId)
        val result = when {
            server == null -> tr("serveur supprimé")
            !server.demo && server.authMode != AuthMode.TOKEN -> tr("il faut un jeton API (pas de mot de passe) pour les actions planifiées")
            else -> runCatching {
                val c = PveClient(server)
                val t = if (a.type == "lxc") GuestType.LXC else GuestType.QEMU
                if (a.action == "snapshot") {
                    val n = "auto_" + LocalDateTime.now().toString().take(16).replace("-", "").replace(":", "").replace("T", "_")
                    c.createSnapshot(a.node, t, a.vmid, n, tr("Snapshot planifié par PVE Mobile"), false)
                } else c.guestAction(a.node, t, a.vmid, a.action)
                "ok"
            }.getOrElse { it.message ?: it.javaClass.simpleName }
        }
        ScheduleStore.update(ctx, id) { it.copy(lastRun = System.currentTimeMillis() / 1000, lastResult = result) }
        notify(ctx, a, result)
        ScheduleStore.all(ctx).firstOrNull { it.id == id }?.let { plan(ctx, it) }
        return Result.success()
    }

    companion object {
        fun actionLabel(a: String) = when (a) {
            "start" -> tr("Démarrer"); "shutdown" -> tr("Éteindre"); "stop" -> tr("Arrêt forcé")
            "reboot" -> tr("Redémarrer"); "snapshot" -> "Snapshot"; else -> a
        }

        fun plan(ctx: Context, a: ScheduledAction) {
            val wm = WorkManager.getInstance(ctx)
            val next = a.next()
            if (!a.enabled || next == null) { wm.cancelUniqueWork("sched-${a.id}"); return }
            val delay = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() - System.currentTimeMillis()
            val req = OneTimeWorkRequestBuilder<ScheduleWorker>()
                .setInitialDelay(delay.coerceAtLeast(0), TimeUnit.MILLISECONDS)
                .setInputData(workDataOf("id" to a.id))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            wm.enqueueUniqueWork("sched-${a.id}", ExistingWorkPolicy.REPLACE, req)
        }

        private fun notify(ctx: Context, a: ScheduledAction, result: String) {
            if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
            val pi = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val ok = result == "ok"
            val n = NotificationCompat.Builder(ctx, MonitorWorker.CHANNEL)
                .setSmallIcon(R.drawable.ic_launcher_fg)
                .setContentTitle((if (ok) "✔ " else "✖ ") + "${actionLabel(a.action)} · ${a.name}")
                .setContentText(if (ok) tr("Action planifiée lancée sur %s", a.node) else result)
                .setPriority(if (ok) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(pi).setAutoCancel(true).build()
            NotificationManagerCompat.from(ctx).notify(a.id.hashCode(), n)
        }
    }
}

