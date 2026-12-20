package fr.shellfox.pvemobile.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import fr.shellfox.pvemobile.api.PveClient
import fr.shellfox.pvemobile.api.certificates
import fr.shellfox.pvemobile.api.haStatus
import fr.shellfox.pvemobile.api.lng
import fr.shellfox.pvemobile.api.nodeDisks
import fr.shellfox.pvemobile.api.servedCert
import fr.shellfox.pvemobile.api.str
import fr.shellfox.pvemobile.api.zfsPools
import fr.shellfox.pvemobile.data.ServerConfig
import fr.shellfox.pvemobile.data.ServerStore
import fr.shellfox.pvemobile.tr
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** Un problème détecté. level : 2 = erreur, 1 = avertissement, 0 = info. */
data class Issue(val level: Int, val server: ServerConfig, val title: String, val detail: String, val node: String? = null, val upid: String? = null)

/** Fait le tour de tous les serveurs et liste ce qui demande de l'attention. */
suspend fun collectIssues(servers: List<ServerConfig>): List<Issue> = coroutineScope {
    val now = System.currentTimeMillis() / 1000
    servers.map { s ->
        async {
            val out = mutableListOf<Issue>()
            val c = PveClient(s)
            if (s.isPbs) {
                runCatching { c.pbsDatastores() }.onFailure { out += Issue(2, s, tr("Serveur injoignable"), it.message.orEmpty()) }.getOrNull()?.forEach { d ->
                    val total = d.lng("total"); val used = d.lng("used")
                    if (total > 0 && used * 100 / total >= 90) out += Issue(1, s, tr("Datastore %s presque plein", d.str("store") ?: "?"), "${bytes(used)} / ${bytes(total)}")
                }
                return@async out
            }
            val res = runCatching { c.resources() }.getOrElse { out += Issue(2, s, tr("Serveur injoignable"), it.message.orEmpty()); return@async out }
            val nodes = res.filter { it.type == "node" }
            nodes.filter { !it.isRunning }.forEach { out += Issue(2, s, tr("Nœud %s hors ligne", it.node), "", it.node) }
            res.filter { it.type == "storage" && it.isRunning && it.maxdisk > 0 && it.disk * 100 / it.maxdisk >= 90 }
                .distinctBy { it.storage + if (it.id.contains("shared")) "" else it.node }
                .forEach { out += Issue(1, s, tr("Stockage %s plein à %d %%", it.storage, (it.disk * 100 / it.maxdisk).toInt()), "${it.node} · ${bytes(it.disk)} / ${bytes(it.maxdisk)}", it.node) }
            runCatching { c.clusterTasks() }.getOrNull()
                ?.filter { it.endtime > now - 86400 && it.status != null && it.status != "OK" && !it.status.startsWith("WARNINGS") }
                ?.take(10)?.forEach { t -> out += Issue(2, s, (if (t.type == "vzdump") tr("Sauvegarde en échec") else tr("Tâche en échec : %s", t.type)) + " ${t.id}", "${t.node} · ${date(t.starttime)} · ${t.status}", t.node, t.upid) }
            runCatching { c.haStatus() }.getOrNull()?.filter { it.str("type") == "service" && it.str("state") in setOf("error", "fence", "recovery") }
                ?.forEach { out += Issue(2, s, tr("HA : %s en %s", it.str("sid") ?: "?", it.str("state") ?: "?"), it.str("node").orEmpty()) }
            nodes.filter { it.isRunning }.map { n ->
                async {
                    val o = mutableListOf<Issue>()
                    runCatching { c.nodeDisks(n.node) }.getOrNull()?.filter { (it.str("health") ?: "UNKNOWN") !in setOf("PASSED", "OK", "UNKNOWN") }
                        ?.forEach { o += Issue(2, s, tr("Disque %s : SMART %s", it.str("devpath") ?: "?", it.str("health") ?: "?"), "${n.node} · ${it.str("model").orEmpty()}", n.node) }
                    runCatching { c.zfsPools(n.node) }.getOrNull()?.filter { it.str("health") != "ONLINE" }
                        ?.forEach { o += Issue(2, s, tr("Pool ZFS %s : %s", it.str("name") ?: "?", it.str("health") ?: "?"), n.node, n.node) }
                    runCatching { servedCert(c.certificates(n.node)) }.getOrNull()?.let { cert ->
                        val days = (cert.lng("notafter") - now) / 86400
                        if (cert.lng("notafter") > 0 && days < 30) o += Issue(if (days < 0) 2 else 1, s, if (days < 0) tr("Certificat expiré sur %s", n.node) else tr("Certificat de %s : expire dans %d jours", n.node, days), "", n.node)
                    }
                    runCatching { c.aptUpdates(n.node) }.getOrNull()?.size?.takeIf { it > 0 }
                        ?.let { o += Issue(0, s, tr("%d mise(s) à jour sur %s", it, n.node), "", n.node) }
                    o
                }
            }.awaitAll().forEach { out += it }
            out
        }
    }.awaitAll().flatten().sortedWith(compareByDescending<Issue> { it.level }.thenBy { it.server.label })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HealthScreen(onBack: () -> Unit, onNode: (String, String) -> Unit, onTask: (String, String, String) -> Unit) {
    val servers by ServerStore.get(LocalContext.current).servers.collectAsState()
    val state = rememberLoader(servers.map { it.id }.joinToString(), "health") { collectIssues(servers.filter { !it.demo || servers.size == 1 }) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(tr("Santé de l'infrastructure")) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Retour")) } },
            )
        },
    ) { pad ->
        PullToRefreshBox(isRefreshing = state.loading && state.data != null, onRefresh = { state.refresh() }, modifier = Modifier.padding(pad).fillMaxSize()) {
            val list = state.data
            when {
                list == null -> Column { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(tr("Tour des serveurs, disques, pools, tâches et certificats…"), Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall) }
                list.isEmpty() -> Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.CheckCircle, null, tint = Green, modifier = Modifier.padding(16.dp))
                    Text(tr("Tout va bien sur %d serveur(s).", servers.size), style = MaterialTheme.typography.titleMedium)
                }
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    item {
                        SectionCard {
                            Text(tr("%d erreur(s) · %d avertissement(s) · %d info(s)", list.count { it.level == 2 }, list.count { it.level == 1 }, list.count { it.level == 0 }),
                                style = MaterialTheme.typography.titleSmall, color = if (list.any { it.level == 2 }) Red else Orange)
                        }
                    }
                    items(list.size) { i ->
                        val it = list[i]
                        Row(
                            Modifier.fillMaxWidth().clickable(enabled = it.node != null) {
                                if (it.upid != null && it.node != null) onTask(it.server.id, it.node, it.upid) else if (it.node != null) onNode(it.server.id, it.node)
                            }.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(when (it.level) { 2 -> Icons.Default.Error; 1 -> Icons.Default.Warning; else -> Icons.Default.Info }, null,
                                tint = when (it.level) { 2 -> Red; 1 -> Orange; else -> MaterialTheme.colorScheme.primary })
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(it.title, style = MaterialTheme.typography.bodyLarge)
                                Text(listOf(it.server.label, it.detail).filter { d -> d.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, maxLines = 2)
                            }
                        }
                        HorizontalDivider()
                    }
                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }
}
