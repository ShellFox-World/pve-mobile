package fr.shellfox.pvemobile.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import fr.shellfox.pvemobile.api.PveClient
import fr.shellfox.pvemobile.data.AuthMode
import fr.shellfox.pvemobile.data.ServerConfig
import fr.shellfox.pvemobile.data.ServerStore
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerListScreen(onOpen: (String) -> Unit, onEdit: (String?) -> Unit, onSettings: () -> Unit) {
    var showAbout by remember { mutableStateOf(false) }
    if (showAbout) AboutDialog(onDismiss = { showAbout = false })
    val store = ServerStore.get(LocalContext.current)
    val servers by store.servers.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Serveurs Proxmox") },
                actions = {
                    IconButton(onClick = { showAbout = true }) { Icon(Icons.Outlined.Info, "À propos") }
                    IconButton(onClick = onSettings) { Icon(Icons.Default.Settings, "Réglages") }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { onEdit(null) }) { Icon(Icons.Default.Add, "Ajouter") }
        },
    ) { pad ->
        if (servers.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(pad).padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Default.Dns, null, Modifier.padding(8.dp))
                Text("Aucun serveur", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Ajoute un hôte Proxmox VE avec un token API (recommandé) ou un identifiant + mot de passe.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = { onEdit(null) }) { Text("Ajouter un serveur") }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { store.upsert(ServerConfig.demo()); onOpen(ServerConfig.DEMO_ID) }) {
                    Text("Essayer sans serveur (mode démo)")
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "Un faux cluster pour découvrir l'appli : rien n'est envoyé nulle part.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(contentPadding = PaddingValues(top = pad.calculateTopPadding() + 4.dp, bottom = 96.dp)) {
                items(servers, key = { it.id }) { s ->
                    ServerCard(s, onClick = { onOpen(s.id) }, onEdit = { onEdit(s.id) })
                }
                if (servers.none { it.demo }) item {
                    TextButton(
                        onClick = { store.upsert(ServerConfig.demo()); onOpen(ServerConfig.DEMO_ID) },
                        modifier = Modifier.padding(horizontal = 12.dp),
                    ) { Text("Ajouter le serveur de démo") }
                }
            }
        }
    }
}

@Composable
private fun ServerCard(server: ServerConfig, onClick: () -> Unit, onEdit: () -> Unit) {
    val summary = rememberLoader(server) { PveClient(server).resources() }
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            val res = summary.data
            val status = when {
                summary.error != null -> "error"
                res == null -> "unknown"
                res.filter { it.type == "node" }.all { it.isRunning } -> "online"
                else -> "paused"
            }
            if (summary.loading && res == null) CircularProgressIndicator(Modifier.width(12.dp).height(12.dp), strokeWidth = 2.dp)
            else StatusDot(status, 12)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(server.label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("${server.host}:${server.port}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val line = when {
                    summary.error != null -> summary.error?.message?.take(80) ?: "Erreur"
                    res != null -> {
                        val nodes = res.filter { it.type == "node" }
                        val guests = res.filter { (it.type == "qemu" || it.type == "lxc") && !it.template }
                        "${nodes.count { it.isRunning }}/${nodes.size} nœud(s) · ${guests.count { it.isRunning }}/${guests.size} invité(s) actifs"
                    }
                    else -> "Connexion…"
                }
                Text(line, style = MaterialTheme.typography.bodySmall)
            }
            IconButton(onClick = onEdit) { Icon(Icons.Default.Edit, "Modifier") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerEditScreen(serverId: String?, onBack: () -> Unit) {
    val store = ServerStore.get(LocalContext.current)
    val existing = remember(serverId) { serverId?.let { store.get(it) } }
    var s by remember { mutableStateOf(existing ?: ServerConfig()) }
    var testResult by remember { mutableStateOf<String?>(null) }
    var testError by remember { mutableStateOf<Throwable?>(null) }
    var testing by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun test() {
        testing = true; testResult = null; testError = null
        // Le pin éventuel vient d'être enregistré : on relit la version stockée.
        val current = store.get(s.id)?.let { s.copy(pinnedSha256 = it.pinnedSha256) } ?: s
        s = current
        PveClient.forget(current.id)
        scope.launch {
            try { testResult = "Connecté — Proxmox VE ${PveClient(current).version()}" }
            catch (e: Throwable) { testError = e }
            finally { testing = false }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (existing == null) "Nouveau serveur" else "Modifier ${existing.label}") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") } },
                actions = {
                    TextButton(
                        enabled = s.host.isNotBlank(),
                        onClick = { store.upsert(s.copy(pinnedSha256 = store.get(s.id)?.pinnedSha256 ?: s.pinnedSha256)); PveClient.forget(s.id); onBack() },
                    ) { Text("Enregistrer") }
                },
            )
        },
    ) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedTextField(s.name, { s = s.copy(name = it) }, label = { Text("Nom (ex. Box2)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    s.host, { s = s.copy(host = it.trim(), pinnedSha256 = null) },
                    label = { Text("Hôte / IP") }, singleLine = true, modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                OutlinedTextField(
                    s.port.toString(), { v -> v.toIntOrNull()?.let { s = s.copy(port = it) } },
                    label = { Text("Port") }, singleLine = true, modifier = Modifier.width(96.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }

            Text("Authentification", style = MaterialTheme.typography.titleSmall)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                AuthMode.entries.forEachIndexed { i, mode ->
                    SegmentedButton(
                        selected = s.authMode == mode,
                        onClick = { s = s.copy(authMode = mode) },
                        shape = SegmentedButtonDefaults.itemShape(i, AuthMode.entries.size),
                    ) { Text(if (mode == AuthMode.TOKEN) "Token API" else "Mot de passe") }
                }
            }
            OutlinedTextField(s.username, { s = s.copy(username = it.trim()) }, label = { Text("Utilisateur (user@realm)") }, singleLine = true, modifier = Modifier.fillMaxWidth())

            if (s.authMode == AuthMode.TOKEN) {
                OutlinedTextField(s.tokenId, { s = s.copy(tokenId = it.trim()) }, label = { Text("ID du token (après le !)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                PasswordField(s.tokenSecret, { s = s.copy(tokenSecret = it.trim()) }, "Secret du token (UUID)", Modifier.fillMaxWidth())
                PasswordField(s.password, { s = s.copy(password = it) }, "Mot de passe (optionnel, pour la console)", Modifier.fillMaxWidth())
                Text(
                    "La console web de PVE n'accepte pas les tokens : le mot de passe sert seulement à ouvrir la console. Laisse vide pour qu'il soit demandé à chaque fois.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                PasswordField(s.password, { s = s.copy(password = it) }, "Mot de passe", Modifier.fillMaxWidth())
                Text(
                    "Si la 2FA (TOTP) est activée, le code te sera demandé à la connexion. Les alertes en arrière-plan ne marchent qu'avec un token.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Alertes", style = MaterialTheme.typography.titleSmall)
                    Text("Nœud hors ligne, tâche ou sauvegarde en échec (toutes les 15 min)", style = MaterialTheme.typography.bodySmall)
                }
                Switch(s.alertsEnabled, { s = s.copy(alertsEnabled = it) })
            }

            s.pinnedSha256?.let {
                Text("Certificat épinglé : ${it.take(23)}…", style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { s = s.copy(pinnedSha256 = null); store.get(s.id)?.let { e -> store.upsert(e.copy(pinnedSha256 = null)) } }) {
                    Text("Oublier le certificat")
                }
            }

            OutlinedButton(onClick = { store.get(s.id) ?: store.upsert(s); test() }, enabled = s.host.isNotBlank() && !testing) {
                Text(if (testing) "Test en cours…" else "Tester la connexion")
            }
            testResult?.let { Text(it, color = Green) }
            testError?.let { ErrorPanel(it, s) { test() } }

            if (existing != null) {
                Spacer(Modifier.height(16.dp))
                TextButton(onClick = { confirmDelete = true }) { Text("Supprimer ce serveur", color = Red) }
            }
        }
    }

    if (confirmDelete) {
        ConfirmDialog(
            "Supprimer ${s.label} ?", "Les identifiants enregistrés seront effacés du téléphone.",
            confirm = "Supprimer", danger = true,
            onConfirm = { store.delete(s.id); PveClient.forget(s.id); onBack() },
            onDismiss = { confirmDelete = false },
        )
    }
}


@Composable
fun AboutDialog(onDismiss: () -> Unit) {
    val uri = LocalUriHandler.current
    val ctx = LocalContext.current
    val version = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: ""
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("PVE Mobile $version") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Client Android open source pour Proxmox VE, par ShellFox. Appli non officielle, sans lien avec Proxmox Server Solutions GmbH.")
                Text("Aucune donnée n'est envoyée au développeur : l'appli ne parle qu'à vos serveurs.", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = { uri.openUri("https://shellfox.fr/confidentialite-pve-mobile/") }) { Text("Politique de confidentialité") }
                TextButton(onClick = { uri.openUri("https://github.com/ShellFox-World/pve-mobile") }) { Text("Code source (GPL-3.0)") }
                TextButton(onClick = { uri.openUri("https://shellfox.fr") }) { Text("shellfox.fr") }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fermer") } },
    )
}
