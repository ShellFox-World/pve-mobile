package fr.shellfox.pvemobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.shellfox.pvemobile.api.PveClient
import fr.shellfox.pvemobile.api.int
import fr.shellfox.pvemobile.api.lng
import fr.shellfox.pvemobile.api.obj
import fr.shellfox.pvemobile.api.pbsDeleteSnapshot
import fr.shellfox.pvemobile.api.pbsPrune
import fr.shellfox.pvemobile.api.pbsSetNotes
import fr.shellfox.pvemobile.api.pbsSetProtected
import fr.shellfox.pvemobile.api.pbsSnapshots
import fr.shellfox.pvemobile.api.pbsVerifyGroup
import fr.shellfox.pvemobile.api.str
import fr.shellfox.pvemobile.tr
import kotlinx.serialization.json.JsonObject
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive

/** Sauvegardes d'un groupe PBS (vm/100, ct/101, host/x) : protéger, annoter, supprimer, vérifier, élaguer. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PbsGroupScreen(serverId: String, store: String, type: String, id: String, onBack: () -> Unit) {
    val server = rememberServer(serverId) ?: return
    val client = remember(server) { PveClient(server) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val state = rememberLoader(server, store, type, id) { client.pbsSnapshots(store, type, id) }
    var notesOf by remember { mutableStateOf<JsonObject?>(null) }
    var deleteOf by remember { mutableStateOf<JsonObject?>(null) }
    var prune by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("$store · $type/$id") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Retour")) } },
                actions = {
                    IconButton(onClick = { scope.runAction(snackbar, tr("Vérification du groupe lancée")) { client.pbsVerifyGroup(store, type, id) } }) { Icon(Icons.Default.VerifiedUser, tr("Vérifier le groupe")) }
                    IconButton(onClick = { prune = true }) { Icon(Icons.Default.ContentCut, tr("Élaguer")) }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.error?.let { ErrorPanel(it, server) { state.refresh() }; return@Column }
            val snaps = state.data ?: return@Column
            LazyColumn(Modifier.fillMaxSize()) {
                item { SectionCard(tr("Sauvegardes (%d)", snaps.size)) { if (snaps.isEmpty()) Text(tr("Aucune")) } }
                items(snaps, key = { it.lng("backup-time") }) { s ->
                    val prot = s["protected"]?.let { (it as? JsonPrimitive)?.content } in setOf("true", "1")
                    val verif = s.obj("verification")?.str("state")
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(date(s.lng("backup-time")) + " · " + bytes(s.lng("size")), style = MaterialTheme.typography.bodyLarge)
                            Text(
                                listOfNotNull(
                                    when (verif) { "ok" -> tr("vérifiée ✔"); "failed" -> tr("vérification ÉCHOUÉE"); null -> tr("jamais vérifiée"); else -> verif },
                                    if (prot) tr("protégée") else null, s.str("comment"),
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall, color = if (verif == "failed") Red else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        val t = s.lng("backup-time")
                        IconButton(onClick = {
                            scope.runAction(snackbar, if (prot) tr("Protection retirée") else tr("Sauvegarde protégée"), onDone = { state.refresh() }) { client.pbsSetProtected(store, type, id, t, !prot) }
                        }) { Icon(if (prot) Icons.Default.Lock else Icons.Default.LockOpen, if (prot) tr("Retirer la protection") else tr("Protéger")) }
                        IconButton(onClick = { notesOf = s }) { Icon(Icons.Default.Edit, tr("Notes")) }
                        IconButton(enabled = !prot, onClick = { deleteOf = s }) { Icon(Icons.Default.Delete, tr("Supprimer"), tint = if (prot) MaterialTheme.colorScheme.outline else Red) }
                    }
                    HorizontalDivider()
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }

    notesOf?.let { s ->
        var txt by remember(s) { mutableStateOf(s.str("comment").orEmpty()) }
        AlertDialog(
            onDismissRequest = { notesOf = null },
            title = { Text(tr("Notes de la sauvegarde")) },
            text = { OutlinedTextField(txt, { txt = it }, minLines = 3, label = { Text(tr("Notes")) }) },
            confirmButton = { TextButton(onClick = {
                notesOf = null
                scope.runAction(snackbar, tr("Notes enregistrées"), onDone = { state.refresh() }) { client.pbsSetNotes(store, type, id, s.lng("backup-time"), txt) }
            }) { Text(tr("Enregistrer")) } },
            dismissButton = { TextButton(onClick = { notesOf = null }) { Text(tr("Annuler")) } },
        )
    }
    deleteOf?.let { s ->
        ConfirmDialog(tr("Supprimer cette sauvegarde ?"), tr("%s du %s. L'espace sera libéré au prochain GC.", "$type/$id", date(s.lng("backup-time"))),
            confirm = tr("Supprimer"), danger = true,
            onConfirm = { scope.runAction(snackbar, tr("Sauvegarde supprimée"), onDone = { state.refresh() }) { client.pbsDeleteSnapshot(store, type, id, s.lng("backup-time")) } },
            onDismiss = { deleteOf = null })
    }
    if (prune) PruneDialog(client, store, type, id, onDismiss = { prune = false }) { keep ->
        prune = false
        scope.runAction(snackbar, tr("Élagage effectué"), onDone = { state.refresh() }) { client.pbsPrune(store, type, id, keep, dryRun = false) }
    }
}

@Composable
private fun PruneDialog(client: PveClient, store: String, type: String, id: String, onDismiss: () -> Unit, onRun: (Map<String, Int>) -> Unit) {
    val keys = listOf("keep-last" to tr("Dernières"), "keep-daily" to tr("Jours"), "keep-weekly" to tr("Semaines"), "keep-monthly" to tr("Mois"), "keep-yearly" to tr("Années"))
    val values = remember { mutableStateOf(mapOf("keep-last" to "3", "keep-daily" to "7", "keep-weekly" to "4", "keep-monthly" to "6", "keep-yearly" to "1")) }
    var preview by remember { mutableStateOf<List<JsonObject>?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val keep = values.value.mapValues { it.value.toIntOrNull() ?: 0 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Élaguer %s/%s", type, id)) },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(tr("Garder :"), style = MaterialTheme.typography.labelLarge)
                keys.chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { (k, l) -> NumField(values.value[k].orEmpty(), { v -> values.value = values.value + (k to v); preview = null }, l, Modifier.weight(1f)) }
                    }
                }
                TextButton(onClick = {
                    scope.launchCatching({ err = it }) { preview = client.pbsPrune(store, type, id, keep, dryRun = true); err = null }
                }) { Text(tr("Simuler")) }
                err?.let { Text(it, color = Red, style = MaterialTheme.typography.bodySmall) }
                preview?.let { p ->
                    val drop = p.filter { it.int("keep") == 0 && it["keep"]?.let { k -> (k as? JsonPrimitive)?.content } !in setOf("true", "1") }
                    Text(tr("%d gardées, %d supprimées", p.size - drop.size, drop.size), style = MaterialTheme.typography.titleSmall, color = if (drop.isEmpty()) Green else Orange)
                    drop.forEach { Text("✖ " + date(it.lng("backup-time")), style = MaterialTheme.typography.bodySmall, color = Red) }
                }
                Text(tr("Les sauvegardes protégées ne sont jamais supprimées. L'espace est libéré au prochain GC."), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(enabled = preview != null, onClick = { onRun(keep) }) { Text(tr("Élaguer"), color = Red) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annuler")) } },
    )
}

private fun kotlinx.coroutines.CoroutineScope.launchCatching(onError: (String) -> Unit, block: suspend () -> Unit) =
    launch { runCatching { block() }.onFailure { onError(it.message ?: it.javaClass.simpleName) } }
