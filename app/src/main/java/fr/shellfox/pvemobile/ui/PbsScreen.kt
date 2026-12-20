package fr.shellfox.pvemobile.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.shellfox.pvemobile.api.PveClient
import fr.shellfox.pvemobile.api.PveTask
import fr.shellfox.pvemobile.api.dbl
import fr.shellfox.pvemobile.api.lng
import fr.shellfox.pvemobile.api.obj
import fr.shellfox.pvemobile.api.str
import fr.shellfox.pvemobile.data.ServerConfig
import fr.shellfox.pvemobile.tr
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject

private data class PbsStore(val info: JsonObject, val groups: List<JsonObject>?)
private data class PbsData(val node: JsonObject?, val stores: List<PbsStore>, val tasks: List<PveTask>)

/** Tableau de bord d'un Proxmox Backup Server. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PbsScreen(serverId: String, onBack: () -> Unit, onTask: (PveTask) -> Unit, onGroup: (String, String, String) -> Unit = { _, _, _ -> }) {
    val server = rememberServer(serverId) ?: return
    val client = remember(server) { PveClient(server) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val state = rememberLoader(server) {
        coroutineScope {
            val n = async { runCatching { client.pbsNodeStatus() }.getOrNull() }
            val t = async { runCatching { client.pbsTasks(40) }.getOrDefault(emptyList()) }
            val stores = client.pbsDatastores().map { d ->
                async { PbsStore(d, runCatching { client.pbsGroups(d.str("store") ?: "") }.getOrNull()) }
            }.map { it.await() }
            PbsData(n.await(), stores, t.await())
        }
    }
    LaunchedEffect(state) { while (true) { delay(15_000); if (state.error == null) state.refresh() } }
    var confirm by remember { mutableStateOf<Pair<String, String>?>(null) } // action, datastore

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(server.label) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Retour")) } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        PullToRefreshBox(
            isRefreshing = state.loading && state.data != null,
            onRefresh = { state.refresh() },
            modifier = Modifier.fillMaxSize().padding(pad),
        ) {
            val data = state.data
            val err = state.error
            when {
                err != null && data == null -> ErrorPanel(err, server) { state.refresh() }
                data == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    data.node?.let { n ->
                        item {
                            SectionCard(tr("Serveur")) {
                                val mem = n.obj("memory")
                                UsageBar("CPU", n.dbl("cpu").toFloat(), pct(n.dbl("cpu")))
                                if (mem != null) {
                                    val used = mem.lng("used"); val total = mem.lng("total").coerceAtLeast(1)
                                    UsageBar(tr("Mémoire"), used.toFloat() / total, "${bytes(used)} / ${bytes(total)}")
                                }
                                KeyValue(tr("Disponible depuis"), uptime(n.lng("uptime")))
                            }
                        }
                    }
                    item { SectionCard(tr("Datastores (%d)", data.stores.size)) { if (data.stores.isEmpty()) Text(tr("Aucun datastore")) } }
                    items(data.stores, key = { "ds-" + (it.info.str("store") ?: "") }) { ds ->
                        val name = ds.info.str("store") ?: "?"
                        val total = ds.info.lng("total").coerceAtLeast(1)
                        val used = ds.info.lng("used")
                        SectionCard(name) {
                            UsageBar(tr("Occupation"), used.toFloat() / total, "${bytes(used)} / ${bytes(total)}")
                            ds.info.lng("estimated-full-date").takeIf { it > 0 }?.let { KeyValue(tr("Plein estimé le"), date(it)) }
                            ds.groups?.let { g ->
                                val snaps = g.sumOf { it.lng("backup-count") }
                                KeyValue(tr("Groupes / sauvegardes"), "${g.size} / $snaps")
                                g.maxOfOrNull { it.lng("last-backup") }?.takeIf { it > 0 }?.let { KeyValue(tr("Dernière sauvegarde"), date(it)) }
                            }
                            ds.info.obj("gc-status")?.let { gc ->
                                val removed = gc.lng("removed-bytes")
                                if (gc.str("upid") != null) KeyValue(tr("Dernier GC"), if (removed > 0) tr("%s libérés", bytes(removed)) else tr("fait"))
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                AssistChip(onClick = { confirm = "gc" to name }, label = { Text(tr("Lancer le GC")) }, leadingIcon = { Icon(Icons.Default.CleaningServices, null) })
                                AssistChip(onClick = { confirm = "verify" to name }, label = { Text(tr("Vérifier")) }, leadingIcon = { Icon(Icons.Default.VerifiedUser, null) })
                            }
                            ds.groups?.sortedByDescending { it.lng("last-backup") }?.let { g ->
                                if (g.isNotEmpty()) Text(tr("Groupes (touche pour les sauvegardes)"), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 6.dp))
                                g.forEach { o ->
                                    Row(Modifier.fillMaxWidth().clickable { onGroup(name, o.str("backup-type") ?: "vm", o.str("backup-id") ?: "") }.padding(vertical = 6.dp)) {
                                        Text("${o.str("backup-type")}/${o.str("backup-id")}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                                        Text("${o.lng("backup-count")} · ${date(o.lng("last-backup"))}", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                    item { SectionCard(tr("Tâches récentes")) { if (data.tasks.isEmpty()) Text(tr("Aucune tâche")) } }
                    items(data.tasks, key = { "t-" + it.upid }) { t ->
                        Row(
                            Modifier.fillMaxWidth().clickable { onTask(t) }.padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            StatusDot(if (t.running) "paused" else if (t.ok) "online" else "error")
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(listOf(t.type, t.id).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
                                Text("${date(t.starttime)} · ${t.user}" + (t.status?.takeIf { !t.ok }?.let { " · $it" } ?: ""), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }

    confirm?.let { (action, store) ->
        ConfirmDialog(
            title = if (action == "gc") tr("Ramasse-miettes sur %s ?", store) else tr("Vérifier %s ?", store),
            text = if (action == "gc") tr("Supprime les morceaux qui ne servent plus à aucune sauvegarde. Peut durer longtemps sur un gros datastore.")
            else tr("Relit toutes les sauvegardes pour contrôler leur intégrité. Charge le disque pendant toute la durée."),
            confirm = tr("Lancer"),
            onConfirm = {
                scope.runAction(snackbar, tr("Tâche lancée"), onDone = { state.refresh() }) {
                    if (action == "gc") client.pbsGc(store) else client.pbsVerify(store)
                }
            },
            onDismiss = { confirm = null },
        )
    }
}

@Composable
fun PbsServerCard(server: ServerConfig, onClick: () -> Unit, onEdit: () -> Unit) {
    val summary = rememberLoader(server) { PveClient(server).pbsDatastores() }
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            val res = summary.data
            if (summary.loading && res == null) CircularProgressIndicator(Modifier.width(12.dp).height(12.dp), strokeWidth = 2.dp)
            else StatusDot(if (summary.error != null) "error" else if (res == null) "unknown" else "online", 12)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(server.label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("PBS · ${server.host}:${server.port}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    when {
                        summary.error != null -> summary.error?.message?.take(80) ?: tr("Erreur")
                        res != null -> {
                            val used = res.sumOf { it.lng("used") }; val total = res.sumOf { it.lng("total") }
                            tr("%d datastore(s) · %s / %s", res.size, bytes(used), bytes(total))
                        }
                        else -> tr("Connexion…")
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            IconButton(onClick = onEdit) { Icon(Icons.Default.Edit, tr("Modifier")) }
        }
    }
}
