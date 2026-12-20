package fr.shellfox.pvemobile.work

import fr.shellfox.pvemobile.tr
import fr.shellfox.pvemobile.I18n
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import fr.shellfox.pvemobile.MainActivity
import fr.shellfox.pvemobile.R
import fr.shellfox.pvemobile.api.PveClient
import fr.shellfox.pvemobile.api.lng
import fr.shellfox.pvemobile.api.certificates
import fr.shellfox.pvemobile.data.AuthMode
import fr.shellfox.pvemobile.data.ServerStore
import java.util.concurrent.TimeUnit

/**
 * Vérifie toutes les 15 min (minimum Android) chaque serveur avec alertes :
 * - serveur injoignable / nœud hors ligne (notifié au changement d'état uniquement)
 * - tâches terminées en erreur depuis le dernier passage (sauvegardes incluses)
 */
class MonitorWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        val store = ServerStore.get(applicationContext)
        val prefs = applicationContext.getSharedPreferences("monitor", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis() / 1000

        for (server in store.servers.value) {
            // Sans token, il faudrait un code 2FA ou un mot de passe en clair à chaque passage.
            if (server.demo || server.isPbs || !server.alertsEnabled || server.authMode != AuthMode.TOKEN) continue
            val client = PveClient(server)
            val keyLast = "last_${server.id}"
            val since = prefs.getLong(keyLast, now - 15 * 60)

            val reachKey = "down_${server.id}"
            val nodes = try {
                client.resources("node").also {
                    if (prefs.getBoolean(reachKey, false)) {
                        notify(server.id.hashCode(), tr("%s est de nouveau joignable", server.label), null)
                        prefs.edit().putBoolean(reachKey, false).apply()
                    }
                }
            } catch (e: Exception) {
                if (!prefs.getBoolean(reachKey, false)) {
                    notify(server.id.hashCode(), tr("%s injoignable", server.label), e.message)
                    prefs.edit().putBoolean(reachKey, true).apply()
                }
                continue
            }

            val canWake = nodes.any { it.isRunning }
            for (n in nodes) {
                val k = "node_${server.id}_${n.name}"
                val wasDown = prefs.getBoolean(k, false)
                val down = !n.isRunning
                if (down != wasDown) {
                    notify(
                        (server.id + n.name).hashCode(),
                        if (down) tr("Nœud %s hors ligne", n.name) else tr("Nœud %s de retour", n.name),
                        server.label,
                        open = fr.shellfox.pvemobile.Shortcuts.openUri(server.id),
                        actions = if (down && canWake) listOf(NotifAction.Broadcast(tr("Réveiller"), "wake", server.id, n.name)) else emptyList(),
                    )
                    prefs.edit().putBoolean(k, down).apply()
                }
            }

            runCatching { client.clusterTasks() }.getOrNull()
                ?.filter { it.endtime > since && it.status != null && it.status != "OK" && !it.status.startsWith("WARNINGS") }
                ?.take(5)
                ?.forEach { t ->
                    val what = if (t.type == "vzdump") tr("Sauvegarde en échec") else tr("Tâche en échec : %s", t.type)
                    val taskUri = android.net.Uri.parse("pvemobile://open").buildUpon()
                        .appendQueryParameter("sid", server.id).appendQueryParameter("node", t.node).appendQueryParameter("task", t.upid).build()
                    val acts = buildList {
                        add(NotifAction.Open(tr("Journal"), taskUri))
                        if (t.type == "vzdump") add(NotifAction.Broadcast(tr("Réessayer"), "retry", server.id, t.node, t.upid))
                    }
                    notify(t.upid.hashCode(), "$what ${t.id}".trim(), "${server.label} / ${t.node} — ${t.status}", taskUri, acts)
                }

            // Certificats : une alerte par certificat quand il expire dans moins de 30 jours.
            if (prefs.getLong("certcheck_${server.id}", 0) < now - 86400) {
                prefs.edit().putLong("certcheck_${server.id}", now).apply()
                nodes.filter { it.isRunning }.forEach { n ->
                    val c = runCatching { fr.shellfox.pvemobile.api.servedCert(client.certificates(n.name)) }.getOrNull() ?: return@forEach
                    val end = c.lng("notafter"); val days = (end - now) / 86400
                    val k = "cert_${server.id}_${n.name}_$end"
                    if (end > 0 && days < 30 && !prefs.getBoolean(k, false)) {
                        notify(k.hashCode(), if (days < 0) tr("Certificat expiré sur %s", n.name) else tr("Certificat de %s : expire dans %d jours", n.name, days),
                            server.label, fr.shellfox.pvemobile.Shortcuts.openUri(server.id))
                        prefs.edit().putBoolean(k, true).apply()
                    }
                }
            }

            prefs.edit().putLong(keyLast, now).apply()
        }
        runCatching { fr.shellfox.pvemobile.widget.WidgetUpdater.refresh(applicationContext) } // widget à jour toutes les 15 min
        return Result.success()
    }

    private fun notify(id: Int, title: String, text: String?, open: android.net.Uri? = null, actions: List<NotifAction> = emptyList()) {
        val ctx = applicationContext
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val pi = PendingIntent.getActivity(
            ctx, id, Intent(Intent.ACTION_VIEW, open, ctx, MainActivity::class.java).apply { if (open == null) data = null },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val b = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_fg)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pi)
            .setAutoCancel(true)
        actions.forEachIndexed { i, a -> b.addAction(0, a.label, a.pending(ctx, id * 10 + i, id)) }
        NotificationManagerCompat.from(ctx).notify(id, b.build())
    }

    companion object {
        const val CHANNEL = "alerts"

        fun createChannel(ctx: Context) {
            val ch = NotificationChannel(CHANNEL, tr("Alertes serveurs"), NotificationManager.IMPORTANCE_HIGH)
            ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }

        fun schedule(ctx: Context) {
            val req = PeriodicWorkRequestBuilder<MonitorWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("monitor", ExistingPeriodicWorkPolicy.KEEP, req)
        }
    }
}
