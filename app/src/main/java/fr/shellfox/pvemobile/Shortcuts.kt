package fr.shellfox.pvemobile

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.service.quicksettings.TileService
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import fr.shellfox.pvemobile.api.Resource
import fr.shellfox.pvemobile.data.AppPrefs
import fr.shellfox.pvemobile.data.ServerConfig
import fr.shellfox.pvemobile.data.ServerStore
import kotlinx.coroutines.flow.MutableStateFlow

/** Raccourcis de l'icône (appui long) et liens pvemobile://open. */
object Shortcuts {
    /** Cible demandée par un raccourci ou la tuile, consommée par la navigation. */
    val pendingOpen = MutableStateFlow<Uri?>(null)

    fun openUri(sid: String, g: Resource? = null): Uri = Uri.Builder().scheme("pvemobile").authority("open").apply {
        appendQueryParameter("sid", sid)
        if (g != null) { appendQueryParameter("node", g.node); appendQueryParameter("type", g.type); appendQueryParameter("vmid", g.vmid.toString()) }
    }.build()

    private fun intent(ctx: Context, uri: Uri) = Intent(Intent.ACTION_VIEW, uri, ctx, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    /** Un raccourci par invité favori du serveur (Android en garde 4 à 5 visibles ; les plus anciens sortent). */
    fun publishFavorites(ctx: Context, server: ServerConfig, res: List<Resource>) = runCatching {
        val prefs = AppPrefs.get(ctx)
        val favs = prefs.favorites.value
        val icon = IconCompat.createWithResource(ctx, R.mipmap.ic_launcher)
        res.filter { (it.type == "qemu" || it.type == "lxc") && prefs.favKey(server.id, it.vmid) in favs }.take(4).forEach { g ->
            val sc = ShortcutInfoCompat.Builder(ctx, "g-${server.id}-${g.vmid}")
                .setShortLabel(g.name.ifBlank { "${g.vmid}" }.take(24))
                .setLongLabel("${g.name} (${g.vmid}) · ${server.label}".take(48))
                .setIcon(icon)
                .setIntent(intent(ctx, openUri(server.id, g)))
                .build()
            ShortcutManagerCompat.pushDynamicShortcut(ctx, sc)
        }
        // Les favoris retirés ne doivent plus apparaître.
        val keep = res.filter { prefs.favKey(server.id, it.vmid) in favs }.map { "g-${server.id}-${it.vmid}" }.toSet()
        val stale = ShortcutManagerCompat.getDynamicShortcuts(ctx).map { it.id }.filter { it.startsWith("g-${server.id}-") && it !in keep }
        if (stale.isNotEmpty()) ShortcutManagerCompat.removeDynamicShortcuts(ctx, stale)
    }

    fun publishServers(ctx: Context, servers: List<ServerConfig>) = runCatching {
        val icon = IconCompat.createWithResource(ctx, R.mipmap.ic_launcher)
        servers.take(2).forEach { s ->
            ShortcutManagerCompat.pushDynamicShortcut(ctx, ShortcutInfoCompat.Builder(ctx, "s-${s.id}")
                .setShortLabel(s.label.take(24)).setIcon(icon).setIntent(intent(ctx, openUri(s.id))).build())
        }
    }
}

/** Tuile de réglages rapides : ouvre directement le premier serveur. */
class QuickTile : TileService() {
    override fun onClick() {
        super.onClick()
        val first = ServerStore.get(this).servers.value.firstOrNull()
        val uri = first?.let { Shortcuts.openUri(it.id) } ?: Uri.parse("pvemobile://open")
        val i = Intent(Intent.ACTION_VIEW, uri, this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(android.app.PendingIntent.getActivity(this, 0, i, android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT))
        } else {
            @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated") startActivityAndCollapse(i)
        }
    }
}
