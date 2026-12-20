package fr.shellfox.pvemobile.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import fr.shellfox.pvemobile.api.PveClient
import fr.shellfox.pvemobile.api.Resource
import fr.shellfox.pvemobile.api.guestIps
import fr.shellfox.pvemobile.api.splitTags
import fr.shellfox.pvemobile.data.ServerConfig
import fr.shellfox.pvemobile.data.ServerStore
import fr.shellfox.pvemobile.tr
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

private data class Hit(val server: ServerConfig, val r: Resource)

/** Recherche sur tous les serveurs : nom, ID, tag, nœud — et IP des invités allumés si demandé. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(onBack: () -> Unit, onGuest: (String, Resource) -> Unit, onNode: (String, String) -> Unit) {
    val ctx = LocalContext.current
    val servers by ServerStore.get(ctx).servers.collectAsState()
    var q by remember { mutableStateOf("") }
    var withIps by remember { mutableStateOf(false) }
    val ips = remember { mutableStateMapOf<String, List<String>>() } // "sid:vmid" → IP
    var scanning by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val all = rememberLoader(servers.map { it.id }.joinToString(), "search") {
        coroutineScope {
            servers.filter { !it.isPbs }.map { s -> async { runCatching { PveClient(s).resources().map { Hit(s, it) } }.getOrDefault(emptyList()) } }.awaitAll().flatten()
        }
    }
    LaunchedEffect(withIps, all.data) {
        val hits = all.data ?: return@LaunchedEffect
        if (!withIps) return@LaunchedEffect
        scanning = true
        val sem = Semaphore(6)
        coroutineScope {
            hits.filter { (it.r.type == "qemu" || it.r.type == "lxc") && it.r.isRunning && "${it.server.id}:${it.r.vmid}" !in ips }.map { h ->
                async { sem.withPermit { ips["${h.server.id}:${h.r.vmid}"] = PveClient(h.server).guestIps(h.r.node, h.r.guestType, h.r.vmid) } }
            }.awaitAll()
        }
        scanning = false
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(tr("Rechercher partout")) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Retour")) } },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            OutlinedTextField(
                q, { q = it }, leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true,
                placeholder = { Text(tr("Nom, ID, #tag, nœud ou IP")) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).focusRequester(focus),
            )
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(selected = withIps, onClick = { withIps = !withIps }, label = { Text(tr("Chercher aussi dans les IP")) })
                if (scanning) Text("  " + tr("interrogation des invités… %d", ips.size), style = MaterialTheme.typography.bodySmall)
            }
            if (all.loading || scanning) LinearProgressIndicator(Modifier.fillMaxWidth())
            val needle = q.trim().removePrefix("#")
            val hits = if (needle.isEmpty()) emptyList() else all.data.orEmpty().filter { h ->
                val r = h.r
                r.name.contains(needle, true) || (r.vmid > 0 && r.vmid.toString() == needle) || r.node.equals(needle, true) ||
                    splitTags(r.tags).any { it.equals(needle, true) || (q.startsWith("#") && it.startsWith(needle, true)) } ||
                    (withIps && ips["${h.server.id}:${r.vmid}"].orEmpty().any { it.startsWith(needle) })
            }.filter { it.r.type in setOf("qemu", "lxc", "node") }.sortedWith(compareBy({ it.r.type == "node" }, { it.server.label }, { it.r.vmid }))
            if (needle.isNotEmpty() && hits.isEmpty() && !all.loading) Text(tr("Aucun résultat"), Modifier.padding(16.dp))
            if (needle.isEmpty()) Text(tr("%d serveur(s), %d invités indexés.", servers.count { !it.isPbs }, all.data.orEmpty().count { it.r.type != "node" && it.r.type != "storage" }),
                Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall)
            LazyColumn(Modifier.fillMaxSize()) {
                items(hits, key = { it.server.id + it.r.id }) { h ->
                    if (h.r.type == "node") {
                        Row(Modifier.fillMaxWidth().clickable { onNode(h.server.id, h.r.node) }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Dns, null); Spacer(Modifier.width(12.dp))
                            Column { Text(tr("Nœud %s", h.r.node), style = MaterialTheme.typography.bodyLarge); Text(h.server.label, style = MaterialTheme.typography.bodySmall) }
                        }
                    } else Column {
                        GuestRow(h.r) { onGuest(h.server.id, h.r) }
                        val ip = ips["${h.server.id}:${h.r.vmid}"].orEmpty()
                        Text(h.server.label + if (ip.isNotEmpty()) " · " + ip.joinToString(", ") { it.substringBefore('/') } else "",
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 52.dp, bottom = 6.dp))
                    }
                }
            }
        }
    }
}
