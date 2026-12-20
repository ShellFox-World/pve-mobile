package fr.shellfox.pvemobile.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.shellfox.pvemobile.api.PveClient
import fr.shellfox.pvemobile.api.diskSmart
import fr.shellfox.pvemobile.api.int
import fr.shellfox.pvemobile.api.journal
import fr.shellfox.pvemobile.api.lng
import fr.shellfox.pvemobile.api.nodeDisks
import fr.shellfox.pvemobile.api.objects
import fr.shellfox.pvemobile.api.str
import fr.shellfox.pvemobile.api.syslog
import fr.shellfox.pvemobile.api.zfsPool
import fr.shellfox.pvemobile.api.zfsPools
import fr.shellfox.pvemobile.tr
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonObject

/** Disques physiques (SMART, usure) et pools ZFS d'un nœud. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DisksScreen(serverId: String, node: String, onBack: () -> Unit) {
    val server = rememberServer(serverId) ?: return
    val client = remember(server) { PveClient(server) }
    val state = rememberLoader(server, node, "disks") {
        coroutineScope {
            val d = async { client.nodeDisks(node).sortedBy { it.str("devpath") } }
            val z = async { runCatching { client.zfsPools(node) }.getOrDefault(emptyList()) }
            d.await() to z.await()
        }
    }
    var smartOf by remember { mutableStateOf<JsonObject?>(null) }
    var poolOf by remember { mutableStateOf<String?>(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(tr("Disques · %s", node)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Retour")) } },
                actions = { IconButton(onClick = { state.refresh() }) { Icon(Icons.Default.Refresh, tr("Actualiser")) } },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.error?.let { ErrorPanel(it, server) { state.refresh() }; return@Column }
            val (disks, pools) = state.data ?: return@Column
            LazyColumn(Modifier.fillMaxSize()) {
                if (pools.isNotEmpty()) {
                    item { SectionCard(tr("Pools ZFS (%d)", pools.size)) {} }
                    items(pools, key = { "z-" + it.str("name") }) { p ->
                        val h = p.str("health") ?: "?"
                        Row(Modifier.fillMaxWidth().clickable { poolOf = p.str("name") }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            StatusDot(when (h) { "ONLINE" -> "online"; "DEGRADED" -> "paused"; else -> "error" })
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text("${p.str("name")} · $h", style = MaterialTheme.typography.bodyLarge, color = if (h == "ONLINE") MaterialTheme.colorScheme.onSurface else Red)
                                UsageBar(tr("Occupation"), frac(p.lng("alloc"), p.lng("size")), "${bytes(p.lng("alloc"))} / ${bytes(p.lng("size"))}")
                                Text(tr("Fragmentation %d %% · dédup %s", p.int("frag"), p.str("dedup") ?: "1.00"), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        HorizontalDivider()
                    }
                }
                item { SectionCard(tr("Disques (%d)", disks.size)) { if (disks.isEmpty()) Text(tr("Aucun disque visible")) } }
                items(disks, key = { "d-" + it.str("devpath") }) { d ->
                    val health = d.str("health") ?: "UNKNOWN"
                    val ok = health == "PASSED" || health == "OK"
                    Row(Modifier.fillMaxWidth().clickable { smartOf = d }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        StatusDot(if (ok) "online" else if (health == "UNKNOWN") "unknown" else "error")
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("${d.str("devpath")} · ${bytes(d.lng("size"))} · ${d.str("type")?.uppercase() ?: ""}", style = MaterialTheme.typography.bodyLarge)
                            Text(listOfNotNull(d.str("model"), d.str("serial"), d.str("used")?.let { tr("utilisé : %s", it) }).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                            val wear = d["wearout"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }?.toIntOrNull()
                            Text(
                                tr("SMART : %s", health) + (wear?.let { tr(" · usure restante %d %%", it) } ?: ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (!ok && health != "UNKNOWN") Red else if (wear != null && wear < 20) Orange else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    HorizontalDivider()
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
    smartOf?.let { d -> SmartDialog(client, node, d.str("devpath") ?: "") { smartOf = null } }
    poolOf?.let { p -> ZfsDialog(client, node, p) { poolOf = null } }
}

@Composable
private fun SmartDialog(client: PveClient, node: String, dev: String, onDismiss: () -> Unit) {
    val s = rememberLoader(node, dev, "smart") { client.diskSmart(node, dev) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("SMART · $dev") },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                if (s.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                s.error?.let { Text(it.message ?: tr("Erreur"), color = Red) }
                val d = s.data ?: return@Column
                Text(tr("Santé : %s", d.str("health") ?: "?"), style = MaterialTheme.typography.titleSmall)
                d.str("text")?.let { SelectionContainer { Text(it, fontFamily = FontFamily.Monospace, fontSize = 11.sp) } }
                val attrs = d["attributes"].objects()
                // Attributs à surveiller en priorité
                val watch = setOf(5, 187, 188, 197, 198, 199, 9, 194, 231, 233, 177)
                attrs.sortedBy { if (it.int("id") in watch) 0 else 1 }.forEach { a ->
                    val failing = a.str("fail")?.let { it != "-" && it.isNotBlank() } == true
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                        Text(a.str("name") ?: "#${a.int("id")}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = if (failing) Red else MaterialTheme.colorScheme.onSurface)
                        Text(a.str("raw") ?: a.str("value") ?: "", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Fermer")) } },
    )
}

@Composable
private fun ZfsDialog(client: PveClient, node: String, pool: String, onDismiss: () -> Unit) {
    val s = rememberLoader(node, pool, "zfs") { client.zfsPool(node, pool) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ZFS · $pool") },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (s.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                s.error?.let { Text(it.message ?: tr("Erreur"), color = Red) }
                val d = s.data ?: return@Column
                KeyValue(tr("État"), d.str("state") ?: "?")
                d.str("status")?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Orange) }
                d.str("action")?.let { Text(tr("Action conseillée : %s", it), style = MaterialTheme.typography.bodySmall) }
                d.str("scan")?.let { KeyValue(tr("Dernier scrub"), it) }
                d.str("errors")?.let { KeyValue(tr("Erreurs"), it) }
                // Arbre des vdevs aplati (pas de récursion composable)
                val rows = mutableListOf<Pair<Int, JsonObject>>()
                fun walk(o: JsonObject, depth: Int) { o["children"].objects().forEach { c -> rows += depth to c; walk(c, depth + 1) } }
                walk(d, 0)
                rows.forEach { (depth, c) ->
                    Text("  ".repeat(depth) + "${c.str("name")} — ${c.str("state") ?: ""}" +
                        listOf("read", "write", "cksum").mapNotNull { k -> c.int(k).takeIf { it > 0 }?.let { "$k $it" } }.joinToString(" ", prefix = " "),
                        fontFamily = FontFamily.Monospace, fontSize = 12.sp,
                        color = if ((c.str("state") ?: "ONLINE") == "ONLINE") MaterialTheme.colorScheme.onSurface else Red)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Fermer")) } },
    )
}

private val SERVICES = listOf("pveproxy", "pvedaemon", "pve-cluster", "corosync", "pvescheduler", "pve-ha-lrm", "pve-firewall", "cron")
private val ERR_RE = Regex("error|fail|critical|crit|panic|denied|segfault|i/o error|timeout|oom|unable", RegexOption.IGNORE_CASE)

/** Journal du nœud : journal systemd, ou syslog filtré par service. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogScreen(serverId: String, node: String, onBack: () -> Unit) {
    val server = rememberServer(serverId) ?: return
    val client = remember(server) { PveClient(server) }
    var service by remember { mutableStateOf<String?>(null) }
    var errorsOnly by remember { mutableStateOf(false) }
    var q by remember { mutableStateOf("") }
    val state = rememberLoader(server, node, service, "log") {
        if (service == null) runCatching { client.journal(node, 800) }.getOrElse { client.syslog(node, 800).map { it.t } }
        else client.syslog(node, 800, service).map { it.t }
    }
    val list = rememberLazyListState()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(tr("Journal · %s", node)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Retour")) } },
                actions = { IconButton(onClick = { state.refresh() }) { Icon(Icons.Default.Refresh, tr("Actualiser")) } },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            OutlinedTextField(q, { q = it }, leadingIcon = { Icon(Icons.Default.Search, null) }, placeholder = { Text(tr("Filtrer le texte")) },
                singleLine = true, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = errorsOnly, onClick = { errorsOnly = !errorsOnly }, label = { Text(tr("Erreurs seulement")) })
                FilterChip(selected = service == null, onClick = { service = null }, label = { Text(tr("Tout")) })
                SERVICES.forEach { s -> FilterChip(selected = service == s, onClick = { service = if (service == s) null else s }, label = { Text(s) }) }
            }
            if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.error?.let { ErrorPanel(it, server) { state.refresh() }; return@Column }
            val lines = state.data.orEmpty().filter { (!errorsOnly || ERR_RE.containsMatchIn(it)) && (q.isBlank() || it.contains(q, true)) }
            LaunchedEffect(lines.size) { if (lines.isNotEmpty()) list.scrollToItem(lines.size - 1) }
            if (lines.isEmpty() && !state.loading) Text(tr("Aucune ligne"), Modifier.padding(16.dp))
            SelectionContainer {
                LazyColumn(Modifier.fillMaxSize().padding(horizontal = 8.dp), state = list) {
                    items(lines.size) { i ->
                        val l = lines[i]
                        Text(l, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 14.sp,
                            color = if (ERR_RE.containsMatchIn(l)) Red else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(vertical = 1.dp))
                    }
                }
            }
        }
    }
}
