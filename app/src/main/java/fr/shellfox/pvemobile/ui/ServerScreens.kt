package fr.shellfox.pvemobile.ui

import fr.shellfox.pvemobile.tr
import fr.shellfox.pvemobile.I18n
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
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.QrCodeScanner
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
fun ServerListScreen(onOpen: (String) -> Unit, onEdit: (String?) -> Unit, onSettings: () -> Unit, onQr: (String) -> Unit = {}, onSearch: () -> Unit = {}, onHealth: () -> Unit = {}) {
    var showAbout by remember { mutableStateOf(false) }
    if (showAbout) AboutDialog(onDismiss = { showAbout = false })
    val store = ServerStore.get(LocalContext.current)
    val servers by store.servers.collectAsState()
    val pendingQr by fr.shellfox.pvemobile.data.QrLink.pending.collectAsState()
    androidx.compose.runtime.LaunchedEffect(pendingQr) { if (pendingQr != null) onQr(pendingQr!!) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(tr("Serveurs Proxmox")) },
                actions = {
                    if (servers.size > 0) IconButton(onClick = onHealth) { Icon(Icons.Default.MonitorHeart, tr("Santé de l'infrastructure")) }
                    if (servers.size > 0) IconButton(onClick = onSearch) { Icon(Icons.Default.Search, tr("Rechercher partout")) }
                    IconButton(onClick = { showAbout = true }) { Icon(Icons.Outlined.Info, tr("À propos")) }
                    IconButton(onClick = onSettings) { Icon(Icons.Default.Settings, tr("Réglages")) }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { onEdit(null) }) { Icon(Icons.Default.Add, tr("Ajouter")) }
        },
    ) { pad ->
        if (servers.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(pad).padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Default.Dns, null, Modifier.padding(8.dp))
                Text(tr("Aucun serveur"), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    tr("Ajoute un hôte Proxmox VE avec un token API (recommandé) ou un identifiant + mot de passe."),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = { onEdit(null) }) { Text(tr("Ajouter un serveur")) }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { store.upsert(ServerConfig.demo()); onOpen(ServerConfig.DEMO_ID) }) {
                    Text(tr("Essayer sans serveur (mode démo)"))
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    tr("Un faux cluster pour découvrir l'appli : rien n'est envoyé nulle part."),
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
                    ) { Text(tr("Ajouter le serveur de démo")) }
                }
            }
        }
    }
}

@Composable
private fun ServerCard(server: ServerConfig, onClick: () -> Unit, onEdit: () -> Unit) {
    if (server.isPbs) { PbsServerCard(server, onClick, onEdit); return }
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
                    summary.error != null -> summary.error?.message?.take(80) ?: tr("Erreur")
                    res != null -> {
                        val nodes = res.filter { it.type == "node" }
                        val guests = res.filter { (it.type == "qemu" || it.type == "lxc") && !it.template }
                        tr("%d/%d nœud(s) · %d/%d invité(s) actifs", nodes.count { it.isRunning }, nodes.size, guests.count { it.isRunning }, guests.size)
                    }
                    else -> tr("Connexion…")
                }
                Text(line, style = MaterialTheme.typography.bodySmall)
            }
            IconButton(onClick = onEdit) { Icon(Icons.Default.Edit, tr("Modifier")) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerEditScreen(serverId: String?, onBack: () -> Unit, qr: String? = null) {
    val store = ServerStore.get(LocalContext.current)
    val existing = remember(serverId) { serverId?.let { store.get(it) } }
    var s by remember { mutableStateOf(existing ?: qr?.let { fr.shellfox.pvemobile.data.QrLink.parse(it) } ?: ServerConfig()) }
    var qrMessage by remember { mutableStateOf<String?>(if (qr != null && existing == null) tr("Rempli depuis le QR code : vérifie puis enregistre.") else null) }
    val scanner = androidx.activity.compose.rememberLauncherForActivityResult(com.journeyapps.barcodescanner.ScanContract()) { r ->
        val text = r.contents ?: return@rememberLauncherForActivityResult
        val parsed = fr.shellfox.pvemobile.data.QrLink.parse(text, s)
        if (parsed != null) { s = parsed; qrMessage = tr("Rempli depuis le QR code : vérifie puis enregistre.") }
        else qrMessage = tr("Ce QR code n'est pas un lien PVE Mobile (pvemobile://add?…).")
    }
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
            try { testResult = tr("Connecté — %s", (if (current.isPbs) "" else "Proxmox VE ") + PveClient(current).version()) }
            catch (e: Throwable) { testError = e }
            finally { testing = false }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (existing == null) tr("Nouveau serveur") else tr("Modifier %s", existing.label)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Retour")) } },
                actions = {
                    TextButton(
                        enabled = s.host.isNotBlank(),
                        onClick = { store.upsert(s.copy(pinnedSha256 = store.get(s.id)?.pinnedSha256 ?: s.pinnedSha256)); PveClient.forget(s.id); onBack() },
                    ) { Text(tr("Enregistrer")) }
                },
            )
        },
    ) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = {
                    scanner.launch(
                        com.journeyapps.barcodescanner.ScanOptions()
                            .setDesiredBarcodeFormats(com.journeyapps.barcodescanner.ScanOptions.QR_CODE)
                            .setPrompt(tr("Scanne le QR code affiché par pve-mobile-qr sur ton nœud"))
                            .setBeepEnabled(false).setOrientationLocked(false),
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Icon(Icons.Default.QrCodeScanner, null); Spacer(Modifier.width(8.dp)); Text(tr("Scanner un QR code")) }
            qrMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
            if (existing == null && qrMessage == null) Text(
                tr("Pour générer le QR code, lance sur le nœud :") + " bash <(curl -fsSL https://raw.githubusercontent.com/ShellFox-World/pve-mobile/main/tools/pve-mobile-qr.sh)",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(tr("Type de serveur"), style = MaterialTheme.typography.titleSmall)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf("pve" to "Proxmox VE", "pbs" to "Backup Server").forEachIndexed { i, (k, l) ->
                    SegmentedButton(
                        selected = s.kind == k,
                        onClick = {
                            val port = when { k == "pbs" && s.port == 8006 -> 8007; k == "pve" && s.port == 8007 -> 8006; else -> s.port }
                            s = s.copy(kind = k, port = port, pinnedSha256 = if (k != s.kind) null else s.pinnedSha256)
                        },
                        shape = SegmentedButtonDefaults.itemShape(i, 2),
                    ) { Text(l) }
                }
            }
            OutlinedTextField(s.name, { s = s.copy(name = it) }, label = { Text(tr("Nom (ex. Box2)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    s.host, { s = s.copy(host = it.trim(), pinnedSha256 = null) },
                    label = { Text(tr("Hôte / IP")) }, singleLine = true, modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                OutlinedTextField(
                    s.port.toString(), { v -> v.toIntOrNull()?.let { s = s.copy(port = it) } },
                    label = { Text("Port") }, singleLine = true, modifier = Modifier.width(96.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }

            Text(tr("Authentification"), style = MaterialTheme.typography.titleSmall)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                AuthMode.entries.forEachIndexed { i, mode ->
                    SegmentedButton(
                        selected = s.authMode == mode,
                        onClick = { s = s.copy(authMode = mode) },
                        shape = SegmentedButtonDefaults.itemShape(i, AuthMode.entries.size),
                    ) { Text(if (mode == AuthMode.TOKEN) tr("Token API") else tr("Mot de passe")) }
                }
            }
            OutlinedTextField(s.username, { s = s.copy(username = it.trim()) }, label = { Text(tr("Utilisateur (user@realm)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())

            if (s.authMode == AuthMode.TOKEN) {
                OutlinedTextField(s.tokenId, { s = s.copy(tokenId = it.trim()) }, label = { Text(tr("ID du token (après le !)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                PasswordField(s.tokenSecret, { s = s.copy(tokenSecret = it.trim()) }, tr("Secret du token (UUID)"), Modifier.fillMaxWidth())
                PasswordField(s.password, { s = s.copy(password = it) }, tr("Mot de passe (optionnel, pour la console)"), Modifier.fillMaxWidth())
                Text(
                    tr("La console web de PVE n'accepte pas les tokens : le mot de passe sert seulement à ouvrir la console. Laisse vide pour qu'il soit demandé à chaque fois."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                PasswordField(s.password, { s = s.copy(password = it) }, tr("Mot de passe"), Modifier.fillMaxWidth())
                Text(
                    tr("Si la 2FA (TOTP) est activée, le code te sera demandé à la connexion. Les alertes en arrière-plan ne marchent qu'avec un token."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(tr("Alertes"), style = MaterialTheme.typography.titleSmall)
                    Text(tr("Nœud hors ligne, tâche ou sauvegarde en échec (toutes les 15 min)"), style = MaterialTheme.typography.bodySmall)
                }
                Switch(s.alertsEnabled, { s = s.copy(alertsEnabled = it) })
            }

            s.pinnedSha256?.let {
                Text(tr("Certificat épinglé : %s…", it.take(23)), style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { s = s.copy(pinnedSha256 = null); store.get(s.id)?.let { e -> store.upsert(e.copy(pinnedSha256 = null)) } }) {
                    Text(tr("Oublier le certificat"))
                }
            }

            OutlinedButton(onClick = { store.get(s.id) ?: store.upsert(s); test() }, enabled = s.host.isNotBlank() && !testing) {
                Text(if (testing) tr("Test en cours…") else tr("Tester la connexion"))
            }
            testResult?.let { Text(it, color = Green) }
            testError?.let { ErrorPanel(it, s) { test() } }

            if (existing != null) {
                Spacer(Modifier.height(16.dp))
                TextButton(onClick = { confirmDelete = true }) { Text(tr("Supprimer ce serveur"), color = Red) }
            }
        }
    }

    if (confirmDelete) {
        ConfirmDialog(
            tr("Supprimer %s ?", s.label), tr("Les identifiants enregistrés seront effacés du téléphone."),
            confirm = tr("Supprimer"), danger = true,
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
                Text(tr("Client Android open source pour Proxmox VE, par ShellFox. Appli non officielle, sans lien avec Proxmox Server Solutions GmbH."))
                Text(tr("Aucune donnée n'est envoyée au développeur : l'appli ne parle qu'à vos serveurs."), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = { uri.openUri("https://shellfox.fr/confidentialite-pve-mobile/") }) { Text(tr("Politique de confidentialité")) }
                TextButton(onClick = { uri.openUri("https://github.com/ShellFox-World/pve-mobile") }) { Text(tr("Code source (GPL-3.0)")) }
                TextButton(onClick = { uri.openUri("https://shellfox.fr") }) { Text("shellfox.fr") }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Fermer")) } },
    )
}
