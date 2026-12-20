package fr.shellfox.pvemobile.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Key
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import fr.shellfox.pvemobile.api.PveClient
import fr.shellfox.pvemobile.api.acl
import fr.shellfox.pvemobile.api.createToken
import fr.shellfox.pvemobile.api.deleteToken
import fr.shellfox.pvemobile.api.int
import fr.shellfox.pvemobile.api.lng
import fr.shellfox.pvemobile.api.objects
import fr.shellfox.pvemobile.api.roles
import fr.shellfox.pvemobile.api.setAcl
import fr.shellfox.pvemobile.api.setUserEnabled
import fr.shellfox.pvemobile.api.str
import fr.shellfox.pvemobile.api.users
import fr.shellfox.pvemobile.data.ServerConfig
import fr.shellfox.pvemobile.tr
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonObject

/** Utilisateurs, jetons API et permissions (ACL) du datacenter. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UsersScreen(serverId: String, onBack: () -> Unit) {
    val server = rememberServer(serverId) ?: return
    val client = remember(server) { PveClient(server) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(0) }
    val state = rememberLoader(server, "users") {
        coroutineScope {
            val u = async { client.users() }
            val a = async { client.acl() }
            val r = async { runCatching { client.roles() }.getOrDefault(listOf("Administrator", "PVEAdmin", "PVEAuditor", "PVEVMUser", "PVEVMAdmin")) }
            Triple(u.await(), a.await(), r.await())
        }
    }
    var newToken by remember { mutableStateOf(false) }
    var newAcl by remember { mutableStateOf(false) }
    var secret by remember { mutableStateOf<Triple<String, String, String>?>(null) } // user, tokenid, secret
    var confirm by remember { mutableStateOf<Pair<String, suspend () -> Unit>?>(null) }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text(tr("Utilisateurs et droits")) },
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Retour")) } },
                )
                TabRow(selectedTabIndex = tab) {
                    Tab(tab == 0, { tab = 0 }, text = { Text(tr("Utilisateurs et jetons")) })
                    Tab(tab == 1, { tab = 1 }, text = { Text(tr("Permissions")) })
                }
            }
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { if (tab == 0) newToken = true else newAcl = true }) {
                Icon(if (tab == 0) Icons.Default.Key else Icons.Default.Add, if (tab == 0) tr("Nouveau jeton") else tr("Nouvelle permission"))
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.error?.let { ErrorPanel(it, server) { state.refresh() }; return@Column }
            val (users, acl, _) = state.data ?: return@Column
            LazyColumn(Modifier.fillMaxSize()) {
                if (tab == 0) {
                    items(users, key = { it.str("userid") ?: "" }) { u ->
                        val uid = u.str("userid") ?: return@items
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(uid, style = MaterialTheme.typography.bodyLarge)
                                    val det = listOfNotNull(
                                        listOfNotNull(u.str("firstname"), u.str("lastname")).joinToString(" ").ifBlank { null },
                                        u.str("email"), u.lng("expire").takeIf { it > 0 }?.let { tr("expire %s", date(it)) },
                                    ).joinToString(" · ")
                                    if (det.isNotEmpty()) Text(det, style = MaterialTheme.typography.bodySmall)
                                }
                                // root@pam ne se désactive pas depuis le téléphone : trop facile de se couper l'accès.
                                Switch(u.int("enable") != 0, { v ->
                                    scope.runAction(snackbar, if (v) tr("Compte activé") else tr("Compte désactivé"), onDone = { state.refresh() }) { client.setUserEnabled(uid, v) }
                                }, enabled = uid != "root@pam" && uid != server.username)
                            }
                            u["tokens"].objects().forEach { t ->
                                val tid = t.str("tokenid") ?: return@forEach
                                Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Key, null, Modifier.size(16.dp))
                                    Column(Modifier.weight(1f).padding(start = 8.dp)) {
                                        Text("$uid!$tid", style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace)
                                        Text(listOfNotNull(
                                            if (t.int("privsep") == 1) tr("droits séparés") else tr("mêmes droits que l'utilisateur"),
                                            t.lng("expire").takeIf { it > 0 }?.let { tr("expire %s", date(it)) }, t.str("comment"),
                                        ).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                                    }
                                    val isMine = uid == server.username && tid == server.tokenId
                                    IconButton(enabled = !isMine, onClick = {
                                        confirm = tr("Supprimer le jeton %s ? Ce qui l'utilise perdra l'accès immédiatement.", "$uid!$tid") to suspend { client.deleteToken(uid, tid) }
                                    }) { Icon(Icons.Default.Delete, tr("Supprimer"), tint = if (isMine) MaterialTheme.colorScheme.outline else Red) }
                                }
                            }
                        }
                        HorizontalDivider()
                    }
                } else {
                    items(acl, key = { "${it.str("path")}|${it.str("type")}|${it.str("ugid")}|${it.str("roleid")}" }) { a ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("${a.str("path")} → ${a.str("roleid")}", style = MaterialTheme.typography.bodyLarge)
                                Text("${aclType(a.str("type"))} ${a.str("ugid")}" + if (a.int("propagate") == 1) tr(" · hérité par les sous-chemins") else "", style = MaterialTheme.typography.bodySmall)
                            }
                            IconButton(onClick = {
                                val kind = when (a.str("type")) { "token" -> "tokens"; "group" -> "groups"; else -> "users" }
                                confirm = tr("Retirer %s de %s sur %s ?", a.str("roleid") ?: "", a.str("ugid") ?: "", a.str("path") ?: "") to suspend {
                                    client.setAcl(a.str("path")!!, a.str("roleid")!!, kind, a.str("ugid")!!, a.int("propagate") == 1, remove = true)
                                }
                            }) { Icon(Icons.Default.Delete, tr("Retirer"), tint = Red) }
                        }
                        HorizontalDivider()
                    }
                }
                item { Spacer(Modifier.height(88.dp)) }
            }
        }
    }

    if (newToken) state.data?.let { (users, _, _) ->
        NewTokenDialog(users.mapNotNull { it.str("userid") }, server.username, onDismiss = { newToken = false }) { uid, tid, privsep, readonly, comment ->
            newToken = false
            scope.runAction(snackbar, tr("Jeton créé"), onDone = { state.refresh() }) {
                val s = client.createToken(uid, tid, privsep, comment)
                if (readonly) client.setAcl("/", "PVEAuditor", "tokens", "$uid!$tid")
                secret = Triple(uid, tid, s)
            }
        }
    }
    if (newAcl) state.data?.let { (users, _, roles) ->
        val ids = users.flatMap { u -> listOf(u.str("userid")!!) + u["tokens"].objects().mapNotNull { t -> t.str("tokenid")?.let { "${u.str("userid")}!$it" } } }
        NewAclDialog(ids, roles, onDismiss = { newAcl = false }) { path, role, ugid, propagate ->
            newAcl = false
            scope.runAction(snackbar, tr("Permission ajoutée"), onDone = { state.refresh() }) {
                client.setAcl(path, role, if ('!' in ugid) "tokens" else "users", ugid, propagate)
            }
        }
    }
    secret?.let { (uid, tid, s) -> SecretDialog(server, uid, tid, s) { secret = null } }
    confirm?.let { (text, job) ->
        ConfirmDialog(tr("Confirmer"), text, confirm = tr("Confirmer"), danger = true,
            onConfirm = { scope.runAction(snackbar, tr("Fait"), onDone = { state.refresh() }) { job() } }, onDismiss = { confirm = null })
    }
}

private fun aclType(t: String?) = when (t) { "token" -> tr("Jeton"); "group" -> tr("Groupe"); else -> tr("Utilisateur") }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NewTokenDialog(users: List<String>, me: String, onDismiss: () -> Unit, onCreate: (String, String, Boolean, Boolean, String) -> Unit) {
    var uid by remember { mutableStateOf(if (me in users) me else users.firstOrNull().orEmpty()) }
    var tid by remember { mutableStateOf("mobile") }
    var readonly by remember { mutableStateOf(true) }
    var privsep by remember { mutableStateOf(true) }
    var comment by remember { mutableStateOf("PVE Mobile") }
    val ok = uid.isNotEmpty() && Regex("[A-Za-z][A-Za-z0-9._-]{1,63}").matches(tid)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Nouveau jeton API")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(tr("Utilisateur"), style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { users.forEach { u -> FilterChip(selected = uid == u, onClick = { uid = u }, label = { Text(u) }) } }
                OutlinedTextField(tid, { tid = it.trim() }, label = { Text(tr("Nom du jeton")) }, isError = !ok, singleLine = true)
                OutlinedTextField(comment, { comment = it }, label = { Text(tr("Commentaire")) }, singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(readonly, { readonly = it; if (it) privsep = true }); Text(tr("Lecture seule (rôle PVEAuditor sur tout le datacenter)"))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(privsep, { privsep = it }, enabled = !readonly); Text(tr("Séparer les droits (le jeton n'a que ceux qu'on lui donne)"))
                }
                if (!privsep) Text(tr("Sans séparation, le jeton a tous les droits de %s.", uid), color = Orange, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(enabled = ok, onClick = { onCreate(uid, tid, privsep, readonly, comment) }) { Text(tr("Créer")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annuler")) } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NewAclDialog(ids: List<String>, roles: List<String>, onDismiss: () -> Unit, onAdd: (String, String, String, Boolean) -> Unit) {
    var path by remember { mutableStateOf("/") }
    var role by remember { mutableStateOf("PVEAuditor") }
    var ugid by remember { mutableStateOf("") }
    var propagate by remember { mutableStateOf(true) }
    val ok = path.startsWith("/") && ugid.isNotEmpty() && role.isNotEmpty()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Nouvelle permission")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(path, { path = it.trim() }, label = { Text(tr("Chemin (/, /vms/100, /nodes/pve1, /storage/local…)")) }, singleLine = true)
                Text(tr("Rôle"), style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { roles.forEach { r -> FilterChip(selected = role == r, onClick = { role = r }, label = { Text(r) }) } }
                Text(tr("Pour"), style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { ids.forEach { u -> FilterChip(selected = ugid == u, onClick = { ugid = u }, label = { Text(u) }) } }
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(propagate, { propagate = it }); Text(tr("Appliquer aussi aux sous-chemins")) }
            }
        },
        confirmButton = { TextButton(enabled = ok, onClick = { onAdd(path, role, ugid, propagate) }) { Text(tr("Ajouter")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annuler")) } },
    )
}

/** Secret affiché une seule fois, avec un QR code « pvemobile://add » pour ajouter ce serveur sur un autre téléphone. */
@Composable
private fun SecretDialog(server: ServerConfig, uid: String, tid: String, secret: String, onDismiss: () -> Unit) {
    val clip = LocalClipboardManager.current
    val link = remember {
        android.net.Uri.Builder().scheme("pvemobile").authority("add")
            .appendQueryParameter("name", server.label).appendQueryParameter("host", server.host).appendQueryParameter("port", "${server.port}")
            .appendQueryParameter("user", uid).appendQueryParameter("tokenid", tid).appendQueryParameter("secret", secret)
            .apply { server.pinnedSha256?.let { appendQueryParameter("fp", it) } }.build().toString()
    }
    val qr: Bitmap? = remember { runCatching { com.journeyapps.barcodescanner.BarcodeEncoder().encodeBitmap(link, com.google.zxing.BarcodeFormat.QR_CODE, 640, 640) }.getOrNull() }
    AlertDialog(
        onDismissRequest = {},
        title = { Text(tr("Jeton créé")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(tr("Proxmox n'affichera plus jamais ce secret : copie-le ou scanne le QR code maintenant."), color = Orange, style = MaterialTheme.typography.bodySmall)
                SelectionContainer { Text("$uid!$tid\n$secret", fontFamily = FontFamily.Monospace) }
                qr?.let { Image(it.asImageBitmap(), tr("QR code d'ajout du serveur"), Modifier.size(240.dp)) }
                Text(tr("Le QR code contient le secret : ne le montre qu'au téléphone à configurer."), style = MaterialTheme.typography.bodySmall)
                Row {
                    TextButton(onClick = { clip.setText(AnnotatedString(secret)) }) { Text(tr("Copier le secret")) }
                    TextButton(onClick = { clip.setText(AnnotatedString(link)) }) { Text(tr("Copier le lien")) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("J'ai noté le secret")) } },
    )
}
