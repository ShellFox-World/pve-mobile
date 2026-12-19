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
            SectionCard(tr("À propos")) {
                TextButton(onClick = { about = true }) { Text(tr("Version, confidentialité, code source")) }
            }
        }
    }
}
