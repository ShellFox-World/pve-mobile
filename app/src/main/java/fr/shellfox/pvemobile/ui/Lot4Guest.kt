package fr.shellfox.pvemobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.shellfox.pvemobile.api.BackupFile
import fr.shellfox.pvemobile.api.GuestType
import fr.shellfox.pvemobile.api.PveClient
import fr.shellfox.pvemobile.api.guestConfig
import fr.shellfox.pvemobile.api.resizeDisk
import fr.shellfox.pvemobile.api.restoreBackup
import fr.shellfox.pvemobile.api.storageContent
import fr.shellfox.pvemobile.api.str
import fr.shellfox.pvemobile.api.createVm
import fr.shellfox.pvemobile.api.updateConfig
import fr.shellfox.pvemobile.tr
import kotlinx.serialization.json.JsonObject

// ---------- Options Proxmox « clé=valeur,clé=valeur » ----------

/** Remplace (ou ajoute, ou retire si null) une clé dans une chaîne d'options Proxmox, sans toucher au reste. */
fun setOpt(opts: String, key: String, value: String?): String {
    val parts = opts.split(',').filter { it.isNotBlank() }.toMutableList()
    val i = parts.indexOfFirst { it.substringBefore('=') == key }
    when {
        value == null -> if (i >= 0) parts.removeAt(i)
        i >= 0 -> parts[i] = "$key=$value"
        else -> parts += "$key=$value"
    }
    return parts.joinToString(",")
}

fun getOpt(opts: String, key: String): String? =
    opts.split(',').firstOrNull { it.substringBefore('=') == key }?.substringAfter('=', "")

private val DISK_RE = Regex("^(scsi|virtio|sata|ide|efidisk|tpmstate)\\d+$|^rootfs$|^mp\\d+$")
private val NET_RE = Regex("^net\\d+$")

/** Taille Proxmox ("32G", "512M", "1T") en Go. */
fun sizeGb(opts: String): Double? = getOpt(opts, "size")?.let { s ->
    val n = s.dropLast(1).toDoubleOrNull() ?: s.toDoubleOrNull() ?: return null
    when (s.last().uppercaseChar()) { 'T' -> n * 1024; 'G' -> n; 'M' -> n / 1024; 'K' -> n / 1024 / 1024; else -> n / 1024 / 1024 / 1024 }
}

// ---------- Modifier le matériel ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HardwareDialog(
    client: PveClient, node: String, type: GuestType, vmid: Int, name: String, running: Boolean,
    onDismiss: () -> Unit, onLaunch: (suspend () -> Unit) -> Unit,
) {
    val cfg = rememberLoader(node, vmid, "hw") { client.guestConfig(node, type, vmid) }
    val c = cfg.data
    var cores by remember { mutableStateOf("") }
    var sockets by remember { mutableStateOf("") }
    var memory by remember { mutableStateOf("") }
    var swap by remember { mutableStateOf("") }
    var onboot by remember { mutableStateOf(false) }
    var agent by remember { mutableStateOf(false) }
    val grow = remember { mutableStateMapOf<String, String>() }
    val nets = remember { mutableStateMapOf<String, String>() }
    var loaded by remember { mutableStateOf(false) }
    if (c != null && !loaded) {
        loaded = true
        cores = c.str("cores") ?: "1"; sockets = c.str("sockets") ?: "1"; memory = c.str("memory") ?: "512"
        swap = c.str("swap") ?: "512"; onboot = c.str("onboot") == "1"; agent = c.str("agent")?.startsWith("1") == true || c.str("agent")?.contains("enabled=1") == true
        c.keys.filter { NET_RE.matches(it) }.forEach { nets[it] = c.str(it).orEmpty() }
    }
    val disks = c?.keys?.filter { DISK_RE.matches(it) && c.str(it)?.contains("media=cdrom") != true }?.sorted().orEmpty()
    val valid = listOf(cores, memory).all { it.toIntOrNull()?.let { n -> n > 0 } == true } &&
        (type == GuestType.LXC || sockets.toIntOrNull()?.let { it > 0 } == true) &&
        grow.values.all { it.isBlank() || it.toIntOrNull()?.let { n -> n > 0 } == true }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Matériel de %s", name)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (c == null) { Text(cfg.error?.message ?: tr("Chargement…")); return@Column }
                Text(tr("Processeur et mémoire"), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NumField(cores, { cores = it }, tr("Cœurs"), Modifier.weight(1f))
                    if (type == GuestType.QEMU) NumField(sockets, { sockets = it }, tr("Sockets"), Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NumField(memory, { memory = it }, tr("RAM (Mo)"), Modifier.weight(1f))
                    if (type == GuestType.LXC) NumField(swap, { swap = it }, tr("Swap (Mo)"), Modifier.weight(1f))
                }
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(onboot, { onboot = it }); Text(tr("Démarrer avec le nœud")) }
                if (type == GuestType.QEMU) Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(agent, { agent = it }); Text(tr("Agent invité QEMU")) }

                if (disks.isNotEmpty()) {
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    Text(tr("Disques"), style = MaterialTheme.typography.labelLarge)
                    Text(tr("On peut seulement agrandir un disque, jamais le réduire. Pense à étendre la partition dans l'invité ensuite."), style = MaterialTheme.typography.bodySmall)
                    disks.forEach { d ->
                        val v = c.str(d).orEmpty()
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text(d, style = MaterialTheme.typography.bodyMedium)
                                Text(v.substringBefore(',') + (sizeGb(v)?.let { " · %.0f Go".format(it) } ?: ""), style = MaterialTheme.typography.bodySmall)
                            }
                            if (!d.startsWith("efidisk") && !d.startsWith("tpmstate"))
                                NumField(grow[d].orEmpty(), { grow[d] = it }, tr("+ Go"), Modifier.weight(0.6f))
                        }
                    }
                }

                if (nets.isNotEmpty()) {
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    Text(tr("Réseau"), style = MaterialTheme.typography.labelLarge)
                    nets.keys.sorted().forEach { k ->
                        val v = nets[k].orEmpty()
                        Text(k + " · " + v.substringBefore(','), style = MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(getOpt(v, "bridge").orEmpty(), { nets[k] = setOpt(v, "bridge", it.trim().ifEmpty { null }) },
                                label = { Text(tr("Pont")) }, singleLine = true, modifier = Modifier.weight(1f))
                            NumField(getOpt(v, "tag").orEmpty(), { nets[k] = setOpt(v, "tag", it.ifEmpty { null }) }, "VLAN", Modifier.weight(1f))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(getOpt(v, "firewall") == "1", { nets[k] = setOpt(v, "firewall", if (it) "1" else null) }); Text(tr("Pare-feu sur cette carte"))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(getOpt(v, "link_down") != "1", { nets[k] = setOpt(v, "link_down", if (it) null else "1") }); Text(tr("Câble branché"))
                        }
                    }
                }
                if (running) Text(tr("L'invité tourne : certains changements (CPU, RAM sans hotplug) ne s'appliqueront qu'au prochain redémarrage."), style = MaterialTheme.typography.bodySmall, color = Orange)
            }
        },
        confirmButton = {
            TextButton(enabled = c != null && valid, onClick = {
                val cfgNow = c ?: return@TextButton
                val p = mutableMapOf<String, String>()
                fun diff(k: String, v: String, def: String) { if ((cfgNow.str(k) ?: def) != v) p[k] = v }
                diff("cores", cores, "1"); diff("memory", memory, "512"); diff("onboot", if (onboot) "1" else "0", "0")
                if (type == GuestType.QEMU) {
                    diff("sockets", sockets, "1")
                    val wasAgent = cfgNow.str("agent")?.let { it.startsWith("1") || it.contains("enabled=1") } == true
                    if (wasAgent != agent) p["agent"] = if (agent) "1" else "0"
                } else diff("swap", swap, "512")
                nets.forEach { (k, v) -> if (cfgNow.str(k) != v) p[k] = v }
                val resizes = grow.filter { it.value.isNotBlank() }.map { it.key to "+${it.value}G" }
                onLaunch {
                    if (p.isNotEmpty()) client.updateConfig(node, type, vmid, p)
                    resizes.forEach { (d, s) -> client.resizeDisk(node, type, vmid, d, s) }
                }
            }) { Text(tr("Enregistrer")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annuler")) } },
    )
}

// ---------- Restaurer une sauvegarde ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RestoreDialog(
    client: PveClient, node: String, type: GuestType, vmid: Int, name: String, running: Boolean, backup: BackupFile,
    onDismiss: () -> Unit, onLaunch: (suspend () -> Unit) -> Unit,
) {
    val info = rememberLoader(node, backup.volid) {
        val st = runCatching { client.storages(node, if (type == GuestType.LXC) "rootdir" else "images").filter { it.active }.map { it.storage } }.getOrDefault(emptyList())
        Pair(st, runCatching { client.nextId() }.getOrNull())
    }
    var replace by remember { mutableStateOf(false) }
    var newId by remember { mutableStateOf("") }
    var storage by remember { mutableStateOf("") }
    var start by remember { mutableStateOf(false) }
    var unique by remember { mutableStateOf(true) }
    var sure by remember { mutableStateOf("") }
    info.data?.second?.let { if (newId.isEmpty()) newId = it.toString() }
    val idOk = replace || newId.toIntOrNull()?.let { it >= 100 } == true
    val replaceOk = !replace || (!running && sure.trim() == vmid.toString())
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Restaurer la sauvegarde")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${date(backup.ctime)} · ${bytes(backup.size)} · ${backup.storage}", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = !replace, onClick = { replace = false }, label = { Text(tr("Nouvel invité")) })
                    FilterChip(selected = replace, onClick = { replace = true }, label = { Text(tr("Remplacer %s", vmid)) })
                }
                if (!replace) {
                    NumField(newId, { newId = it }, tr("Nouvel ID"), Modifier.fillMaxWidth())
                    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(unique, { unique = it }); Text(tr("Nouvelles adresses MAC (évite les conflits réseau)")) }
                } else {
                    Text(tr("Les disques actuels de %s seront écrasés par la sauvegarde. Impossible de revenir en arrière.", name), color = Red, style = MaterialTheme.typography.bodySmall)
                    if (running) Text(tr("Arrête d'abord l'invité."), color = Red, style = MaterialTheme.typography.bodySmall)
                    else OutlinedTextField(sure, { sure = it }, label = { Text(tr("Tape %s pour confirmer", vmid)) }, singleLine = true)
                }
                info.data?.first?.takeIf { it.isNotEmpty() }?.let { st ->
                    Text(tr("Stockage cible"), style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = storage.isEmpty(), onClick = { storage = "" }, label = { Text(tr("Comme à l'origine")) })
                        st.forEach { s -> FilterChip(selected = storage == s, onClick = { storage = s }, label = { Text(s) }) }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(start, { start = it }); Text(tr("Démarrer après la restauration")) }
            }
        },
        confirmButton = {
            TextButton(enabled = idOk && replaceOk, onClick = {
                val target = if (replace) vmid else newId.toInt()
                onLaunch { client.restoreBackup(node, type, target, backup.volid, storage, force = replace, unique = !replace && unique, start = start) }
            }) { Text(tr("Restaurer"), color = if (replace) Red else MaterialTheme.colorScheme.primary) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annuler")) } },
    )
}

// ---------- Créer une VM ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CreateVmDialog(client: PveClient, node: String, onDismiss: () -> Unit, onLaunch: (suspend () -> Unit) -> Unit) {
    val info = rememberLoader(node, "vm") {
        val isoSt = runCatching { client.storages(node, "iso").filter { it.active } }.getOrDefault(emptyList())
        val isos = isoSt.flatMap { s -> runCatching { client.storageContent(node, s.storage, "iso").map { it.volid } }.getOrDefault(emptyList()) }.sorted()
        val img = runCatching { client.storages(node, "images").filter { it.active }.map { it.storage } }.getOrDefault(emptyList())
        val br = runCatching {
            client.get("/nodes/$node/network", mapOf("type" to "any_bridge")).let { e ->
                (e as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.str("iface") }
            }.sorted()
        }.getOrDefault(emptyList())
        VmInfo(isos, img, br.ifEmpty { listOf("vmbr0") }, runCatching { client.nextId() }.getOrNull())
    }
    var vmid by remember { mutableStateOf("") }
    var vmName by remember { mutableStateOf("") }
    var os by remember { mutableStateOf("l26") }
    var iso by remember { mutableStateOf<String?>(null) }
    var cores by remember { mutableStateOf("2") }
    var memory by remember { mutableStateOf("2048") }
    var disk by remember { mutableStateOf("32") }
    var storage by remember { mutableStateOf("") }
    var bridge by remember { mutableStateOf("") }
    var vlan by remember { mutableStateOf("") }
    var cpuHost by remember { mutableStateOf(false) }
    var start by remember { mutableStateOf(false) }
    info.data?.let { d ->
        if (vmid.isEmpty() && d.nextId != null) vmid = d.nextId.toString()
        if (storage.isEmpty()) storage = d.storages.firstOrNull { it == "local-lvm" } ?: d.storages.firstOrNull().orEmpty()
        if (bridge.isEmpty()) bridge = d.bridges.first()
    }
    LaunchedEffectOnce(os) { if (os == "win11") { if (memory.toIntOrNull() ?: 0 < 4096) memory = "4096"; if ((disk.toIntOrNull() ?: 0) < 64) disk = "64" } }
    val nameOk = vmName.isBlank() || Regex("[a-zA-Z0-9]([a-zA-Z0-9.-]{0,61}[a-zA-Z0-9])?").matches(vmName)
    val valid = storage.isNotEmpty() && nameOk && listOf(vmid, cores, memory, disk).all { it.toIntOrNull()?.let { n -> n > 0 } == true }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Nouvelle VM sur %s", node)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val d = info.data
                if (d == null) { Text(tr("Chargement…")); return@Column }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NumField(vmid, { vmid = it }, "ID", Modifier.weight(1f))
                    OutlinedTextField(vmName, { vmName = it.trim() }, label = { Text(tr("Nom")) }, isError = !nameOk, singleLine = true, modifier = Modifier.weight(2f))
                }
                Text(tr("Système"), style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("l26" to "Linux", "win11" to "Windows 11/2022+", "other" to tr("Autre")).forEach { (k, l) ->
                        FilterChip(selected = os == k, onClick = { os = k }, label = { Text(l) })
                    }
                }
                if (os == "win11") Text(tr("Windows : UEFI, TPM 2.0 et machine q35 sont ajoutés automatiquement. Prévois l'ISO des pilotes VirtIO."), style = MaterialTheme.typography.bodySmall)
                Text(tr("Image ISO"), style = MaterialTheme.typography.labelMedium)
                if (d.isos.isEmpty()) Text(tr("Aucune ISO sur ce nœud : télécharges-en une depuis l'écran Stockage du nœud."), style = MaterialTheme.typography.bodySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = iso == null, onClick = { iso = null }, label = { Text(tr("Aucune")) })
                    d.isos.forEach { v -> FilterChip(selected = iso == v, onClick = { iso = v }, label = { Text(v.substringAfterLast('/')) }) }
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
                NumField(vlan, { vlan = it }, tr("VLAN (facultatif)"), Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(cpuHost, { cpuHost = it }); Text(tr("CPU « host » (plus rapide, empêche la migration vers un CPU différent)")) }
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(start, { start = it }); Text(tr("Démarrer après la création")) }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                val p = mutableMapOf(
                    "vmid" to vmid, "cores" to cores, "sockets" to "1", "memory" to memory,
                    "ostype" to os, "scsihw" to "virtio-scsi-single",
                    "scsi0" to "$storage:$disk,iothread=1,discard=on",
                    "net0" to "virtio,bridge=$bridge" + (if (vlan.isNotBlank()) ",tag=$vlan" else "") + ",firewall=1",
                    "cpu" to if (cpuHost) "host" else "x86-64-v2-AES",
                    "agent" to "1", "start" to if (start) "1" else "0",
                )
                if (vmName.isNotBlank()) p["name"] = vmName
                iso?.let { p["ide2"] = "$it,media=cdrom" }
                // Disque d'abord : vide, il passe la main à l'ISO ; une fois l'OS installé, il démarre seul.
                p["boot"] = "order=scsi0" + if (iso != null) ";ide2" else ""
                if (os == "win11") {
                    p["bios"] = "ovmf"; p["machine"] = "q35"
                    p["efidisk0"] = "$storage:1,efitype=4m,pre-enrolled-keys=1"
                    p["tpmstate0"] = "$storage:1,version=v2.0"
                }
                onLaunch { client.createVm(node, p) }
            }) { Text(tr("Créer")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annuler")) } },
    )
}

private data class VmInfo(val isos: List<String>, val storages: List<String>, val bridges: List<String>, val nextId: Int?)

@Composable
private fun LaunchedEffectOnce(key: Any, block: () -> Unit) {
    androidx.compose.runtime.LaunchedEffect(key) { block() }
}
