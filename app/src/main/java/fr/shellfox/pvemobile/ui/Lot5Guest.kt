package fr.shellfox.pvemobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import fr.shellfox.pvemobile.api.GuestType
import fr.shellfox.pvemobile.api.PveClient
import fr.shellfox.pvemobile.api.agentFsInfo
import fr.shellfox.pvemobile.api.agentInterfaces
import fr.shellfox.pvemobile.api.agentOsInfo
import fr.shellfox.pvemobile.api.lng
import fr.shellfox.pvemobile.api.lxcInterfaces
import fr.shellfox.pvemobile.api.nodeWolMac
import fr.shellfox.pvemobile.api.setNodeWolMac
import fr.shellfox.pvemobile.api.setTagsAndNotes
import fr.shellfox.pvemobile.api.splitTags
import fr.shellfox.pvemobile.api.str
import fr.shellfox.pvemobile.tr
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** Ce que l'invité dit de lui-même : IP, OS, systèmes de fichiers (agent QEMU, ou interfaces LXC). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GuestInsideSection(client: PveClient, node: String, type: GuestType, vmid: Int, running: Boolean) {
    if (!running) return
    val clip = LocalClipboardManager.current
    val st = rememberLoader(node, vmid, "inside") {
        if (type == GuestType.LXC) Inside(runCatching { client.lxcInterfaces(node, vmid) }.getOrNull(), null, emptyList(), null)
        else coroutineScope {
            val i = async { runCatching { client.agentInterfaces(node, vmid) } }
            val o = async { runCatching { client.agentOsInfo(node, vmid) }.getOrNull() }
            val f = async { runCatching { client.agentFsInfo(node, vmid) }.getOrDefault(emptyList()) }
            val ifs = i.await()
            Inside(ifs.getOrNull(), o.await(), f.await(), ifs.exceptionOrNull()?.message)
        }
    }
    SectionCard(if (type == GuestType.LXC) tr("Réseau du conteneur") else tr("Dans la VM (agent QEMU)")) {
        val d = st.data
        if (d == null) { Text(if (st.loading) tr("Interrogation…") else st.error?.message ?: "", style = MaterialTheme.typography.bodySmall); return@SectionCard }
        if (d.ifaces == null) {
            val msg = d.error.orEmpty()
            Text(
                when {
                    type == GuestType.LXC -> tr("Adresses indisponibles (Proxmox 7.3 ou plus récent requis).")
                    msg.contains("not running", true) || msg.contains("not enabled", true) || msg.contains("No QEMU guest agent", true) ->
                        tr("L'agent QEMU ne répond pas. Installe qemu-guest-agent dans la VM et coche « Agent invité QEMU » dans Matériel.")
                    else -> tr("Agent QEMU indisponible : %s", msg.take(120))
                },
                style = MaterialTheme.typography.bodySmall,
            )
        }
        d.os?.let { o -> KeyValue("OS", o.str("pretty-name") ?: listOfNotNull(o.str("name"), o.str("version")).joinToString(" ")) ; o.str("kernel-release")?.let { KeyValue(tr("Noyau"), it) } }
        d.ifaces?.forEach { i ->
            if (i.ips.isEmpty()) return@forEach
            Text(i.name + (i.mac?.let { " · $it" } ?: ""), style = MaterialTheme.typography.labelMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                i.ips.forEach { ip ->
                    // Toucher une IP la copie.
                    SuggestionChip(onClick = { clip.setText(AnnotatedString(ip.substringBefore('/'))) }, label = { Text(ip) })
                }
            }
        }
        d.fs.forEach { f ->
            val total = f.lng("total-bytes"); val used = f.lng("used-bytes")
            UsageBar(f.str("mountpoint") ?: "?", frac(used, total), "${bytes(used)} / ${bytes(total)}")
        }
    }
}

private data class Inside(val ifaces: List<fr.shellfox.pvemobile.api.GuestIface>?, val os: kotlinx.serialization.json.JsonObject?, val fs: List<kotlinx.serialization.json.JsonObject>, val error: String?)

private val TAG_RE = Regex("[a-z0-9_+.-]{1,40}")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagsNotesDialog(
    client: PveClient, node: String, type: GuestType, vmid: Int, name: String,
    tags0: String, notes0: String, knownTags: List<String>,
    onDismiss: () -> Unit, onLaunch: (suspend () -> Unit) -> Unit,
) {
    var tags by remember { mutableStateOf(splitTags(tags0)) }
    var newTag by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf(notes0) }
    fun addTag(t: String) { val x = t.trim().lowercase(); if (TAG_RE.matches(x) && x !in tags) tags = tags + x; newTag = "" }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Tags et notes de %s", name)) },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(tr("Tags"), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    tags.forEach { t ->
                        InputChip(selected = true, onClick = { tags = tags - t }, label = { Text(t) }, trailingIcon = { Icon(Icons.Default.Close, tr("Retirer")) })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(newTag, { v -> if (v.endsWith(" ") || v.endsWith(",")) addTag(v.dropLast(1)) else newTag = v },
                        label = { Text(tr("Nouveau tag")) }, singleLine = true, isError = newTag.isNotEmpty() && !TAG_RE.matches(newTag.lowercase()),
                        modifier = Modifier.weight(1f))
                    TextButton(enabled = TAG_RE.matches(newTag.trim().lowercase()), onClick = { addTag(newTag) }) { Text(tr("Ajouter")) }
                }
                val sugg = knownTags.filter { it !in tags && (newTag.isBlank() || it.startsWith(newTag.lowercase())) }.take(12)
                if (sugg.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    sugg.forEach { t -> SuggestionChip(onClick = { addTag(t) }, label = { Text("+ $t") }) }
                }
                Text(tr("Notes"), style = MaterialTheme.typography.labelLarge)
                OutlinedTextField(notes, { notes = it }, minLines = 4, maxLines = 12, placeholder = { Text(tr("Markdown accepté, comme dans Proxmox")) })
                Text(tr("Évite d'y mettre des mots de passe : toute personne qui peut voir l'invité peut lire ses notes."), style = MaterialTheme.typography.bodySmall, color = Orange)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val finalTags = if (TAG_RE.matches(newTag.trim().lowercase())) tags + newTag.trim().lowercase() else tags
                onLaunch { client.setTagsAndNotes(node, type, vmid, finalTags.distinct(), notes) }
            }) { Text(tr("Enregistrer")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annuler")) } },
    )
}

private val MAC_RE = Regex("([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}")

/** Adresse MAC de réveil du nœud (à enregistrer pendant qu'il est allumé). */
@Composable
fun WolSection(client: PveClient, node: String, snackbar: androidx.compose.material3.SnackbarHostState) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val st = rememberLoader(node, "wol") { runCatching { client.nodeWolMac(node) }.getOrNull() }
    var editing by remember { mutableStateOf(false) }
    var mac by remember { mutableStateOf("") }
    SectionCard(tr("Réveil à distance (Wake-on-LAN)")) {
        val cur = st.data
        Text(
            if (cur != null) tr("Adresse MAC : %s. Si ce nœud s'éteint, un bouton « Réveiller » apparaîtra sur sa carte dans le tableau de bord.", cur)
            else tr("Aucune adresse MAC enregistrée. Renseigne-la maintenant (nœud allumé) pour pouvoir le réveiller plus tard depuis un autre nœud du cluster."),
            style = MaterialTheme.typography.bodySmall,
        )
        if (!editing) TextButton(onClick = { mac = cur.orEmpty(); editing = true }) { Text(if (cur == null) tr("Renseigner la MAC") else tr("Modifier")) }
        else Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(mac, { mac = it.trim() }, label = { Text("MAC (AA:BB:CC:DD:EE:FF)") }, singleLine = true,
                isError = mac.isNotEmpty() && !MAC_RE.matches(mac), modifier = Modifier.weight(1f))
            TextButton(enabled = MAC_RE.matches(mac), onClick = {
                editing = false
                scope.runAction(snackbar, tr("Adresse MAC enregistrée"), onDone = { st.refresh() }) { client.setNodeWolMac(node, mac.uppercase()) }
            }) { Text(tr("Enregistrer")) }
        }
        Text(tr("La carte réseau du nœud doit avoir le Wake-on-LAN activé (BIOS et « ethtool -s <carte> wol g »)."), style = MaterialTheme.typography.bodySmall)
    }
}
