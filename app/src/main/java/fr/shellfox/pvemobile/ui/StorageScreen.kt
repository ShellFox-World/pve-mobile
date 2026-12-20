package fr.shellfox.pvemobile.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.shellfox.pvemobile.api.PveClient
import fr.shellfox.pvemobile.api.StorageInfo
import fr.shellfox.pvemobile.api.Volume
import fr.shellfox.pvemobile.api.aplDownload
import fr.shellfox.pvemobile.api.aplinfo
import fr.shellfox.pvemobile.api.deleteVolume
import fr.shellfox.pvemobile.api.downloadUrl
import fr.shellfox.pvemobile.api.int
import fr.shellfox.pvemobile.api.networkIfaces
import fr.shellfox.pvemobile.api.storageContent
import fr.shellfox.pvemobile.api.str
import fr.shellfox.pvemobile.tr

private val CONTENT_LABEL = mapOf(
    "iso" to "ISO", "vztmpl" to "Modèles CT", "backup" to "Sauvegardes", "images" to "Disques VM",
    "rootdir" to "Disques CT", "snippets" to "Snippets", "import" to "Import",
)

/** Stockages (contenu, ISO, modèles CT) et réseau d'un nœud. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StorageScreen(serverId: String, node: String, onBack: () -> Unit, onTask: (String) -> Unit) {
    val server = rememberServer(serverId) ?: return
    val client = remember(server) { PveClient(server) }
    val snackbar = remember { SnackbarHostState() }
    var tab by remember { mutableStateOf(0) }
    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text(tr("Stockage et réseau · %s", node)) },
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Retour")) } },
                )
                TabRow(selectedTabIndex = tab) {
                    Tab(tab == 0, { tab = 0 }, text = { Text(tr("Stockages")) })
                    Tab(tab == 1, { tab = 1 }, text = { Text(tr("Réseau")) })
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (tab == 0) StoragesTab(client, server, node, snackbar, onTask) else NetworkTab(client, server, node)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StoragesTab(client: PveClient, server: fr.shellfox.pvemobile.data.ServerConfig, node: String, snackbar: SnackbarHostState, onTask: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val state = rememberLoader(server, node, "st") { client.storages(node).sortedBy { it.storage } }
    var open by remember { mutableStateOf<String?>(null) }
    var download by remember { mutableStateOf<StorageInfo?>(null) }
    var templates by remember { mutableStateOf<StorageInfo?>(null) }
    var toDelete by remember { mutableStateOf<Pair<StorageInfo, Volume>?>(null) }

    if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    state.error?.let { ErrorPanel(it, server) { state.refresh() }; return }
    val list = state.data ?: return
    LazyColumn(Modifier.fillMaxSize()) {
        items(list, key = { it.storage }) { st ->
            SectionCard(st.storage) {
                Text("${st.type} · " + st.content.split(',').joinToString(", ") { tr(CONTENT_LABEL[it] ?: it) }, style = MaterialTheme.typography.bodySmall)
                if (!st.active) Text(tr("Inactif"), color = Red, style = MaterialTheme.typography.bodySmall)
                else if (st.total > 0) UsageBar(tr("Occupation"), frac(st.used, st.total), "${bytes(st.used)} / ${bytes(st.total)}")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (st.active) AssistChip(onClick = { open = if (open == st.storage) null else st.storage },
                        label = { Text(if (open == st.storage) tr("Masquer le contenu") else tr("Contenu")) }, leadingIcon = { Icon(Icons.Default.Inventory2, null) })
                    if (st.active && ("iso" in st.content || "vztmpl" in st.content))
                        AssistChip(onClick = { download = st }, label = { Text(tr("Télécharger par URL")) }, leadingIcon = { Icon(Icons.Default.CloudDownload, null) })
                    if (st.active && "vztmpl" in st.content)
                        AssistChip(onClick = { templates = st }, label = { Text(tr("Modèles CT officiels")) }, leadingIcon = { Icon(Icons.Default.CloudDownload, null) })
                }
                if (open == st.storage) StorageContentList(client, node, st) { v -> toDelete = st to v }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    download?.let { st ->
        DownloadUrlDialog(st, onDismiss = { download = null }) { url, content, file, sum, algo ->
            download = null
            scope.runAction(snackbar, tr("Téléchargement lancé sur le serveur")) { client.downloadUrl(node, st.storage, url, content, file, sum, algo).also { if (it.isNotEmpty()) onTask(it) } }
        }
    }
    templates?.let { st ->
        TemplatesDialog(client, node, onDismiss = { templates = null }) { tpl ->
            templates = null
            scope.runAction(snackbar, tr("Téléchargement du modèle lancé")) { client.aplDownload(node, st.storage, tpl).also { if (it.isNotEmpty()) onTask(it) } }
        }
    }
    toDelete?.let { (st, v) ->
        ConfirmDialog(
            title = tr("Supprimer %s ?", v.name),
            text = tr("Le fichier sera effacé de %s (%s). Impossible de revenir en arrière.", st.storage, bytes(v.size)),
            confirm = tr("Supprimer"), danger = true,
            onConfirm = { scope.runAction(snackbar, tr("Suppression lancée"), onDone = { open = null }) { client.deleteVolume(node, st.storage, v.volid) } },
            onDismiss = { toDelete = null },
        )
    }
}

@Composable
private fun StorageContentList(client: PveClient, node: String, st: StorageInfo, onDelete: (Volume) -> Unit) {
    val content = rememberLoader(node, st.storage, "content") { client.storageContent(node, st.storage).sortedWith(compareBy({ it.content }, { -it.ctime })) }
    if (content.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    content.error?.let { Text(it.message ?: tr("Erreur"), color = Red, style = MaterialTheme.typography.bodySmall) }
    val vols = content.data ?: return
    if (vols.isEmpty()) Text(tr("Vide"), style = MaterialTheme.typography.bodySmall)
    vols.groupBy { it.content }.forEach { (c, list) ->
        Text(tr(CONTENT_LABEL[c] ?: c) + " (${list.size})", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
        list.take(60).forEach { v ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(v.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(listOfNotNull(bytes(v.size), v.ctime.takeIf { it > 0 }?.let { date(it) }, v.vmid.takeIf { it > 0 }?.let { "ID $it" }, v.notes).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                // Les disques d'invités se suppriment depuis l'invité, pas ici.
                if (c == "iso" || c == "vztmpl" || c == "backup" || c == "snippets")
                    IconButton(onClick = { onDelete(v) }) { Icon(Icons.Default.Delete, tr("Supprimer"), tint = Red) }
            }
        }
        if (list.size > 60) Text(tr("… et %d autres", list.size - 60), style = MaterialTheme.typography.bodySmall)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DownloadUrlDialog(st: StorageInfo, onDismiss: () -> Unit, onGo: (String, String, String, String?, String?) -> Unit) {
    var url by remember { mutableStateOf("") }
    var content by remember { mutableStateOf(if ("iso" in st.content) "iso" else "vztmpl") }
    var file by remember { mutableStateOf("") }
    var sum by remember { mutableStateOf("") }
    val urlOk = Regex("https?://\\S+").matches(url.trim())
    val name = file.ifBlank { url.substringBefore('?').substringAfterLast('/') }
    val nameOk = Regex("[A-Za-z0-9._+-]+").matches(name) &&
        (if (content == "iso") name.endsWith(".iso", true) || name.endsWith(".img", true) else Regex(".*\\.tar\\.(gz|xz|zst)$").matches(name))
    val algo = when (sum.trim().length) { 32 -> "md5"; 40 -> "sha1"; 64 -> "sha256"; 128 -> "sha512"; else -> null }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Télécharger sur %s", st.storage)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if ("iso" in st.content) FilterChip(selected = content == "iso", onClick = { content = "iso" }, label = { Text("ISO") })
                    if ("vztmpl" in st.content) FilterChip(selected = content == "vztmpl", onClick = { content = "vztmpl" }, label = { Text(tr("Modèle CT")) })
                }
                OutlinedTextField(url, { url = it.trim() }, label = { Text("URL") }, isError = url.isNotEmpty() && !urlOk, singleLine = true)
                OutlinedTextField(file, { file = it.trim() }, label = { Text(tr("Nom du fichier (facultatif)")) }, placeholder = { Text(name) }, isError = url.isNotEmpty() && !nameOk, singleLine = true)
                OutlinedTextField(sum, { sum = it.trim() }, label = { Text(tr("Somme de contrôle (facultatif)")) }, isError = sum.isNotEmpty() && algo == null, singleLine = true)
                if (algo != null) Text(tr("Vérifiée en %s après le téléchargement.", algo.uppercase()), style = MaterialTheme.typography.bodySmall)
                Text(tr("C'est le serveur qui télécharge : le téléphone peut être fermé pendant ce temps."), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(enabled = urlOk && nameOk && (sum.isBlank() || algo != null), onClick = { onGo(url.trim(), content, name, sum.ifBlank { null }, algo) }) { Text(tr("Télécharger")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annuler")) } },
    )
}

@Composable
private fun TemplatesDialog(client: PveClient, node: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val list = rememberLoader(node, "apl") { client.aplinfo(node).filter { it.str("section") == "system" || it.str("type") == "lxc" }.sortedBy { it.str("template") } }
    var q by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Modèles CT officiels")) },
        text = {
            Column {
                OutlinedTextField(q, { q = it }, label = { Text(tr("Filtrer (debian, ubuntu, alpine…)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (list.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                list.error?.let { Text(it.message ?: tr("Erreur"), color = Red) }
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(list.data.orEmpty().filter { q.isBlank() || it.str("template").orEmpty().contains(q.trim(), true) }, key = { it.str("template") ?: "" }) { t ->
                        Column(Modifier.fillMaxWidth().clickable { onPick(t.str("template") ?: return@clickable) }.padding(vertical = 8.dp)) {
                            Text(t.str("template") ?: "?", style = MaterialTheme.typography.bodyMedium)
                            Text(t.str("headline") ?: t.str("os") ?: "", style = MaterialTheme.typography.bodySmall, maxLines = 1)
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Fermer")) } },
    )
}

@Composable
private fun NetworkTab(client: PveClient, server: fr.shellfox.pvemobile.data.ServerConfig, node: String) {
    val state = rememberLoader(server, node, "net") { client.networkIfaces(node) }
    if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    state.error?.let { ErrorPanel(it, server) { state.refresh() }; return }
    val list = state.data ?: return
    LazyColumn(Modifier.fillMaxSize()) {
        items(list, key = { it.str("iface") ?: "" }) { i ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                StatusDot(if (i.int("active") == 1) "online" else "stopped")
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("${i.str("iface")} · ${i.str("type")}", style = MaterialTheme.typography.bodyLarge)
                    val det = listOfNotNull(
                        i.str("cidr") ?: i.str("address"), i.str("gateway")?.let { tr("passerelle %s", it) },
                        i.str("bridge_ports")?.takeIf { it.isNotBlank() }?.let { tr("ports %s", it) },
                        i.str("bond-slaves") ?: i.str("slaves"),
                        i.str("bridge_vlan_aware")?.takeIf { it == "1" }?.let { tr("VLAN-aware") },
                        i.str("cidr6"), i.str("comments")?.trim(),
                    ).joinToString(" · ")
                    if (det.isNotEmpty()) Text(det, style = MaterialTheme.typography.bodySmall)
                    if (i.int("autostart") != 1 && i.str("type") != "eth") Text(tr("Pas de démarrage automatique"), style = MaterialTheme.typography.bodySmall, color = Orange)
                }
            }
            HorizontalDivider()
        }
        item {
            Text(tr("Lecture seule : modifier le réseau depuis un téléphone peut couper l'accès au serveur."), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(16.dp))
        }
    }
}
