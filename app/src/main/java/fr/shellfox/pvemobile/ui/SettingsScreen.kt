package fr.shellfox.pvemobile.ui

import fr.shellfox.pvemobile.tr
import fr.shellfox.pvemobile.I18n
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import fr.shellfox.pvemobile.data.AppPrefs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = AppPrefs.get(ctx)
    val theme by prefs.theme.collectAsState()
    val lock by prefs.lock.collectAsState()
    var lockMsg by remember { mutableStateOf<String?>(null) }
    var about by remember { mutableStateOf(false) }
    if (about) AboutDialog(onDismiss = { about = false })
    val activity = ctx as FragmentActivity

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(tr("Réglages")) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Retour")) } },
            )
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState())) {
            SectionCard(tr("Apparence")) {
                AppPrefs.Theme.entries.forEach { t ->
                    Row(Modifier.fillMaxWidth().clickable { prefs.setTheme(t) }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = theme == t, onClick = { prefs.setTheme(t) })
                        Text(tr(t.label))
                    }
                }
            }
            SectionCard(tr("Langue")) {
                val lang by prefs.language.collectAsState()
                listOf("auto" to tr("Automatique (langue du téléphone)"), "fr" to "Français", "en" to "English").forEach { (k, l) ->
                    Row(Modifier.fillMaxWidth().clickable { prefs.setLanguage(k) }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = lang == k, onClick = { prefs.setLanguage(k) })
                        Text(l)
                    }
                }
            }
            SectionCard(tr("Sécurité")) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("Verrouiller l'appli"), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            tr("Empreinte, visage ou code du téléphone à l'ouverture et après 1 min en arrière-plan."),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(checked = lock, onCheckedChange = { on ->
                        if (!canUseLock(activity)) { lockMsg = tr("Aucun verrouillage d'écran n'est configuré sur ce téléphone."); return@Switch }
                        // on confirme l'identité avant d'activer ou de désactiver
                        askBiometric(activity, if (on) tr("Activer le verrouillage") else tr("Désactiver le verrouillage"),
                            onOk = { prefs.setLock(on); lockMsg = null }, onFail = { lockMsg = it })
                    })
                }
                lockMsg?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
            BackupSection()
            SectionCard(tr("À propos")) {
                TextButton(onClick = { about = true }) { Text(tr("Version, confidentialité, code source")) }
            }
        }
    }
}


/** Export / import chiffré des serveurs, favoris et actions planifiées. */
@Composable
private fun BackupSection() {
    val ctx = LocalContext.current
    var exportPw by remember { mutableStateOf<String?>(null) }   // mot de passe choisi, en attente du fichier
    var askExport by remember { mutableStateOf(false) }
    var importBytes by remember { mutableStateOf<ByteArray?>(null) }
    var preview by remember { mutableStateOf<fr.shellfox.pvemobile.data.AppBackup.Payload?>(null) }
    var msg by remember { mutableStateOf<String?>(null) }
    val create = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val pw = exportPw; exportPw = null
        if (uri == null || pw == null) return@rememberLauncherForActivityResult
        msg = runCatching {
            ctx.contentResolver.openOutputStream(uri)!!.use { it.write(fr.shellfox.pvemobile.data.AppBackup.export(ctx, pw)) }
            tr("Sauvegarde enregistrée. Garde le mot de passe : sans lui, le fichier est illisible.")
        }.getOrElse { tr("Échec : %s", it.message ?: "") }
    }
    val open = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importBytes = runCatching { ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() } }.getOrNull()
    }
    SectionCard(tr("Sauvegarde de l'appli")) {
        Text(tr("Un fichier chiffré avec tes serveurs (jetons compris), favoris et actions planifiées, pour changer de téléphone."), style = MaterialTheme.typography.bodySmall)
        androidx.compose.foundation.layout.Row {
            TextButton(onClick = { askExport = true }) { Text(tr("Exporter")) }
            TextButton(onClick = { open.launch(arrayOf("*/*")) }) { Text(tr("Importer")) }
        }
        msg?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
    if (askExport) PasswordAsk(tr("Mot de passe de la sauvegarde"), confirm = true, onDismiss = { askExport = false }) { pw ->
        askExport = false; exportPw = pw
        create.launch("pve-mobile-" + java.time.LocalDate.now() + ".pvemobile")
    }
    importBytes?.let { bytes ->
        if (preview == null) PasswordAsk(tr("Mot de passe de la sauvegarde"), confirm = false, onDismiss = { importBytes = null }) { pw ->
            runCatching { fr.shellfox.pvemobile.data.AppBackup.decrypt(bytes, pw) }
                .onSuccess { preview = it }.onFailure { msg = it.message; importBytes = null }
        }
    }
    preview?.let { p ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { preview = null; importBytes = null },
            title = { Text(tr("Importer cette sauvegarde ?")) },
            text = { Text(tr("%d serveur(s) : %s\n%d favori(s), %d action(s) planifiée(s).\nLes serveurs existants avec le même identifiant seront mis à jour, rien n'est supprimé.",
                p.servers.size, p.servers.joinToString(", ") { it.label }, p.favorites.size, p.schedules.size)) },
            confirmButton = { TextButton(onClick = {
                fr.shellfox.pvemobile.data.AppBackup.apply(ctx, p)
                msg = tr("Import terminé : %d serveur(s).", p.servers.size); preview = null; importBytes = null
            }) { Text(tr("Importer")) } },
            dismissButton = { TextButton(onClick = { preview = null; importBytes = null }) { Text(tr("Annuler")) } },
        )
    }
}

@Composable
private fun PasswordAsk(title: String, confirm: Boolean, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    val ok = a.length >= 8 && (!confirm || a == b)
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                PasswordField(a, { a = it }, tr("Mot de passe (8 caractères min.)"))
                if (confirm) { PasswordField(b, { b = it }, tr("Confirmer")); if (b.isNotEmpty() && a != b) Text(tr("Les mots de passe diffèrent"), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(enabled = ok, onClick = { onOk(a) }) { Text(tr("Valider")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annuler")) } },
    )
}
