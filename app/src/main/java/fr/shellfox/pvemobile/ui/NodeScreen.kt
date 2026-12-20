package fr.shellfox.pvemobile.ui

import fr.shellfox.pvemobile.tr
import fr.shellfox.pvemobile.I18n
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.material3.MaterialTheme
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.filled.Add
import androidx.compose.ui.unit.dp
import fr.shellfox.pvemobile.api.PveClient
import fr.shellfox.pvemobile.api.PveTask
import fr.shellfox.pvemobile.api.Resource
import fr.shellfox.pvemobile.api.dbl
import fr.shellfox.pvemobile.api.int
import fr.shellfox.pvemobile.api.lng
import fr.shellfox.pvemobile.api.obj
import fr.shellfox.pvemobile.api.str
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun NodeScreen(
    serverId: String,
    node: String,
    onBack: () -> Unit,
    onGuest: (Resource) -> Unit,
    onTask: (PveTask) -> Unit,
    onShell: () -> Unit,
    onUpgrade: () -> Unit,
    onAppStore: () -> Unit = {},
    onStorage: () -> Unit = {},
    onFirewall: () -> Unit = {},
    onDisks: () -> Unit = {},
    onLog: () -> Unit = {},
) {
    val server = rememberServer(serverId) ?: return
    val client = remember(server) { PveClient(server) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf<String?>(null) }
    var updates by remember { mutableStateOf<List<kotlinx.serialization.json.JsonObject>?>(null) }
    var showAllUpdates by remember { mutableStateOf(false) }
    var createCt by remember { mutableStateOf(false) }
    var createVm by remember { mutableStateOf(false) }

    val state = rememberLoader(server, node) {
        coroutineScope {
            val st = async { client.nodeStatus(node) }
            val g = async { client.resources().filter { it.node == node && (it.type == "qemu" || it.type == "lxc") }.sortedBy { it.vmid } }
            val t = async { runCatching { client.nodeTasks(node, limit = 30) }.getOrDefault(emptyList()) }
            val up = async { runCatching { client.aptUpdates(node) }.getOrNull() }
            updates = up.await()
            Triple(st.await(), g.await(), t.await())
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(node) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Retour")) } },
                actions = { IconButton(onClick = onShell) { Icon(Icons.Default.Terminal, "Shell") } },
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
                else -> {
                    val (st, guests, tasks) = data
                    LazyColumn(Modifier.fillMaxSize()) {
                        item {
                            SectionCard(tr("État")) {
                                val mem = st.obj("memory"); val root = st.obj("rootfs"); val swap = st.obj("swap")
                                val cpuinfo = st.obj("cpuinfo")
                                UsageBar("CPU", st.dbl("cpu").toFloat(), pct(st.dbl("cpu")))
                                mem?.let { UsageBar("RAM", frac(it.lng("used"), it.lng("total")), "${bytes(it.lng("used"))} / ${bytes(it.lng("total"))}") }
                                swap?.takeIf { it.lng("total") > 0 }?.let { UsageBar("Swap", frac(it.lng("used"), it.lng("total")), "${bytes(it.lng("used"))} / ${bytes(it.lng("total"))}") }
                                root?.let { UsageBar(tr("Disque racine"), frac(it.lng("used"), it.lng("total")), "${bytes(it.lng("used"))} / ${bytes(it.lng("total"))}") }
                                KeyValue(tr("Uptime"), uptime(st.lng("uptime")))
                                (st["loadavg"] as? kotlinx.serialization.json.JsonArray)?.let { la ->
                                    KeyValue(tr("Charge"), la.joinToString(" / ") { (it as? kotlinx.serialization.json.JsonPrimitive)?.content ?: "" })
                                }
                                cpuinfo?.let { KeyValue(tr("Processeur"), "${it.str("model") ?: ""} (${it.int("cpus")} threads)") }
                                st.str("pveversion")?.let { KeyValue("Version", it) }
                                st.obj("current-kernel")?.str("release")?.let { KeyValue(tr("Noyau"), it) }
                                    ?: st.str("kversion")?.let { KeyValue(tr("Noyau"), it.take(60)) }
                            }
                        }
                        item { HistorySection(client, "/nodes/$node", isNode = true) }
                        item { WolSection(client, node, snackbar) }
                        item { CertSubSection(client, node) }
                        item {
                            SectionCard(tr("Actions du nœud")) {
                                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    AssistChip(onClick = onShell, label = { Text("Shell") }, leadingIcon = { Icon(Icons.Default.Terminal, null) })
                                    AssistChip(onClick = onAppStore, label = { Text("App Store") }, leadingIcon = { Icon(Icons.Default.Storefront, null) })
                                    AssistChip(onClick = { createCt = true }, label = { Text(tr("Nouveau CT")) }, leadingIcon = { Icon(Icons.Default.Add, null) })
                                    AssistChip(onClick = { createVm = true }, label = { Text(tr("Nouvelle VM")) }, leadingIcon = { Icon(Icons.Default.Add, null) })
                                    AssistChip(onClick = onStorage, label = { Text(tr("Stockage et réseau")) }, leadingIcon = { Icon(Icons.Default.Storage, null) })
                                    AssistChip(onClick = onFirewall, label = { Text(tr("Pare-feu")) }, leadingIcon = { Icon(Icons.Default.Shield, null) })
                                    AssistChip(onClick = onDisks, label = { Text(tr("Disques et ZFS")) }, leadingIcon = { Icon(Icons.Default.Album, null) })
                                    AssistChip(onClick = onLog, label = { Text(tr("Journal")) }, leadingIcon = { Icon(Icons.AutoMirrored.Filled.Article, null) })
                                    AssistChip(onClick = { confirm = "reboot" }, label = { Text(tr("Redémarrer")) }, leadingIcon = { Icon(Icons.Default.RestartAlt, null) })
                                    AssistChip(onClick = { confirm = "shutdown" }, label = { Text(tr("Éteindre")) }, leadingIcon = { Icon(Icons.Default.PowerSettingsNew, null, tint = Red) })
                                }
                            }
                        }
                        updates?.let { ups ->
                            item {
                                SectionCard(if (ups.isEmpty()) tr("Mises à jour") else tr("Mises à jour (%d)", ups.size)) {
                                    if (ups.isEmpty()) Text(tr("Le nœud est à jour (d'après la dernière vérification)."), style = MaterialTheme.typography.bodySmall)
                                    (if (showAllUpdates) ups else ups.take(6)).forEach { u ->
                                        KeyValue(u.str("Package") ?: "?", "${u.str("OldVersion") ?: ""} → ${u.str("Version") ?: ""}")
                                    }
                                    if (ups.size > 6 && !showAllUpdates)
                                        androidx.compose.material3.TextButton(onClick = { showAllUpdates = true }) { Text(tr("Voir les %d paquets", ups.size)) }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        AssistChip(onClick = {
                                            scope.runAction(snackbar, tr("Vérification lancée (apt update)")) { client.aptRefresh(node) }
                                        }, label = { Text(tr("Vérifier")) }, leadingIcon = { Icon(Icons.Default.Refresh, null) })
                                        if (ups.isNotEmpty())
                                            AssistChip(onClick = onUpgrade, label = { Text(tr("Mettre à jour")) }, leadingIcon = { Icon(Icons.Default.SystemUpdate, null) })
                                    }
                                }
                            }
                        }
                        item { SectionCard(tr("Invités (%d)", guests.size)) {} }
                        items(guests, key = { it.id }) { g -> GuestRow(g) { onGuest(g) } }
                        item { SectionCard(tr("Tâches récentes")) {} }
                        items(tasks, key = { it.upid }) { t -> TaskRow(t) { onTask(t) } }
                    }
                }
            }
        }
    }

    if (createVm) {
        CreateVmDialog(client, node, onDismiss = { createVm = false }) { job ->
            createVm = false
            scope.runAction(snackbar, tr("Création de la VM lancée"), onDone = { state.refresh() }) { job() }
        }
    }
    if (createCt) {
        CreateCtDialog(client, node, onDismiss = { createCt = false }) { job ->
            createCt = false
            scope.runAction(snackbar, tr("Création du conteneur lancée"), onDone = { state.refresh() }) { job() }
        }
    }

    confirm?.let { cmd ->
        ConfirmDialog(
            title = if (cmd == "reboot") tr("Redémarrer %s ?", node) else tr("Éteindre %s ?", node),
            text = if (cmd == "reboot") tr("Tous les invités du nœud seront arrêtés puis relancés selon leur config.")
            else tr("Le nœud sera éteint. Tu ne pourras pas le rallumer depuis l'appli (prévois l'IPMI/iLO ou le WoL)."),
            confirm = if (cmd == "reboot") tr("Redémarrer") else tr("Éteindre"),
            danger = true,
            onConfirm = {
                scope.runAction(snackbar, tr("Commande envoyée à %s", node), onDone = { state.refresh() }) {
                    client.nodeCommand(node, cmd)
                }
            },
            onDismiss = { confirm = null },
        )
    }
}
