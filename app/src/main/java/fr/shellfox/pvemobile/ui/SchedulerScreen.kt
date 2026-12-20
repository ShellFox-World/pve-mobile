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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import fr.shellfox.pvemobile.api.PveClient
import fr.shellfox.pvemobile.api.Resource
import fr.shellfox.pvemobile.api.backupJobs
import fr.shellfox.pvemobile.api.int
import fr.shellfox.pvemobile.api.lng
import fr.shellfox.pvemobile.api.notBackedUp
import fr.shellfox.pvemobile.api.setBackupJobEnabled
import fr.shellfox.pvemobile.api.str
import fr.shellfox.pvemobile.data.AuthMode
import fr.shellfox.pvemobile.tr
import fr.shellfox.pvemobile.work.ScheduleStore
import fr.shellfox.pvemobile.work.ScheduleWorker
import fr.shellfox.pvemobile.work.ScheduledAction
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

private val DAYS = listOf(1 to "Lu", 2 to "Ma", 3 to "Me", 4 to "Je", 5 to "Ve", 6 to "Sa", 7 to "Di")

/** Actions planifiées depuis le téléphone + tâches de sauvegarde planifiées côté Proxmox. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SchedulerScreen(serverId: String, onBack: () -> Unit) {
    val server = rememberServer(serverId) ?: return
    val client = remember(server) { PveClient(server) }
    val ctx = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var version by remember { mutableIntStateOf(0) }
    val actions = remember(version) { ScheduleStore.all(ctx).filter { it.serverId == serverId }.sortedBy { it.hour * 60 + it.minute } }
    val srv = rememberLoader(server, "sched") {
        coroutineScope {
            val j = async { runCatching { client.backupJobs() } }
            val n = async { client.notBackedUp() }
            val g = async { client.resources().filter { it.type == "qemu" || it.type == "lxc" } }
            Triple(j.await(), n.await(), g.await())
        }
    }
    var adding by remember { mutableStateOf(false) }
    var toDelete by remember { mutableStateOf<ScheduledAction?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(tr("Planificateur · %s", server.label)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Retour")) } },
            )
        },
        floatingActionButton = { FloatingActionButton(onClick = { adding = true }) { Icon(Icons.Default.Add, tr("Planifier une action")) } },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize()) {
            item {
                SectionCard(tr("Actions planifiées (%d)", actions.size)) {
                    Text(tr("Proxmox ne sait pas démarrer ou arrêter une VM à heure fixe : c'est ton téléphone qui envoie l'ordre, à quelques minutes près. Il doit être allumé et connecté au réseau du serveur."), style = MaterialTheme.typography.bodySmall)
                    if (!server.demo && server.authMode != AuthMode.TOKEN)
                        Text(tr("Ce serveur est connecté par mot de passe : les actions planifiées demandent un jeton API."), color = Red, style = MaterialTheme.typography.bodySmall)
                }
            }
            items(actions, key = { it.id }) { a ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("%02d:%02d · %s".format(a.hour, a.minute, ScheduleWorker.actionLabel(a.action)), style = MaterialTheme.typography.bodyLarge)
                        Text("${a.name} (${a.vmid}) · " + if (a.days.size == 7) tr("tous les jours") else DAYS.filter { it.first in a.days }.joinToString(" ") { tr(dayName(it.first)) },
                            style = MaterialTheme.typography.bodySmall)
                        if (a.lastRun > 0) Text(tr("Dernière fois %s : %s", date(a.lastRun), if (a.lastResult == "ok") tr("OK") else a.lastResult),
                            style = MaterialTheme.typography.bodySmall, color = if (a.lastResult == "ok") Green else Red, maxLines = 2)
                    }
                    Switch(a.enabled, { v -> ScheduleStore.upsert(ctx, a.copy(enabled = v)); version++ })
                    IconButton(onClick = { toDelete = a }) { Icon(Icons.Default.Delete, tr("Supprimer"), tint = Red) }
                }
                HorizontalDivider()
            }

            item {
                SectionCard(tr("Sauvegardes planifiées sur le serveur")) {
                    val jobs = srv.data?.first
                    when {
                        srv.loading && srv.data == null -> Text(tr("Chargement…"), style = MaterialTheme.typography.bodySmall)
                        jobs == null -> Text(srv.error?.message ?: "", color = Red, style = MaterialTheme.typography.bodySmall)
                        jobs.isFailure -> Text(jobs.exceptionOrNull()?.message ?: tr("Erreur"), color = Red, style = MaterialTheme.typography.bodySmall)
                        jobs.getOrNull().isNullOrEmpty() -> Text(tr("Aucune tâche de sauvegarde planifiée (Datacenter → Sauvegarde)."), style = MaterialTheme.typography.bodySmall)
                    }
                    jobs?.getOrNull()?.forEach { j ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(j.str("schedule") ?: j.str("starttime") ?: "?", style = MaterialTheme.typography.bodyLarge)
                                val who = if (j.int("all") == 1) tr("tous les invités") else j.str("vmid") ?: j.str("pool")?.let { tr("pool %s", it) } ?: "?"
                                Text(listOfNotNull(who, j.str("storage"), j.str("mode"), j.lng("next-run").takeIf { it > 0 }?.let { tr("prochaine %s", date(it)) }, j.str("comment"))
                                    .joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                            }
                            val id = j.str("id")
                            if (id != null) Switch(j.str("enabled") != "0", { v ->
                                scope.runAction(snackbar, if (v) tr("Tâche activée") else tr("Tâche désactivée"), onDone = { srv.refresh() }) { client.setBackupJobEnabled(id, v) }
                            })
                        }
                    }
                    val nb = srv.data?.second.orEmpty()
                    if (nb.isNotEmpty()) {
                        Text(tr("Jamais sauvegardés par une tâche planifiée (%d)", nb.size), style = MaterialTheme.typography.labelLarge, color = Orange, modifier = Modifier.padding(top = 8.dp))
                        Text(nb.joinToString(", ") { "${it.str("name") ?: "?"} (${it.int("vmid")})" }, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            item { Spacer(Modifier.height(80.dp)) }
        }
    }

    if (adding) AddScheduleDialog(srv.data?.third.orEmpty(), onDismiss = { adding = false }) { r, action, h, m, days ->
        adding = false
        ScheduleStore.upsert(ctx, ScheduledAction(
            serverId = serverId, node = r.node, type = r.type, vmid = r.vmid, name = r.name.ifBlank { "${r.vmid}" },
            action = action, hour = h, minute = m, days = days,
        ))
        version++
    }
    toDelete?.let { a ->
        ConfirmDialog(tr("Supprimer cette action ?"), "%02d:%02d · %s · %s".format(a.hour, a.minute, ScheduleWorker.actionLabel(a.action), a.name),
            confirm = tr("Supprimer"), danger = true,
            onConfirm = { ScheduleStore.remove(ctx, a.id); version++ }, onDismiss = { toDelete = null })
    }
}

private fun dayName(d: Int) = when (d) { 1 -> "lun"; 2 -> "mar"; 3 -> "mer"; 4 -> "jeu"; 5 -> "ven"; 6 -> "sam"; else -> "dim" }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddScheduleDialog(guests: List<Resource>, onDismiss: () -> Unit, onAdd: (Resource, String, Int, Int, Set<Int>) -> Unit) {
    var guest by remember { mutableStateOf<Resource?>(null) }
    var q by remember { mutableStateOf("") }
    var action by remember { mutableStateOf("start") }
    var hh by remember { mutableStateOf("08") }
    var mm by remember { mutableStateOf("00") }
    var days by remember { mutableStateOf(setOf(1, 2, 3, 4, 5)) }
    val h = hh.toIntOrNull(); val m = mm.toIntOrNull()
    val valid = guest != null && h != null && h in 0..23 && m != null && m in 0..59 && days.isNotEmpty()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Planifier une action")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(tr("Invité"), style = MaterialTheme.typography.labelMedium)
                if (guest == null) {
                    OutlinedTextField(q, { q = it }, label = { Text(tr("Rechercher")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                        guests.filter { it.template.not() && (q.isBlank() || it.name.contains(q, true) || it.vmid.toString().contains(q)) }
                            .sortedBy { it.vmid }.take(80).forEach { r ->
                                Text("${r.vmid} · ${r.name} (${r.node})", Modifier.fillMaxWidth().clickable { guest = r }.padding(vertical = 8.dp))
                            }
                    }
                } else Text("${guest!!.vmid} · ${guest!!.name} — " + tr("changer"), Modifier.clickable { guest = null }, color = MaterialTheme.colorScheme.primary)
                Text(tr("Action"), style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("start", "shutdown", "reboot", "stop", "snapshot").forEach { a ->
                        FilterChip(selected = action == a, onClick = { action = a }, label = { Text(ScheduleWorker.actionLabel(a)) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    NumField(hh, { hh = it.take(2) }, tr("Heure"), Modifier.weight(1f))
                    Text(":")
                    NumField(mm, { mm = it.take(2) }, tr("Minute"), Modifier.weight(1f))
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    DAYS.forEach { (d, l) -> FilterChip(selected = d in days, onClick = { days = if (d in days) days - d else days + d }, label = { Text(tr(l)) }) }
                }
                Text(tr("Heure du téléphone."), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(enabled = valid, onClick = { onAdd(guest!!, action, h!!, m!!, days) }) { Text(tr("Planifier")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annuler")) } },
    )
}
