package fr.shellfox.pvemobile.ui

import fr.shellfox.pvemobile.tr
import fr.shellfox.pvemobile.I18n
import androidx.compose.foundation.clickable
import fr.shellfox.pvemobile.api.wakeNode
import kotlinx.coroutines.launch
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.shellfox.pvemobile.api.PveClient
import fr.shellfox.pvemobile.api.PveTask
import fr.shellfox.pvemobile.api.Resource
import fr.shellfox.pvemobile.data.ServerConfig
import fr.shellfox.pvemobile.data.ServerStore
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

data class Overview(val resources: List<Resource>, val tasks: List<PveTask>)

@Composable
fun rememberServer(serverId: String): ServerConfig? {
    val store = ServerStore.get(LocalContext.current)
    val servers by store.servers.collectAsState()
    return servers.firstOrNull { it.id == serverId }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    serverId: String,
    onBack: () -> Unit,
    onNode: (String) -> Unit,
    onGuest: (Resource) -> Unit,
    onTask: (PveTask) -> Unit,
    onAlerts: () -> Unit = {},
    onAppStore: (String) -> Unit = {},
    onCluster: () -> Unit = {},
    onScheduler: () -> Unit = {},
    onUsers: () -> Unit = {},
    guestPane: (@Composable (Resource, () -> Unit) -> Unit)? = null,
    nodePane: (@Composable (String, () -> Unit) -> Unit)? = null,
) {
    val server = rememberServer(serverId) ?: return
    val client = remember(server) { PveClient(server) }
    val state = rememberLoader(server) {
        coroutineScope {
            val r = async { client.resources() }
            val t = async { runCatching { client.clusterTasks() }.getOrDefault(emptyList()) }
            Overview(r.await(), t.await())
        }
    }
    LaunchedEffect(state) {
        while (true) { delay(10_000); if (state.error == null) state.refresh() }
    }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf(tr("Nœuds"), tr("Invités"), tr("Stockage"), tr("Tâches"))
    val snackbar = remember { androidx.compose.material3.SnackbarHostState() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var bulk by remember { mutableStateOf<Pair<String, List<Resource>>?>(null) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // Raccourcis Android (appui long sur l'icône) vers les invités favoris de ce serveur.
    LaunchedEffect(state.data?.resources?.size) {
        state.data?.resources?.let { fr.shellfox.pvemobile.Shortcuts.publishFavorites(ctx, server, it) }
    }

    Scaffold(
        snackbarHost = { androidx.compose.material3.SnackbarHost(snackbar) },
        topBar = {
            Column {
                TopAppBar(
                    title = { Text(server.label) },
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Retour")) } },
                    actions = {
                        val firstNode = state.data?.resources?.filter { it.type == "node" && it.isRunning }?.map { it.node }?.sorted()?.firstOrNull()
                        if (firstNode != null) IconButton(onClick = { onAppStore(firstNode) }) { Icon(Icons.Default.Storefront, "App Store") }
                        var menu by remember { mutableStateOf(false) }
                        IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, tr("Plus")) }
                        androidx.compose.material3.DropdownMenu(menu, { menu = false }) {
                            androidx.compose.material3.DropdownMenuItem(text = { Text(tr("Alertes instantanées")) }, leadingIcon = { Icon(Icons.Default.NotificationsActive, null) }, onClick = { menu = false; onAlerts() })
                            androidx.compose.material3.DropdownMenuItem(text = { Text(tr("Planificateur")) }, leadingIcon = { Icon(Icons.Default.Schedule, null) }, onClick = { menu = false; onScheduler() })
                            androidx.compose.material3.DropdownMenuItem(text = { Text(tr("Ceph, HA et réplication")) }, leadingIcon = { Icon(Icons.Default.Hub, null) }, onClick = { menu = false; onCluster() })
                            androidx.compose.material3.DropdownMenuItem(text = { Text(tr("Utilisateurs et droits")) }, leadingIcon = { Icon(Icons.Default.Group, null) }, onClick = { menu = false; onUsers() })
                        }
                    },
                )
                PrimaryTabRow(selectedTabIndex = tab) {
                    tabs.forEachIndexed { i, t -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) }) }
                }
            }
        },
    ) { pad ->
        PullToRefreshBox(
            isRefreshing = state.loading && state.data != null,
            onRefresh = { state.refresh() },
            modifier = Modifier.fillMaxSize().padding(pad),
        ) {
            val data = state.data
            val err = state.error
            bulk?.let { (action, list) ->
                val label = when (action) { "start" -> tr("Démarrer"); "shutdown" -> tr("Éteindre"); else -> "Snapshot" }
                ConfirmDialog(
                    title = tr("%s %d invité(s) ?", label, list.size),
                    text = list.joinToString(", ") { "${it.vmid} ${it.name}" }.take(600),
                    confirm = label,
                    onConfirm = {
                        scope.launch {
                            var ok = 0
                            val stamp = java.time.LocalDateTime.now().toString().take(16).replace("-", "").replace(":", "").replace("T", "_")
                            list.forEach { g ->
                                val r = runCatching {
                                    when (action) {
                                        "snapshot" -> client.createSnapshot(g.node, g.guestType, g.vmid, "bulk_$stamp", tr("Snapshot groupé PVE Mobile"), false)
                                        "start" -> if (!g.isRunning) client.guestAction(g.node, g.guestType, g.vmid, "start") else Unit
                                        else -> if (g.isRunning) client.guestAction(g.node, g.guestType, g.vmid, "shutdown") else Unit
                                    }
                                }
                                if (r.isSuccess) ok++
                            }
                            snackbar.showSnackbar(tr("%d/%d actions lancées", ok, list.size))
                            state.refresh()
                        }
                    },
                    onDismiss = { bulk = null },
                )
            }
            when {
                err != null && data == null -> ErrorPanel(err, server) { state.refresh() }
                data == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                else -> TwoPane(
                    wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 840 && tab <= 1 && guestPane != null,
                    tab = tab, guestPane = guestPane, nodePane = nodePane,
                ) { openNode, openGuest -> when (tab) {
                    0 -> NodesTab(data.resources, openNode ?: onNode) { target ->
                        scope.runAction(snackbar, tr("Paquet de réveil envoyé à %s", target), onDone = { state.refresh() }) { client.wakeNode(target) }
                    }
                    1 -> GuestsTab(serverId, data.resources, openGuest ?: onGuest) { action, list -> bulk = action to list }
                    2 -> StorageTab(data.resources)
                    else -> TasksList(data.tasks, onTask)
                } }
            }
        }
    }
}

@Composable
private fun NodesTab(res: List<Resource>, onNode: (String) -> Unit, onWake: (String) -> Unit) {
    val nodes = res.filter { it.type == "node" }.sortedBy { it.name }
    val guests = res.filter { it.type == "qemu" || it.type == "lxc" }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 6.dp)) {
        items(nodes, key = { it.id }) { n ->
            Card(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).clickable { onNode(n.name) },
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            ) {
                Column(Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusDot(n.status)
                        Spacer(Modifier.width(8.dp))
                        Text(n.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        val g = guests.filter { it.node == n.name && !it.template }
                        Text(tr("%d/%d actifs", g.count { it.isRunning }, g.size), style = MaterialTheme.typography.labelMedium)
                    }
                    if (n.isRunning) {
                        UsageBar(tr("CPU (%d cœurs)", n.maxcpu), n.cpu.toFloat(), pct(n.cpu))
                        UsageBar("RAM", frac(n.mem, n.maxmem), "${bytes(n.mem)} / ${bytes(n.maxmem)}")
                        UsageBar(tr("Disque racine"), frac(n.disk, n.maxdisk), "${bytes(n.disk)} / ${bytes(n.maxdisk)}")
                        Text(tr("Uptime %s", uptime(n.uptime)), style = MaterialTheme.typography.bodySmall)
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(tr("Hors ligne"), color = Red, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            // Le paquet magique part d'un nœud allumé : inutile si tout le cluster est éteint.
                            if (nodes.any { it.isRunning }) androidx.compose.material3.TextButton(onClick = { onWake(n.name) }) { Text(tr("Réveiller")) }
                        }
                    }
                }
            }
        }
    }
}

fun frac(a: Long, b: Long) = if (b <= 0) 0f else a.toFloat() / b

@Composable
private fun GuestsTab(serverId: String, res: List<Resource>, onGuest: (Resource) -> Unit, onBulk: (String, List<Resource>) -> Unit) {
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    val prefs = fr.shellfox.pvemobile.data.AppPrefs.get(androidx.compose.ui.platform.LocalContext.current)
    val favs by prefs.favorites.collectAsState()
    fun isFav(g: Resource) = prefs.favKey(serverId, g.vmid) in favs
    // favoris en tête de liste
    val all = res.filter { it.type == "qemu" || it.type == "lxc" }.sortedWith(compareBy({ !isFav(it) }, { it.vmid }))
    val shown = all.filter {
        when (filter) { 1 -> it.isRunning; 2 -> !it.isRunning && !it.template; 3 -> it.template; 4 -> isFav(it); else -> true }
    }.filter {
        query.isBlank() || it.name.contains(query, true) || it.vmid.toString().contains(query) || it.tags.contains(query, true)
    }.filter { tag == null || tag in fr.shellfox.pvemobile.api.splitTags(it.tags) }
    val allTags = all.flatMap { fr.shellfox.pvemobile.api.splitTags(it.tags) }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            query, { query = it }, singleLine = true, placeholder = { Text(tr("Nom, VMID, tag…")) },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        )
        Row(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(tr("Tous %d", all.size), tr("Actifs"), tr("Arrêtés"), tr("Modèles"), tr("★ Favoris")).forEachIndexed { i, l ->
                if (i == 4 && all.none { isFav(it) }) return@forEachIndexed
                FilterChip(selected = filter == i, onClick = { filter = i }, label = { Text(l) })
            }
        }
        if (allTags.isNotEmpty()) Row(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            allTags.forEach { t -> FilterChip(selected = tag == t, onClick = { tag = if (tag == t) null else t }, label = { Text("#$t") }) }
        }
        if (selected.isNotEmpty()) {
            val sel = all.filter { it.id in selected && !it.template }
            androidx.compose.material3.Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { selected = emptySet() }) { Icon(Icons.Default.Close, tr("Annuler la sélection")) }
                    Text(tr("%d sélectionné(s)", sel.size), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    IconButton(onClick = { onBulk("start", sel); selected = emptySet() }) { Icon(Icons.Default.PlayArrow, tr("Démarrer")) }
                    IconButton(onClick = { onBulk("shutdown", sel); selected = emptySet() }) { Icon(Icons.Default.PowerSettingsNew, tr("Éteindre")) }
                    IconButton(onClick = { onBulk("snapshot", sel); selected = emptySet() }) { Icon(Icons.Default.CameraAlt, "Snapshot") }
                    IconButton(onClick = { selected = shown.filter { !it.template }.map { it.id }.toSet() }) { Icon(Icons.Default.SelectAll, tr("Tout sélectionner")) }
                }
            }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 6.dp)) {
            items(shown, key = { it.id }) { g ->
                GuestRow(
                    g, favorite = isFav(g), selected = g.id in selected,
                    onLongClick = { if (!g.template) selected = if (g.id in selected) selected - g.id else selected + g.id },
                ) { if (selected.isNotEmpty()) { if (!g.template) selected = if (g.id in selected) selected - g.id else selected + g.id } else onGuest(g) }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun GuestRow(g: Resource, favorite: Boolean = false, selected: Boolean = false, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .then(if (selected) Modifier.background(MaterialTheme.colorScheme.primaryContainer) else Modifier)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (g.type == "lxc") Icons.Default.Inventory2 else Icons.Default.Computer, null,
            tint = statusColor(if (g.template) "template" else g.status).takeIf { !g.template } ?: Grey,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text((if (favorite) "★ " else "") + "${g.vmid} · ${g.name}", style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = buildString {
                append(g.guestType.label); append(" · "); append(g.node)
                if (g.isRunning) { append(tr(" · CPU ")); append(pct(g.cpu)); append(" · "); append(bytes(g.mem)) }
                else if (g.template) append(tr(" · modèle")) else { append(" · "); append(g.status) }
                if (g.tags.isNotBlank()) { append(" · #"); append(g.tags.replace(";", " #")) }
            }
            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun StorageTab(res: List<Resource>) {
    val st = res.filter { it.type == "storage" }.sortedWith(compareBy({ it.node }, { it.storage }))
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 6.dp)) {
        items(st, key = { it.id }) { s ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Storage, null, tint = statusColor(s.status))
                    Spacer(Modifier.width(10.dp))
                    Text("${s.storage} @ ${s.node}", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                }
                if (s.maxdisk > 0) UsageBar("", frac(s.disk, s.maxdisk), "${bytes(s.disk)} / ${bytes(s.maxdisk)}")
                else Text(s.status, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
fun TasksList(tasks: List<PveTask>, onTask: (PveTask) -> Unit) {
    if (tasks.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(tr("Aucune tâche récente")) }
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 6.dp)) {
        items(tasks, key = { it.upid }) { t -> TaskRow(t) { onTask(t) } }
    }
}

@Composable
fun TaskRow(t: PveTask, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            t.running -> Icon(Icons.Default.Sync, null, tint = MaterialTheme.colorScheme.primary)
            t.ok -> Icon(Icons.Default.CheckCircle, null, tint = Green)
            else -> Icon(Icons.Default.Error, null, tint = Red)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(taskLabel(t), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${t.node} · ${t.user} · ${date(t.starttime)}" + (if (!t.running && !t.ok) " · ${t.status}" else ""),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private val taskNames = mapOf(
    "qmstart" to "Démarrage VM", "qmstop" to "Arrêt forcé VM", "qmshutdown" to "Extinction VM",
    "qmreboot" to "Redémarrage VM", "qmsuspend" to "Suspension VM", "qmresume" to "Reprise VM",
    "vzstart" to "Démarrage CT", "vzstop" to "Arrêt forcé CT", "vzshutdown" to "Extinction CT",
    "vzreboot" to "Redémarrage CT", "vzdump" to "Sauvegarde", "qmsnapshot" to "Snapshot VM",
    "vzsnapshot" to "Snapshot CT", "qmrollback" to "Restauration snapshot VM", "vzrollback" to "Restauration snapshot CT",
    "qmdelsnapshot" to "Suppression snapshot VM", "vzdelsnapshot" to "Suppression snapshot CT",
    "vncproxy" to "Console VNC", "vncshell" to "Shell", "termproxy" to "Terminal",
    "aptupdate" to "Mise à jour des paquets", "startall" to "Démarrage global", "stopall" to "Arrêt global",
    "qmigrate" to "Migration VM", "vzmigrate" to "Migration CT", "imgcopy" to "Copie d'image",
)

fun taskLabel(t: PveTask) = (taskNames[t.type]?.let { tr(it) } ?: t.type) + (if (t.id.isNotBlank()) " ${t.id}" else "")


/**
 * Sur grand écran (tablette, paysage) : liste à gauche, fiche à droite. Sinon, la liste seule
 * (les clics ouvrent alors la fiche en plein écran).
 */
@Composable
private fun TwoPane(
    wide: Boolean, tab: Int,
    guestPane: (@Composable (Resource, () -> Unit) -> Unit)?,
    nodePane: (@Composable (String, () -> Unit) -> Unit)?,
    list: @Composable (openNode: ((String) -> Unit)?, openGuest: ((Resource) -> Unit)?) -> Unit,
) {
    var node by rememberSaveable { mutableStateOf<String?>(null) }
    var guest by remember { mutableStateOf<Resource?>(null) }
    if (!wide) { list(null, null); return }
    Row(Modifier.fillMaxSize()) {
        Box(Modifier.weight(0.42f).fillMaxSize()) { list({ node = it }, { guest = it }) }
        androidx.compose.material3.VerticalDivider()
        Box(Modifier.weight(0.58f).fillMaxSize()) {
            val g = guest; val n = node
            when {
                tab == 1 && g != null && guestPane != null -> androidx.compose.runtime.key(g.id) { guestPane(g) { guest = null } }
                tab == 0 && n != null && nodePane != null -> androidx.compose.runtime.key(n) { nodePane(n) { node = null } }
                else -> Text(if (tab == 0) tr("Choisis un nœud à gauche") else tr("Choisis un invité à gauche"),
                    Modifier.align(Alignment.Center), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
