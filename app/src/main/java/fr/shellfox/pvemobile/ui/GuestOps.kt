package fr.shellfox.pvemobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.shellfox.pvemobile.api.GuestType
import fr.shellfox.pvemobile.api.PveClient
import fr.shellfox.pvemobile.tr

private val HOST_RE = Regex("[a-zA-Z0-9]([a-zA-Z0-9.-]{0,61}[a-zA-Z0-9])?")

private suspend fun onlineNodes(client: PveClient): List<String> =
    runCatching { client.resources("node").filter { it.status == "online" }.map { it.node }.sorted() }.getOrDefault(emptyList())

/** Clonage d'une VM / d'un conteneur (ou d'un modèle). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CloneDialog(
    client: PveClient, node: String, type: GuestType, vmid: Int, name: String, isTemplate: Boolean,
    onDismiss: () -> Unit, onLaunch: (suspend () -> Unit) -> Unit,
) {
    val info = rememberLoader(node, vmid) { Pair(runCatching { client.nextId() }.getOrNull(), onlineNodes(client)) }
    var newId by remember { mutableStateOf("") }
    var newName by remember { mutableStateOf(if (isTemplate) "" else "$name-clone") }
    var full by remember { mutableStateOf(!isTemplate) }
    var target by remember { mutableStateOf(node) }
    info.data?.first?.let { if (newId.isEmpty()) newId = it.toString() }
    val idOk = newId.toIntOrNull()?.let { it in 100..999_999_999 } == true
    val nameOk = newName.isBlank() || HOST_RE.matches(newName)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Cloner %s", name)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                NumField(newId, { newId = it }, tr("Nouvel ID"), Modifier.fillMaxWidth())
                OutlinedTextField(newName, { newName = it.trim() }, label = { Text(tr("Nom")) }, isError = !nameOk, singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(full, { full = it }, enabled = isTemplate)
                    Text(tr("Clone complet (copie indépendante des disques)"))
                }
                if (!isTemplate) Text(tr("Un invité qui n'est pas un modèle ne peut être cloné qu'en clone complet."), style = MaterialTheme.typography.bodySmall)
                val nodes = info.data?.second.orEmpty()
                if (nodes.size > 1) {
                    Text(tr("Nœud cible"), style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        nodes.forEach { n -> FilterChip(selected = target == n, onClick = { target = n }, label = { Text(n) }) }
                    }
                    if (target != node) Text(tr("Cloner vers un autre nœud demande un stockage partagé ou un clone complet."), style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = idOk && nameOk, onClick = {
                val id = newId.toInt()
                onLaunch { client.clone(node, type, vmid, id, newName, full || !isTemplate, target) }
            }) { Text(tr("Cloner")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annuler")) } },
    )
}

/** Migration vers un autre nœud du cluster. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MigrateDialog(
    client: PveClient, node: String, type: GuestType, vmid: Int, name: String, running: Boolean,
    onDismiss: () -> Unit, onLaunch: (suspend () -> Unit) -> Unit,
) {
    val info = rememberLoader(node, vmid) { onlineNodes(client).filter { it != node } }
    var target by remember { mutableStateOf("") }
    info.data?.let { if (target.isEmpty()) target = it.firstOrNull().orEmpty() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Migrer %s", name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val nodes = info.data
                when {
                    nodes == null -> Text(tr("Chargement des nœuds…"))
                    nodes.isEmpty() -> Text(tr("Aucun autre nœud en ligne : la migration demande un cluster d'au moins deux nœuds."))
                    else -> {
                        Text(tr("Depuis %s vers :", node), style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            nodes.forEach { n -> FilterChip(selected = target == n, onClick = { target = n }, label = { Text(n) }) }
                        }
                        Text(
                            when {
                                !running -> tr("L'invité est arrêté : migration hors ligne.")
                                type == GuestType.QEMU -> tr("La VM tourne : migration à chaud, sans coupure.")
                                else -> tr("Le conteneur tourne : il sera arrêté, migré puis redémarré (courte coupure).")
                            },
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = target.isNotEmpty(), onClick = {
                onLaunch { client.migrate(node, type, vmid, target, running) }
            }) { Text(tr("Migrer")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annuler")) } },
    )
}

/** Création rapide d'un conteneur LXC à partir d'un modèle déjà téléchargé. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CreateCtDialog(client: PveClient, node: String, onDismiss: () -> Unit, onLaunch: (suspend () -> Unit) -> Unit) {
    val info = rememberLoader(node) {
        val tpl = runCatching { client.ctTemplates(node) }.getOrDefault(emptyList())
        val st = runCatching { client.storages(node, "rootdir").filter { it.active }.map { it.storage } }.getOrDefault(emptyList())
        val br = runCatching {
            client.get("/nodes/$node/network", mapOf("type" to "any_bridge")).let { el ->
                (el as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { (it as? kotlinx.serialization.json.JsonObject)?.get("iface")?.toString()?.trim('"') }
            }.sorted()
        }.getOrDefault(emptyList())
        CtInfo(tpl, st, br.ifEmpty { listOf("vmbr0") }, runCatching { client.nextId() }.getOrNull())
    }
    var template by remember { mutableStateOf("") }
    var vmid by remember { mutableStateOf("") }
    var hostname by remember { mutableStateOf("") }
    var cores by remember { mutableStateOf("1") }
    var memory by remember { mutableStateOf("512") }
    var disk by remember { mutableStateOf("8") }
    var storage by remember { mutableStateOf("") }
    var bridge by remember { mutableStateOf("") }
    var dhcp by remember { mutableStateOf(true) }
    var ip by remember { mutableStateOf("") }
    var gw by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var unpriv by remember { mutableStateOf(true) }
    var start by remember { mutableStateOf(true) }
    info.data?.let { d ->
        if (template.isEmpty()) template = d.templates.firstOrNull().orEmpty()
        if (storage.isEmpty()) storage = d.storages.firstOrNull { it == "local-lvm" } ?: d.storages.firstOrNull().orEmpty()
        if (bridge.isEmpty()) bridge = d.bridges.first()
        if (vmid.isEmpty() && d.nextId != null) vmid = d.nextId.toString()
    }
    val hostOk = HOST_RE.matches(hostname)
    val ipOk = dhcp || Regex("""\d{1,3}(\.\d{1,3}){3}/\d{1,2}""").matches(ip)
    val pwOk = password.length >= 5
    val valid = template.isNotEmpty() && storage.isNotEmpty() && hostOk && ipOk && pwOk &&
        listOf(vmid, cores, memory, disk).all { it.toIntOrNull()?.let { n -> n > 0 } == true }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Nouveau conteneur sur %s", node)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val d = info.data
                if (d == null) { Text(tr("Chargement…")); return@Column }
                Text(tr("Modèle"), style = MaterialTheme.typography.labelMedium)
                if (d.templates.isEmpty()) Text(tr("Aucun modèle de conteneur sur ce nœud. Télécharge-en un depuis l'interface Proxmox (stockage local → Modèles CT), ou passe par l'App Store."), color = Red, style = MaterialTheme.typography.bodySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    d.templates.forEach { t ->
                        FilterChip(selected = template == t, onClick = { template = t }, label = { Text(t.substringAfterLast('/').substringBefore("_amd64").substringBefore(".tar")) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NumField(vmid, { vmid = it }, "ID", Modifier.weight(1f))
                    OutlinedTextField(hostname, { hostname = it.trim() }, label = { Text(tr("Nom d'hôte")) }, isError = hostname.isNotEmpty() && !hostOk, singleLine = true, modifier = Modifier.weight(2f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NumField(cores, { cores = it }, tr("Cœurs"), Modifier.weight(1f))
                    NumField(memory, { memory = it }, tr("RAM (Mo)"), Modifier.weight(1f))
                    NumField(disk, { disk = it }, tr("Disque (Go)"), Modifier.weight(1f))
                }
                Text(tr("Stockage"), style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    d.storages.forEach { s -> FilterChip(selected = storage == s, onClick = { storage = s }, label = { Text(s) }) }
                }
                Text(tr("Pont réseau"), style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    d.bridges.forEach { b -> FilterChip(selected = bridge == b, onClick = { bridge = b }, label = { Text(b) }) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = dhcp, onClick = { dhcp = true }, label = { Text("DHCP") })
                    FilterChip(selected = !dhcp, onClick = { dhcp = false }, label = { Text(tr("IP fixe")) })
                }
                if (!dhcp) {
                    OutlinedTextField(ip, { ip = it.trim() }, label = { Text(tr("IP/CIDR (ex. 192.168.1.50/24)")) }, isError = !ipOk, singleLine = true)
                    OutlinedTextField(gw, { gw = it.trim() }, label = { Text(tr("Passerelle")) }, singleLine = true)
                }
                PasswordField(password, { password = it }, tr("Mot de passe root (5 caractères min.)"))
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(unpriv, { unpriv = it }); Text(tr("Conteneur non privilégié")) }
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(start, { start = it }); Text(tr("Démarrer après la création")) }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                val net = buildString {
                    append("name=eth0,bridge=$bridge,ip=")
                    if (dhcp) append("dhcp") else { append(ip); if (gw.isNotBlank()) append(",gw=$gw") }
                }
                val params = mapOf(
                    "vmid" to vmid, "hostname" to hostname, "ostemplate" to template,
                    "cores" to cores, "memory" to memory, "swap" to "512",
                    "rootfs" to "$storage:$disk", "net0" to net, "password" to password,
                    "unprivileged" to if (unpriv) "1" else "0",
                    "onboot" to "0", "start" to if (start) "1" else "0",
                ) + (if (unpriv) mapOf("features" to "nesting=1") else emptyMap())
                onLaunch { client.createLxc(node, params) }
            }) { Text(tr("Créer")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annuler")) } },
    )
}

private data class CtInfo(val templates: List<String>, val storages: List<String>, val bridges: List<String>, val nextId: Int?)
