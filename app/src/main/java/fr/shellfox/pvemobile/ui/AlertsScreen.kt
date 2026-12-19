package fr.shellfox.pvemobile.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import fr.shellfox.pvemobile.api.PveClient
import fr.shellfox.pvemobile.api.str
import fr.shellfox.pvemobile.data.AppPrefs
import fr.shellfox.pvemobile.tr

/**
 * Alertes instantanées : Proxmox (8.3+) pousse ses notifications vers un sujet ntfy,
 * l'appli ntfy les affiche aussitôt, même appli fermée. Pas de serveur à nous, pas de Firebase.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AlertsScreen(serverId: String, onBack: () -> Unit) {
    val server = rememberServer(serverId) ?: return
    val client = remember(server) { PveClient(server) }
    val ctx = LocalContext.current
    val prefs = remember { AppPrefs.get(ctx) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val state = rememberLoader(server) { Pair(client.ntfyTarget(), client.ntfyMatcher()) }

    var ntfyServer by remember { mutableStateOf(prefs.ntfyServer(serverId)) }
    var topic by remember { mutableStateOf(prefs.ntfyTopic(serverId)) }
    var level by remember { mutableStateOf("warning") }
    var confirmRemove by remember { mutableStateOf(false) }
    // Reprend la sévérité déjà configurée côté Proxmox.
    state.data?.second?.let { m ->
        val sev = m["match-severity"]?.toString().orEmpty()
        remember(sev) { level = when { "info" in sev -> "info"; "warning" in sev -> "warning"; sev.isNotEmpty() -> "error"; else -> level } }
    }
    val configured = state.data?.first != null
    val serverOk = Regex("https?://[^\\s/]+(/.*)?").matches(ntfyServer.trim())
    val topicOk = Regex("[A-Za-z0-9_-]{8,64}").matches(topic)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(tr("Alertes · %s", server.label)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Retour")) } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.error?.let { ErrorPanel(it, server) { state.refresh() } }

            SectionCard(tr("Comment ça marche")) {
                Text(
                    tr("Proxmox envoie lui-même ses alertes (sauvegarde ratée, réplication en échec, disque, mises à jour…) vers un sujet ntfy. L'appli gratuite ntfy les affiche tout de suite, même téléphone en veille. PVE Mobile configure tout ça sur ton serveur en un clic."),
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    if (configured) tr("✔ Configuré sur ce serveur") else tr("Pas encore configuré sur ce serveur"),
                    color = if (configured) Green else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }

            SectionCard(tr("Réglages")) {
                OutlinedTextField(ntfyServer, { ntfyServer = it.trim() }, label = { Text(tr("Serveur ntfy")) }, isError = !serverOk, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(topic, { topic = it.trim() }, label = { Text(tr("Sujet (gardé secret)")) }, isError = !topicOk, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text(
                    tr("Sur ntfy.sh, quiconque connaît le sujet peut lire les alertes : garde le nom aléatoire, ou utilise ton propre serveur ntfy."),
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(tr("Recevoir"), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("error" to tr("Erreurs"), "warning" to tr("Erreurs + avertissements"), "info" to tr("Tout")).forEach { (k, l) ->
                        FilterChip(selected = level == k, onClick = { level = k }, label = { Text(l) })
                    }
                }
            }

            Button(
                enabled = serverOk && topicOk && !state.loading,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    prefs.setNtfyServer(serverId, ntfyServer); prefs.setNtfyTopic(serverId, topic)
                    val sev = when (level) { "error" -> listOf("error"); "warning" -> listOf("warning", "error"); else -> listOf("info", "notice", "warning", "error", "unknown") }
                    scope.runAction(snackbar, tr("Alertes configurées sur Proxmox"), onDone = { state.refresh() }) {
                        try { client.setupNtfy(ntfyServer, topic, sev) } catch (e: fr.shellfox.pvemobile.api.PveApiException) {
                            throw if (e.code == 403) Exception(tr("Droits insuffisants : il faut Mapping.Modify sur /mapping/notifications (root@pam, ou un jeton sans séparation des privilèges)."))
                            else if (e.code == 501 || e.message.orEmpty().contains("webhook", true)) Exception(tr("Ce serveur ne gère pas les cibles webhook : il faut Proxmox VE 8.3 ou plus récent."))
                            else e
                        }
                    }
                },
            ) { Text(if (configured) tr("Mettre à jour sur Proxmox") else tr("Configurer sur Proxmox")) }

            OutlinedButton(
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    val host = Uri.parse(ntfyServer).host ?: "ntfy.sh"
                    val i = Intent(Intent.ACTION_VIEW, Uri.parse("ntfy://$host/$topic"))
                    try { ctx.startActivity(i) } catch (_: ActivityNotFoundException) {
                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=io.heckel.ntfy")))
                    }
                },
            ) { Text(tr("S'abonner dans l'appli ntfy")) }

            if (configured) {
                OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { scope.runAction(snackbar, tr("Notification de test envoyée")) { client.testNtfy() } },
                ) { Text(tr("Envoyer une alerte de test")) }
                TextButton(onClick = { confirmRemove = true }) { Text(tr("Retirer les alertes de ce serveur"), color = Red) }
                state.data?.first?.str("url")?.let { Text(tr("Cible : %s → %s", PveClient.NTFY_TARGET, it), style = MaterialTheme.typography.bodySmall) }
            }
        }
    }

    if (confirmRemove) {
        ConfirmDialog(
            title = tr("Retirer les alertes ?"),
            text = tr("La cible et la règle créées par PVE Mobile seront supprimées de Proxmox. Tes autres notifications ne bougent pas."),
            confirm = tr("Retirer"), danger = true,
            onConfirm = { scope.runAction(snackbar, tr("Alertes retirées"), onDone = { state.refresh() }) { client.removeNtfy() } },
            onDismiss = { confirmRemove = false },
        )
    }
}
