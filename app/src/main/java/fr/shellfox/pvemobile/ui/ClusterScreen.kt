package fr.shellfox.pvemobile.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Sync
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.shellfox.pvemobile.api.PveApiException
import fr.shellfox.pvemobile.api.PveClient
import fr.shellfox.pvemobile.api.cephStatus
import fr.shellfox.pvemobile.api.dbl
import fr.shellfox.pvemobile.api.haStatus
import fr.shellfox.pvemobile.api.int
import fr.shellfox.pvemobile.api.lng
import fr.shellfox.pvemobile.api.obj
import fr.shellfox.pvemobile.api.objects
import fr.shellfox.pvemobile.api.replicationJobs
import fr.shellfox.pvemobile.api.replicationRunNow
import fr.shellfox.pvemobile.api.replicationStatus
import fr.shellfox.pvemobile.api.str
import fr.shellfox.pvemobile.tr
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonObject

private data class ClusterData(
    val ceph: JsonObject?, val cephError: String?,
    val ha: List<JsonObject>, val haError: String?,
    val repl: List<Pair<JsonObject, JsonObject?>>, val replError: String?,
)

/** Ceph, haute disponibilité et réplication : lecture, plus « répliquer maintenant ». */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClusterScreen(serverId: String, onBack: () -> Unit) {
    val server = rememberServer(serverId) ?: return
    val client = remember(server) { PveClient(server) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val state = rememberLoader(server, "cluster") {
        coroutineScope {
            fun why(e: Throwable) = (e as? PveApiException)?.message ?: e.message ?: e.javaClass.simpleName
            val ceph = async { runCatching { client.cephStatus() } }
            val ha = async { runCatching { client.haStatus() } }
            val repl = async {
                runCatching {
                    val jobs = client.replicationJobs()
                    val nodes = client.resources("node").filter { it.status == "online" }.map { it.node }
                    val status = nodes.flatMap { n -> runCatching { client.replicationStatus(n) }.getOrDefault(emptyList()) }.associateBy { it.str("id") }
                    jobs.map { it to status[it.str("id")] }
                }
            }
            val c = ceph.await(); val h = ha.await(); val r = repl.await()
            ClusterData(c.getOrNull(), c.exceptionOrNull()?.let(::why), h.getOrDefault(emptyList()), h.exceptionOrNull()?.let(::why),
                r.getOrDefault(emptyList()), r.exceptionOrNull()?.let(::why))
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(tr("Cluster · %s", server.label)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Retour")) } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        PullToRefreshBox(isRefreshing = state.loading && state.data != null, onRefresh = { state.refresh() }, modifier = Modifier.padding(pad).fillMaxSize()) {
            val d = state.data
            when {
                state.error != null && d == null -> ErrorPanel(state.error!!, server) { state.refresh() }
                d == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    item { CephCard(d) }
                    item { HaCard(d) }
                    item {
                        SectionCard(tr("Réplication (%d)", d.repl.size)) {
                            when {
                                d.replError != null -> Text(d.replError, color = Red, style = MaterialTheme.typography.bodySmall)
                                d.repl.isEmpty() -> Text(tr("Aucune tâche de réplication. La réplication ZFS se configure par invité dans l'interface Proxmox."), style = MaterialTheme.typography.bodySmall)
                            }
                            d.repl.forEach { (job, st) ->
                                val fails = st?.int("fail_count") ?: 0
                                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    StatusDot(when { job.int("disable") == 1 -> "stopped"; fails > 0 -> "error"; else -> "online" })
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text("${job.str("id")} → ${job.str("target")}", style = MaterialTheme.typography.bodyLarge)
                                        val det = listOfNotNull(
                                            job.str("schedule")?.let { tr("planif. %s", it) } ?: tr("toutes les 15 min"),
                                            st?.lng("last_sync")?.takeIf { it > 0 }?.let { tr("dernière %s", date(it)) },
                                            st?.lng("next_sync")?.takeIf { it > 0 }?.let { tr("prochaine %s", date(it)) },
                                            if (job.int("disable") == 1) tr("désactivée") else null,
                                        ).joinToString(" · ")
                                        Text(det, style = MaterialTheme.typography.bodySmall)
                                        if (fails > 0) Text(tr("%d échec(s) : %s", fails, st?.str("error").orEmpty().take(140)), color = Red, style = MaterialTheme.typography.bodySmall)
                                    }
                                    val node = st?.str("source") ?: job.str("source")
                                    if (node != null && job.int("disable") != 1) IconButton(onClick = {
                                        scope.runAction(snackbar, tr("Réplication lancée"), onDone = { state.refresh() }) { client.replicationRunNow(node, job.str("id")!!) }
                                    }) { Icon(Icons.Default.Sync, tr("Répliquer maintenant")) }
                                }
                            }
                        }
                    }
                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }
}

@Composable
private fun CephCard(d: ClusterData) {
    SectionCard("Ceph") {
        val c = d.ceph
        if (c == null) {
            val notInstalled = d.cephError.orEmpty().let { it.contains("not installed", true) || it.contains("not initialized", true) || it.contains("binary not", true) || it.contains("No such file", true) || it.contains("rados", true) }
            Text(if (notInstalled) tr("Ceph n'est pas installé sur ce cluster.") else (d.cephError ?: tr("Indisponible")), style = MaterialTheme.typography.bodySmall)
            return@SectionCard
        }
        val health = c.obj("health")?.str("status") ?: "?"
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusDot(when (health) { "HEALTH_OK" -> "online"; "HEALTH_WARN" -> "paused"; else -> "error" }, 12)
            Spacer(Modifier.width(8.dp))
            Text(health, style = MaterialTheme.typography.titleSmall, color = when (health) { "HEALTH_OK" -> Green; "HEALTH_WARN" -> Orange; else -> Red })
        }
        c.obj("health")?.obj("checks")?.forEach { (k, v) ->
            val o = v as? JsonObject ?: return@forEach
            Text("• " + (o.obj("summary")?.str("message") ?: k), style = MaterialTheme.typography.bodySmall,
                color = if (o.str("severity") == "HEALTH_ERR") Red else Orange)
        }
        val osd = c.obj("osdmap")?.let { it.obj("osdmap") ?: it }
        if (osd != null) KeyValue("OSD", tr("%d en ligne / %d · %d dans le cluster", osd.int("num_up_osds"), osd.int("num_osds"), osd.int("num_in_osds")))
        c.obj("monmap")?.get("mons")?.objects()?.let { mons -> KeyValue(tr("Moniteurs"), mons.mapNotNull { it.str("name") }.joinToString(", ")) }
        c.obj("pgmap")?.let { pg ->
            val total = pg.lng("bytes_total")
            if (total > 0) UsageBar(tr("Occupation"), frac(pg.lng("bytes_used"), total), "${bytes(pg.lng("bytes_used"))} / ${bytes(total)}")
            KeyValue("PG", pg.int("num_pgs").toString() + " · " + pg["pgs_by_state"].objects().joinToString(", ") { "${it.int("count")} ${it.str("state_name")}" })
            val rd = pg.dbl("read_bytes_sec"); val wr = pg.dbl("write_bytes_sec")
            if (rd > 0 || wr > 0) KeyValue(tr("E/S"), tr("lecture %s/s · écriture %s/s", bytes(rd.toLong()), bytes(wr.toLong())))
        }
    }
}

@Composable
private fun HaCard(d: ClusterData) {
    SectionCard(tr("Haute disponibilité")) {
        if (d.haError != null) { Text(d.haError, color = Red, style = MaterialTheme.typography.bodySmall); return@SectionCard }
        val quorum = d.ha.firstOrNull { it.str("type") == "quorum" }
        val master = d.ha.firstOrNull { it.str("type") == "master" }
        val services = d.ha.filter { it.str("type") == "service" }
        quorum?.let { KeyValue(tr("Quorum"), it.str("status") ?: "?") }
        master?.let { KeyValue(tr("Gestionnaire"), it.str("status") ?: "?") }
        d.ha.filter { it.str("type") == "lrm" }.forEach { KeyValue("LRM ${it.str("node")}", it.str("status") ?: "?") }
        if (services.isEmpty()) Text(tr("Aucune ressource en HA."), style = MaterialTheme.typography.bodySmall)
        services.forEach { s ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                val st = s.str("state") ?: s.str("status") ?: "?"
                StatusDot(when (st) { "started" -> "online"; "stopped", "disabled", "ignored" -> "stopped"; "error", "fence" -> "error"; else -> "paused" })
                Spacer(Modifier.width(10.dp))
                Text("${s.str("sid")} · ${s.str("node")}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Text(st, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
