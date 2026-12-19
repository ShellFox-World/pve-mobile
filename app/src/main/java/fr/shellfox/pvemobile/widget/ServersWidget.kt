package fr.shellfox.pvemobile.widget

import fr.shellfox.pvemobile.tr
import fr.shellfox.pvemobile.I18n
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import fr.shellfox.pvemobile.MainActivity
import fr.shellfox.pvemobile.api.PveClient
import fr.shellfox.pvemobile.data.AuthMode
import fr.shellfox.pvemobile.data.ServerStore
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Serializable
data class WidgetServer(val name: String, val ok: Boolean, val nodesUp: Int, val nodes: Int, val running: Int, val guests: Int, val error: String? = null)

@Serializable
data class WidgetState(val servers: List<WidgetServer> = emptyList(), val updated: Long = 0)

/** Données du widget : calculées par WidgetUpdater, stockées en clair (aucun secret, juste des compteurs). */
object WidgetUpdater {
    private val json = Json { ignoreUnknownKeys = true }

    fun load(ctx: Context): WidgetState =
        ctx.getSharedPreferences("widget", Context.MODE_PRIVATE).getString("state", null)
            ?.let { runCatching { json.decodeFromString<WidgetState>(it) }.getOrNull() } ?: WidgetState()

    suspend fun refresh(ctx: Context) {
        val servers = ServerStore.get(ctx).servers.value
            // le mot de passe + 2FA ne peut pas servir en arrière-plan : tokens et démo seulement
            .filter { !it.isPbs && (it.demo || it.authMode == AuthMode.TOKEN) }
            .take(5)
            .map { s ->
                try {
                    val res = PveClient(s).resources()
                    val nodes = res.filter { it.type == "node" }
                    val guests = res.filter { (it.type == "qemu" || it.type == "lxc") && !it.template }
                    WidgetServer(s.label, nodes.all { it.isRunning }, nodes.count { it.isRunning }, nodes.size, guests.count { it.isRunning }, guests.size)
                } catch (e: Exception) {
                    WidgetServer(s.label, false, 0, 0, 0, 0, e.message?.take(40) ?: tr("injoignable"))
                }
            }
        ctx.getSharedPreferences("widget", Context.MODE_PRIVATE).edit()
            .putString("state", json.encodeToString(WidgetState(servers, System.currentTimeMillis()))).apply()
        ServersWidget().updateAll(ctx)
    }
}

class RefreshAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) = WidgetUpdater.refresh(context)
}

class ServersWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val state = WidgetUpdater.load(context)
        provideContent { Content(state) }
    }

    @Composable
    private fun Content(state: WidgetState) {
        val bg = ColorProvider(Color(0xFF16181D)); val fg = ColorProvider(Color(0xFFE6E6E6))
        val muted = ColorProvider(Color(0xFFA9AEB8)); val orange = ColorProvider(Color(0xFFF26B1D))
        Column(
            GlanceModifier.fillMaxSize().background(bg).cornerRadius(20.dp).padding(14.dp)
                .clickable(actionStartActivity<MainActivity>()),
        ) {
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(">_ PVE Mobile", style = TextStyle(color = orange, fontWeight = FontWeight.Bold, fontSize = 14.sp), modifier = GlanceModifier.defaultWeight())
                Text("⟳", style = TextStyle(color = muted, fontSize = 18.sp), modifier = GlanceModifier.clickable(actionRunCallback<RefreshAction>()).padding(horizontal = 6.dp))
            }
            Spacer(GlanceModifier.height(6.dp))
            if (state.servers.isEmpty()) {
                Text(tr("Touche ⟳ pour charger tes serveurs (token API ou démo)."), style = TextStyle(color = muted, fontSize = 12.sp))
            }
            state.servers.forEach { s ->
                Row(GlanceModifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(GlanceModifier.size(9.dp).cornerRadius(5.dp).background(ColorProvider(if (s.ok) Color(0xFF2ECC71) else Color(0xFFE74C3C)))) {}
                    Spacer(GlanceModifier.width(8.dp))
                    Text(s.name, style = TextStyle(color = fg, fontSize = 13.sp, fontWeight = FontWeight.Medium), maxLines = 1, modifier = GlanceModifier.defaultWeight())
                    Text(
                        s.error ?: tr("%d/%d nœuds · %d/%d actifs", s.nodesUp, s.nodes, s.running, s.guests),
                        style = TextStyle(color = muted, fontSize = 11.sp), maxLines = 1,
                    )
                }
            }
            if (state.updated > 0) {
                Spacer(GlanceModifier.height(4.dp))
                Text(tr("Mis à jour à ") + SimpleDateFormat("HH:mm", Locale.FRANCE).format(Date(state.updated)), style = TextStyle(color = muted, fontSize = 10.sp))
            }
        }
    }
}

class ServersWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ServersWidget()
}
