package fr.shellfox.pvemobile.work

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import fr.shellfox.pvemobile.MainActivity
import fr.shellfox.pvemobile.api.PveClient
import fr.shellfox.pvemobile.api.vzdumpArgs
import fr.shellfox.pvemobile.api.wakeNode
import fr.shellfox.pvemobile.data.ServerStore
import fr.shellfox.pvemobile.tr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Bouton d'une notification : ouvrir un écran de l'appli, ou agir sans l'ouvrir. */
sealed class NotifAction(val label: String) {
    abstract fun pending(ctx: Context, requestCode: Int, notifId: Int): PendingIntent

    class Open(label: String, private val uri: Uri) : NotifAction(label) {
        override fun pending(ctx: Context, requestCode: Int, notifId: Int): PendingIntent =
            PendingIntent.getActivity(ctx, requestCode, Intent(Intent.ACTION_VIEW, uri, ctx, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    class Broadcast(label: String, private val action: String, private val sid: String, private val node: String, private val upid: String? = null) : NotifAction(label) {
        override fun pending(ctx: Context, requestCode: Int, notifId: Int): PendingIntent =
            PendingIntent.getBroadcast(ctx, requestCode, Intent(ctx, NotifActionReceiver::class.java).apply {
                putExtra("action", action); putExtra("sid", sid); putExtra("node", node); putExtra("upid", upid); putExtra("notif", notifId)
            }, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}

/** Exécute « Réessayer » (relance le même vzdump) et « Réveiller » (Wake-on-LAN) depuis la notification. */
class NotifActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val pending = goAsync()
        val app = ctx.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            val msg = runCatching {
                val server = ServerStore.get(app).get(intent.getStringExtra("sid") ?: error("sid")) ?: error(tr("serveur supprimé"))
                val c = PveClient(server)
                val node = intent.getStringExtra("node") ?: error("node")
                when (intent.getStringExtra("action")) {
                    "wake" -> { c.wakeNode(node); tr("Paquet de réveil envoyé à %s", node) }
                    "retry" -> {
                        val args = c.vzdumpArgs(node, intent.getStringExtra("upid") ?: error("upid")) ?: error(tr("commande de sauvegarde introuvable dans le journal"))
                        // On ne rejoue que les options connues de vzdump, rien d'autre.
                        val allowed = setOf("vmid", "all", "storage", "mode", "compress", "notes-template", "protected", "exclude", "pool", "remove", "zstd", "fleecing")
                        c.post("/nodes/$node/vzdump", args.filterKeys { it in allowed })
                        tr("Sauvegarde relancée sur %s", node)
                    }
                    else -> error("?")
                }
            }.getOrElse { tr("Échec : %s", it.message ?: it.javaClass.simpleName) }
            withContext(Dispatchers.Main) {
                Toast.makeText(app, msg, Toast.LENGTH_LONG).show()
                androidx.core.app.NotificationManagerCompat.from(app).cancel(intent.getIntExtra("notif", 0))
            }
            pending.finish()
        }
    }
}
