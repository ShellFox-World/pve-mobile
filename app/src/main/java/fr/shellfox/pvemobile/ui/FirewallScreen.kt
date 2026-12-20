package fr.shellfox.pvemobile.ui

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.shellfox.pvemobile.api.FwRule
import fr.shellfox.pvemobile.api.PveClient
import fr.shellfox.pvemobile.api.fwAddRule
import fr.shellfox.pvemobile.api.fwDeleteRule
import fr.shellfox.pvemobile.api.fwOptions
import fr.shellfox.pvemobile.api.fwRules
import fr.shellfox.pvemobile.api.fwSetOption
import fr.shellfox.pvemobile.api.fwToggleRule
import fr.shellfox.pvemobile.api.str
import fr.shellfox.pvemobile.tr
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * Pare-feu Proxmox d'un nœud ou d'un invité. [base] : "/nodes/x" ou "/nodes/x/qemu/100".
 * Le pare-feu d'un invité ne filtre que si le pare-feu du datacenter est actif et que la carte réseau a firewall=1.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FirewallScreen(serverId: String, base: String, label: String, onBack: () -> Unit) {
    val server = rememberServer(serverId) ?: return
    val client = remember(server) { PveClient(server) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val isGuest = base.count { it == '/' } > 2
    val state = rememberLoader(server, base) {
        coroutineScope {
            val r = async { client.fwRules(base) }
            val o = async { client.fwOptions(base) }
            val dc = async { runCatching { client.fwOptions("/cluster") }.getOrNull() }
            Triple(r.await(), o.await(), dc.await())
        }
    }
    var adding by remember { mutableStateOf(false) }
    var toDelete by remember { mutableStateOf<FwRule?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(tr("Pare-feu · %s", label)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Retour")) } },
            )
        },
        floatingActionButton = { FloatingActionButton(onClick = { adding = true }) { Icon(Icons.Default.Add, tr("Ajouter une règle")) } },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.error?.let { ErrorPanel(it, server) { state.refresh() }; return@Column }
            val (rules, opts, dc) = state.data ?: return@Column
            LazyColumn(Modifier.fillMaxSize()) {
                item {
                    SectionCard {
                        val on = opts.str("enable") == "1"
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(tr("Pare-feu actif"), style = MaterialTheme.typography.titleSmall)
                                Text(
                                    if (isGuest) tr("Politique entrante : %s · sortante : %s", opts.str("policy_in") ?: "DROP", opts.str("policy_out") ?: "ACCEPT")
                                    else tr("Pare-feu du nœud"),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            Switch(on, { v ->
                                scope.runAction(snackbar, if (v) tr("Pare-feu activé") else tr("Pare-feu désactivé"), onDone = { state.refresh() }) {
                                    client.fwSetOption(base, "enable", if (v) "1" else "0")
                                }
                            })
                        }
                        if (dc != null && dc.str("enable") != "1")
                            Text(tr("Le pare-feu du datacenter est désactivé : aucune règle n'est appliquée tant qu'il ne l'est pas (Datacenter → Pare-feu → Options)."), color = Orange, style = MaterialTheme.typography.bodySmall)
                        if (isGuest) Text(tr("Les règles ne filtrent que les cartes réseau qui ont l'option pare-feu (voir Matériel)."), style = MaterialTheme.typography.bodySmall)
                    }
                }
                item { SectionCard(tr("Règles (%d)", rules.size)) { if (rules.isEmpty()) Text(tr("Aucune règle")) } }
                items(rules, key = { it.pos }) { r ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "${r.pos} · ${r.type.uppercase()} " + (r.macro?.let { "$it " } ?: "") + r.action,
                                style = MaterialTheme.typography.bodyLarge,
                                color = when (r.action) { "ACCEPT" -> Green; "DROP", "REJECT" -> Red; else -> MaterialTheme.colorScheme.onSurface },
                            )
                            val det = listOfNotNull(
                                r.proto, r.dport?.let { tr("port %s", it) }, r.source?.let { tr("de %s", it) }, r.dest?.let { tr("vers %s", it) },
                                r.iface, r.comment,
                            ).joinToString(" · ")
                            if (det.isNotEmpty()) Text(det, style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(r.enabled, { v ->
                            scope.runAction(snackbar, tr("Règle mise à jour"), onDone = { state.refresh() }) { client.fwToggleRule(base, r.pos, v) }
                        })
                        IconButton(onClick = { toDelete = r }) { Icon(Icons.Default.Delete, tr("Supprimer"), tint = Red) }
                    }
                    HorizontalDivider()
                }
                item { Spacer(Modifier.height(80.dp)) }
            }
        }
    }

    if (adding) AddRuleDialog(onDismiss = { adding = false }) { p ->
        adding = false
        scope.runAction(snackbar, tr("Règle ajoutée"), onDone = { state.refresh() }) { client.fwAddRule(base, p) }
    }
    toDelete?.let { r ->
        ConfirmDialog(
            title = tr("Supprimer la règle %d ?", r.pos), text = tr("%s %s %s", r.type.uppercase(), r.action, r.dport ?: r.macro ?: ""),
            confirm = tr("Supprimer"), danger = true,
            onConfirm = { scope.runAction(snackbar, tr("Règle supprimée"), onDone = { state.refresh() }) { client.fwDeleteRule(base, r.pos) } },
            onDismiss = { toDelete = null },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddRuleDialog(onDismiss: () -> Unit, onAdd: (Map<String, String>) -> Unit) {
    var dir by remember { mutableStateOf("in") }
    var action by remember { mutableStateOf("ACCEPT") }
    var proto by remember { mutableStateOf("tcp") }
    var dport by remember { mutableStateOf("") }
    var source by remember { mutableStateOf("") }
    var comment by remember { mutableStateOf("") }
    val portOk = dport.isBlank() || Regex("""\d{1,5}([:,]\d{1,5})*""").matches(dport)
    val srcOk = source.isBlank() || Regex("""[0-9a-fA-F.:/,+\-]+|[A-Za-z0-9_+\-]+""").matches(source)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Nouvelle règle")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = dir == "in", onClick = { dir = "in" }, label = { Text(tr("Entrant")) })
                    FilterChip(selected = dir == "out", onClick = { dir = "out" }, label = { Text(tr("Sortant")) })
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("ACCEPT", "DROP", "REJECT").forEach { a -> FilterChip(selected = action == a, onClick = { action = a }, label = { Text(a) }) }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("tcp", "udp", "icmp", "").forEach { p -> FilterChip(selected = proto == p, onClick = { proto = p }, label = { Text(p.ifEmpty { tr("Tous") }) }) }
                }
                if (proto == "tcp" || proto == "udp")
                    OutlinedTextField(dport, { dport = it.trim() }, label = { Text(tr("Port(s) de destination (ex. 22 ou 80,443)")) }, isError = !portOk, singleLine = true)
                OutlinedTextField(source, { source = it.trim() }, label = { Text(tr("Source (IP, réseau ou alias, facultatif)")) }, isError = !srcOk, singleLine = true)
                OutlinedTextField(comment, { comment = it }, label = { Text(tr("Commentaire")) }, singleLine = true)
                Text(tr("La règle est ajoutée en tête de liste et activée."), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(enabled = portOk && srcOk, onClick = {
                onAdd(buildMap {
                    put("type", dir); put("action", action); put("enable", "1")
                    if (proto.isNotEmpty()) put("proto", proto)
                    if (dport.isNotBlank() && (proto == "tcp" || proto == "udp")) put("dport", dport)
                    if (source.isNotBlank()) put("source", source)
                    if (comment.isNotBlank()) put("comment", comment)
                })
            }) { Text(tr("Ajouter")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annuler")) } },
    )
}
