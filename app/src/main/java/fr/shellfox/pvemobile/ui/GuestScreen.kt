package fr.shellfox.pvemobile.ui

import fr.shellfox.pvemobile.tr
import fr.shellfox.pvemobile.I18n
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.MoveUp
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.SettingsBackupRestore
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.collectAsState
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Star
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.shellfox.pvemobile.api.BackupFile
import fr.shellfox.pvemobile.api.GuestType
import fr.shellfox.pvemobile.api.PveClient
import fr.shellfox.pvemobile.api.updateConfig
import fr.shellfox.pvemobile.api.PveTask
import fr.shellfox.pvemobile.api.Snapshot
import fr.shellfox.pvemobile.api.StorageInfo
import fr.shellfox.pvemobile.api.dbl
import fr.shellfox.pvemobile.api.int
import fr.shellfox.pvemobile.api.lng
import fr.shellfox.pvemobile.api.str
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject

private data class GuestData(
    val status: JsonObject,
    val config: JsonObject,
    val snapshots: List<Snapshot>,
    val backups: List<BackupFile>,
    val storages: List<StorageInfo>,
    val tasks: List<PveTask>,
)

private data class PendingAction(val action: String, val title: String, val text: String, val danger: Boolean)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GuestScreen(
    serverId: String,
    node: String,
    type: GuestType,
    vmid: Int,
    onBack: () -> Unit,
    onConsole: () -> Unit,
    onTask: (PveTask) -> Unit,
    onFirewall: () -> Unit = {},
    onSerial: () -> Unit = {},
) {
    val server = rememberServer(serverId) ?: return
    val client = remember(server) { PveClient(server) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val state = rememberLoader(server, node, vmid) {
        coroutineScope {
            val st = async { client.guestStatus(node, type, vmid) }
            val cfg = async { runCatching { client.guestConfig(node, type, vmid) }.getOrDefault(JsonObject(emptyMap())) }
            val sn = async { runCatching { client.snapshots(node, type, vmid) }.getOrDefault(emptyList()) }
            val bk = async { runCatching { client.backups(node, vmid) }.getOrDefault(emptyList()) }
            val sto = async { runCatching { client.storages(node, "backup").filter { it.active } }.getOrDefault(emptyList()) }
            val t = async { runCatching { client.nodeTasks(node, vmid, 20) }.getOrDefault(emptyList()) }
            GuestData(st.await(), cfg.await(), sn.await(), bk.await(), sto.await(), t.await())
        }
    }
    LaunchedEffect(state) { while (true) { delay(8_000); if (state.error == null) state.refresh() } }

    var pending by remember { mutableStateOf<PendingAction?>(null) }
    var snapDialog by remember { mutableStateOf(false) }
    var backupDialog by remember { mutableStateOf(false) }
    var cloneDialog by remember { mutableStateOf(false) }
    var hwDialog by remember { mutableStateOf(false) }
    var tagsDialog by remember { mutableStateOf(false) }
    var serialHelp by remember { mutableStateOf(false) }
    var restoreOf by remember { mutableStateOf<fr.shellfox.pvemobile.api.BackupFile?>(null) }
    var migrateDialog by remember { mutableStateOf(false) }
    var snapAction by remember { mutableStateOf<Pair<String, Snapshot>?>(null) }

    val name = state.data?.status?.str("name") ?: "$vmid"

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("$vmid · $name", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Retour")) } },
                actions = {
                    val prefs = fr.shellfox.pvemobile.data.AppPrefs.get(androidx.compose.ui.platform.LocalContext.current)
                    val favs by prefs.favorites.collectAsState()
                    val fav = prefs.favKey(serverId, vmid) in favs
                    IconButton(onClick = { prefs.toggleFavorite(serverId, vmid) }) {
                        Icon(if (fav) Icons.Default.Star else Icons.Default.StarBorder, if (fav) tr("Retirer des favoris") else tr("Ajouter aux favoris"),
                            tint = if (fav) FoxOrange else androidx.compose.material3.LocalContentColor.current)
                    }
                    IconButton(onClick = onConsole) { Icon(Icons.Default.Terminal, "Console") }
                },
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
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    val st = data.status
                    val status = st.str("qmpstatus") ?: st.str("status") ?: "unknown"
                    val running = st.str("status") == "running"

                    item {
                        SectionCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                StatusDot(status, 12)
                                Spacer(Modifier.width(8.dp))
                                Text(tr("%s sur %s — %s", type.label, node, status), style = MaterialTheme.typography.titleSmall)
                            }
                            if (running) {
                                val cpus = st.int("cpus").coerceAtLeast(1)
                                UsageBar("CPU ($cpus vCPU)", st.dbl("cpu").toFloat(), pct(st.dbl("cpu")))
                                UsageBar("RAM", frac(st.lng("mem"), st.lng("maxmem")), "${bytes(st.lng("mem"))} / ${bytes(st.lng("maxmem"))}")
                                if (type == GuestType.LXC && st.lng("maxdisk") > 0)
                                    UsageBar(tr("Disque"), frac(st.lng("disk"), st.lng("maxdisk")), "${bytes(st.lng("disk"))} / ${bytes(st.lng("maxdisk"))}")
                                KeyValue(tr("Uptime"), uptime(st.lng("uptime")))
                                KeyValue(tr("Réseau ↓/↑"), "${bytes(st.lng("netin"))} / ${bytes(st.lng("netout"))}")
                            } else {
                                KeyValue(tr("RAM allouée"), bytes(st.lng("maxmem")))
                                if (st.lng("maxdisk") > 0) KeyValue(tr("Disque"), bytes(st.lng("maxdisk")))
                            }
                            data.config.str("ostype")?.let { KeyValue("OS", it) }
                            data.config.str("hostname")?.let { KeyValue("Hostname", it) }
                            (data.config.str("net0"))?.let { KeyValue("net0", it.take(70)) }
                            data.config.str("onboot")?.let { KeyValue(tr("Au démarrage"), if (it == "1") "oui" else "non") }
                            st.str("lock")?.let { KeyValue(tr("Verrou"), it) }
                            data.config.str("description")?.let { notesText(it) }?.takeIf { it.isNotBlank() }?.let { KeyValue("Notes", it.take(400)) }
                        }
                    }

                    item {
                        SectionCard("Actions") {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                fun ask(a: String, t: String, x: String, d: Boolean = false) { pending = PendingAction(a, t, x, d) }
                                if (!running) {
                                    ActionChip(tr("Démarrer"), Icons.Default.PlayArrow, Green) { ask("start", tr("Démarrer %s ?", name), tr("Le %s va démarrer.", type.label)) }
                                    if (status == "suspended" || status == "paused")
                                        ActionChip(tr("Reprendre"), Icons.Default.PlayArrow, Green) { ask("resume", tr("Reprendre %s ?", name), tr("Reprise de l'exécution.")) }
                                } else {
                                    ActionChip(tr("Éteindre"), Icons.Default.PowerSettingsNew, null) { ask("shutdown", tr("Éteindre %s ?", name), tr("Extinction propre (ACPI / init).")) }
                                    ActionChip(tr("Redémarrer"), Icons.Default.RestartAlt, null) { ask("reboot", tr("Redémarrer %s ?", name), tr("Redémarrage propre.")) }
                                    if (type == GuestType.QEMU)
                                        ActionChip(tr("Suspendre"), Icons.Default.Pause, null) { ask("suspend", tr("Suspendre %s ?", name), tr("La VM sera mise en pause en mémoire.")) }
                                    ActionChip(tr("Arrêt forcé"), Icons.Default.Stop, Red) { ask("stop", tr("Arrêt forcé de %s ?", name), tr("Équivaut à débrancher la prise : risque de perte de données."), true) }
                                }
                                ActionChip("Console", Icons.Default.Terminal, null, onConsole)
                                if (type == GuestType.QEMU) ActionChip(tr("Console série"), Icons.Default.Terminal, null) {
                                    if (data.config.str("serial0") != null) onSerial() else serialHelp = true
                                }
                                ActionChip("Snapshot", Icons.Default.CameraAlt, null) { snapDialog = true }
                                ActionChip(tr("Sauvegarder"), Icons.Default.Backup, null) { backupDialog = true }
                                ActionChip(tr("Cloner"), Icons.Default.ContentCopy, null) { cloneDialog = true }
                                ActionChip(tr("Migrer"), Icons.Default.MoveUp, null) { migrateDialog = true }
                                ActionChip(tr("Matériel"), Icons.Default.Memory, null) { hwDialog = true }
                                ActionChip(tr("Pare-feu"), Icons.Default.Shield, null, onFirewall)
                                ActionChip(tr("Tags et notes"), Icons.AutoMirrored.Filled.Label, null) { tagsDialog = true }
                            }
                        }
                    }

                    item { GuestInsideSection(client, node, type, vmid, running) }

                    item { HistorySection(client, "/nodes/$node/${type.api}/$vmid", isNode = false) }

                    item { SectionCard(tr("Snapshots (%d)", data.snapshots.size)) { if (data.snapshots.isEmpty()) Text(tr("Aucun snapshot"), style = MaterialTheme.typography.bodySmall) } }
                    items(data.snapshots, key = { "s-" + it.name }) { s ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(s.name + if (s.vmstate) tr(" (RAM incluse)") else "", style = MaterialTheme.typography.bodyLarge)
                                Text(listOf(date(s.snaptime), s.description).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, maxLines = 2)
                            }
                            IconButton(onClick = { snapAction = "rollback" to s }) { Icon(Icons.Default.Restore, tr("Restaurer")) }
                            IconButton(onClick = { snapAction = "delete" to s }) { Icon(Icons.Default.Delete, tr("Supprimer"), tint = Red) }
                        }
                    }

                    item { SectionCard(tr("Sauvegardes (%d)", data.backups.size)) { if (data.backups.isEmpty()) Text(tr("Aucune sauvegarde trouvée sur les stockages actifs du nœud"), style = MaterialTheme.typography.bodySmall) } }
                    items(data.backups, key = { "b-" + it.volid }) { b ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(date(b.ctime) + " · " + bytes(b.size), style = MaterialTheme.typography.bodyLarge)
                                Text(b.storage + (if (b.notes.isNotBlank()) " · ${b.notes}" else ""), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(onClick = { restoreOf = b }) { Icon(Icons.Default.SettingsBackupRestore, tr("Restaurer cette sauvegarde")) }
                        }
                    }

                    item { SectionCard(tr("Tâches")) { if (data.tasks.isEmpty()) Text(tr("Aucune tâche"), style = MaterialTheme.typography.bodySmall) } }
                    items(data.tasks, key = { "t-" + it.upid }) { t -> TaskRow(t) { onTask(t) } }
                }
            }
        }
    }

    pending?.let { p ->
        ConfirmDialog(p.title, p.text, confirm = tr("Confirmer"), danger = p.danger,
            onConfirm = {
                scope.runAction(snackbar, tr("Tâche lancée"), onDone = { state.refresh() }) {
                    client.guestAction(node, type, vmid, p.action)
                }
            },
            onDismiss = { pending = null })
    }

    snapAction?.let { (kind, s) ->
        ConfirmDialog(
            if (kind == "rollback") tr("Restaurer « %s » ?", s.name) else tr("Supprimer « %s » ?", s.name),
            if (kind == "rollback") tr("L'état actuel sera perdu et remplacé par celui du snapshot.") else tr("Le snapshot sera supprimé définitivement."),
            confirm = if (kind == "rollback") tr("Restaurer") else tr("Supprimer"), danger = true,
            onConfirm = {
                scope.runAction(snackbar, tr("Tâche lancée"), onDone = { state.refresh() }) {
                    if (kind == "rollback") client.rollbackSnapshot(node, type, vmid, s.name)
                    else client.deleteSnapshot(node, type, vmid, s.name)
                }
            },
            onDismiss = { snapAction = null },
        )
    }

    if (snapDialog) {
        var sName by remember { mutableStateOf("snap" + java.text.SimpleDateFormat("yyyyMMdd_HHmm", java.util.Locale.FRANCE).format(java.util.Date())) }
        var desc by remember { mutableStateOf("") }
        var withRam by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { snapDialog = false },
            title = { Text(tr("Nouveau snapshot")) },
            text = {
                Column {
                    OutlinedTextField(sName, { v -> sName = v.filter { it.isLetterOrDigit() || it == '_' || it == '-' } }, label = { Text(tr("Nom")) }, singleLine = true)
                    OutlinedTextField(desc, { desc = it }, label = { Text("Description") })
                    if (type == GuestType.QEMU) Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(withRam, { withRam = it }); Text(tr("Inclure la RAM"))
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = sName.isNotBlank() && sName.first().isLetter(), onClick = {
                    snapDialog = false
                    scope.runAction(snackbar, tr("Snapshot en cours"), onDone = { state.refresh() }) {
                        client.createSnapshot(node, type, vmid, sName, desc, withRam)
                    }
                }) { Text(tr("Créer")) }
            },
            dismissButton = { TextButton(onClick = { snapDialog = false }) { Text(tr("Annuler")) } },
        )
    }

    if (serialHelp) {
        ConfirmDialog(
            title = tr("Ajouter un port série ?"),
            text = tr("La console série est un terminal texte, plus fluide que l'écran VNC sur un téléphone. Il faut un port série sur la VM (serial0 = socket, ajouté au prochain démarrage) et, dans un Linux, activer la console dessus : ajoute console=ttyS0 aux options du noyau, ou lance « systemctl enable --now serial-getty@ttyS0 »."),
            confirm = tr("Ajouter serial0"),
            onConfirm = { scope.runAction(snackbar, tr("Port série ajouté : redémarre la VM"), onDone = { state.refresh() }) { client.updateConfig(node, type, vmid, mapOf("serial0" to "socket")) } },
            onDismiss = { serialHelp = false },
        )
    }
    if (tagsDialog) {
        val cfg = state.data?.config
        val known = remember { mutableStateOf(emptyList<String>()) }
        androidx.compose.runtime.LaunchedEffect(Unit) {
            known.value = runCatching { client.resources().flatMap { fr.shellfox.pvemobile.api.splitTags(it.tags) }.distinct().sorted() }.getOrDefault(emptyList())
        }
        TagsNotesDialog(client, node, type, vmid, name, cfg?.str("tags").orEmpty(), cfg?.str("description").orEmpty(), known.value,
            onDismiss = { tagsDialog = false }) { job ->
            tagsDialog = false
            scope.runAction(snackbar, tr("Tags et notes enregistrés"), onDone = { state.refresh() }) { job() }
        }
    }
    if (hwDialog) {
        val running = state.data?.status?.str("status") == "running"
        HardwareDialog(client, node, type, vmid, name, running, onDismiss = { hwDialog = false }) { job ->
            hwDialog = false
            scope.runAction(snackbar, tr("Matériel mis à jour"), onDone = { state.refresh() }) { job() }
        }
    }
    restoreOf?.let { b ->
        val running = state.data?.status?.str("status") == "running"
        RestoreDialog(client, node, type, vmid, name, running, b, onDismiss = { restoreOf = null }) { job ->
            restoreOf = null
            scope.runAction(snackbar, tr("Restauration lancée — suis-la dans les tâches"), onDone = { state.refresh() }) { job() }
        }
    }
    if (cloneDialog) {
        val isTemplate = state.data?.config?.str("template") == "1"
        CloneDialog(client, node, type, vmid, name, isTemplate, onDismiss = { cloneDialog = false }) { job ->
            cloneDialog = false
            scope.runAction(snackbar, tr("Clonage lancé"), onDone = { state.refresh() }) { job() }
        }
    }
    if (migrateDialog) {
        val running = state.data?.status?.str("status") == "running"
        MigrateDialog(client, node, type, vmid, name, running, onDismiss = { migrateDialog = false }) { job ->
            migrateDialog = false
            scope.runAction(snackbar, tr("Migration lancée — suis-la dans les tâches"), onDone = { state.refresh() }) { job() }
        }
    }
    if (backupDialog) {
        val storages = state.data?.storages.orEmpty()
        var storage by remember { mutableStateOf(storages.firstOrNull { it.type == "pbs" }?.storage ?: storages.firstOrNull()?.storage ?: "") }
        var mode by remember { mutableStateOf("snapshot") }
        var notes by remember { mutableStateOf(tr("{{guestname}} — depuis PVE Mobile")) }
        AlertDialog(
            onDismissRequest = { backupDialog = false },
            title = { Text(tr("Sauvegarder maintenant")) },
            text = {
                Column {
                    Text(tr("Stockage"), style = MaterialTheme.typography.labelMedium)
                    if (storages.isEmpty()) Text(tr("Aucun stockage de sauvegarde actif sur %s", node), color = Red)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        storages.forEach { s ->
                            FilterChip(selected = storage == s.storage, onClick = { storage = s.storage }, label = { Text("${s.storage} (${s.type})") })
                        }
                    }
                    Text("Mode", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("snapshot" to "Snapshot", "suspend" to tr("Suspendu"), "stop" to tr("Arrêt")).forEach { (k, l) ->
                            FilterChip(selected = mode == k, onClick = { mode = k }, label = { Text(l) })
                        }
                    }
                    OutlinedTextField(notes, { notes = it }, label = { Text("Notes") })
                }
            },
            confirmButton = {
                TextButton(enabled = storage.isNotBlank(), onClick = {
                    backupDialog = false
                    scope.runAction(snackbar, tr("Sauvegarde lancée vers %s", storage), onDone = { state.refresh() }) {
                        client.backupNow(node, vmid, storage, mode, notes)
                    }
                }) { Text(tr("Lancer")) }
            },
            dismissButton = { TextButton(onClick = { backupDialog = false }) { Text(tr("Annuler")) } },
        )
    }
}

@Composable
private fun ActionChip(label: String, icon: ImageVector, tint: androidx.compose.ui.graphics.Color?, onClick: () -> Unit) {
    AssistChip(
        onClick = onClick,
        label = { Text(label) },
        leadingIcon = { Icon(icon, null, tint = tint ?: MaterialTheme.colorScheme.onSurfaceVariant) },
    )
}


/** Les notes Proxmox sont en Markdown avec du HTML (ex. community-scripts) : on n'en garde que le texte lisible. */
internal fun notesText(raw: String): String {
    val noImg = raw.replace(Regex("(?is)<img[^>]*>"), "")
    val text = androidx.core.text.HtmlCompat.fromHtml(noImg.replace("\n", "<br>"), androidx.core.text.HtmlCompat.FROM_HTML_MODE_COMPACT).toString()
    return text.replace(Regex("[*_#`>]+"), "").lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
}
