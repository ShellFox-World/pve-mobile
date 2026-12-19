package fr.shellfox.pvemobile.ui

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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NodeScreen(
    serverId: String,
    node: String,
    onBack: () -> Unit,
    onGuest: (Resource) -> Unit,
    onTask: (PveTask) -> Unit,
    onShell: () -> Unit,
) {
    val server = rememberServer(serverId) ?: return
    val client = remember(server) { PveClient(server) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf<String?>(null) }

    val state = rememberLoader(server, node) {
        coroutineScope {
            val st = async { client.nodeStatus(node) }
            val g = async { client.resources().filter { it.node == node && (it.type == "qemu" || it.type == "lxc") }.sortedBy { it.vmid } }
            val t = async { runCatching { client.nodeTasks(node, limit = 30) }.getOrDefault(emptyList()) }
            Triple(st.await(), g.await(), t.await())
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(node) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") } },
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
                            SectionCard("État") {
                                val mem = st.obj("memory"); val root = st.obj("rootfs"); val swap = st.obj("swap")
                                val cpuinfo = st.obj("cpuinfo")
                                UsageBar("CPU", st.dbl("cpu").toFloat(), pct(st.dbl("cpu")))
                                mem?.let { UsageBar("RAM", frac(it.lng("used"), it.lng("total")), "${bytes(it.lng("used"))} / ${bytes(it.lng("total"))}") }
                                swap?.takeIf { it.lng("total") > 0 }?.let { UsageBar("Swap", frac(it.lng("used"), it.lng("total")), "${bytes(it.lng("used"))} / ${bytes(it.lng("total"))}") }
                                root?.let { UsageBar("Disque racine", frac(it.lng("used"), it.lng("total")), "${bytes(it.lng("used"))} / ${bytes(it.lng("total"))}") }
                                KeyValue("Uptime", uptime(st.lng("uptime")))
                                (st["loadavg"] as? kotlinx.serialization.json.JsonArray)?.let { la ->
                                    KeyValue("Charge", la.joinToString(" / ") { (it as? kotlinx.serialization.json.JsonPrimitive)?.content ?: "" })
                                }
                                cpuinfo?.let { KeyValue("Processeur", "${it.str("model") ?: ""} (${it.int("cpus")} threads)") }
                                st.str("pveversion")?.let { KeyValue("Version", it) }
                                st.obj("current-kernel")?.str("release")?.let { KeyValue("Noyau", it) }
                                    ?: st.str("kversion")?.let { KeyValue("Noyau", it.take(60)) }
                            }
                        }
                        item { HistorySection(client, "/nodes/$node", isNode = true) }
                        item {
                            SectionCard("Actions du nœud") {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    AssistChip(onClick = onShell, label = { Text("Shell") }, leadingIcon = { Icon(Icons.Default.Terminal, null) })
                                    AssistChip(onClick = { confirm = "reboot" }, label = { Text("Redémarrer") }, leadingIcon = { Icon(Icons.Default.RestartAlt, null) })
                                    AssistChip(onClick = { confirm = "shutdown" }, label = { Text("Éteindre") }, leadingIcon = { Icon(Icons.Default.PowerSettingsNew, null, tint = Red) })
                                }
                            }
                        }
                        item { SectionCard("Invités (${guests.size})") {} }
                        items(guests, key = { it.id }) { g -> GuestRow(g) { onGuest(g) } }
                        item { SectionCard("Tâches récentes") {} }
                        items(tasks, key = { it.upid }) { t -> TaskRow(t) { onTask(t) } }
                    }
                }
            }
        }
    }

    confirm?.let { cmd ->
        ConfirmDialog(
            title = if (cmd == "reboot") "Redémarrer $node ?" else "Éteindre $node ?",
            text = if (cmd == "reboot") "Tous les invités du nœud seront arrêtés puis relancés selon leur config."
            else "Le nœud sera éteint. Tu ne pourras pas le rallumer depuis l'appli (prévois l'IPMI/iLO ou le WoL).",
            confirm = if (cmd == "reboot") "Redémarrer" else "Éteindre",
            danger = true,
            onConfirm = {
                scope.runAction(snackbar, "Commande envoyée à $node", onDone = { state.refresh() }) {
                    client.nodeCommand(node, cmd)
                }
            },
            onDismiss = { confirm = null },
        )
    }
}
