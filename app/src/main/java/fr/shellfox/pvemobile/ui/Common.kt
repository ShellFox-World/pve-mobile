package fr.shellfox.pvemobile.ui

import fr.shellfox.pvemobile.tr
import fr.shellfox.pvemobile.I18n
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import fr.shellfox.pvemobile.api.PasswordRequiredException
import fr.shellfox.pvemobile.api.PveClient
import fr.shellfox.pvemobile.api.TfaRequiredException
import fr.shellfox.pvemobile.api.findUntrustedCert
import fr.shellfox.pvemobile.data.ServerConfig
import fr.shellfox.pvemobile.data.ServerStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

val Green = Color(0xFF2ECC71)
val Orange = Color(0xFFE57000)
val Red = Color(0xFFE74C3C)
val Grey = Color(0xFF8A8F98)

// ---------- Formatage ----------

fun bytes(b: Long): String {
    if (b <= 0) return "0 o"
    val u = if (I18n.english) listOf("B", "KB", "MB", "GB", "TB", "PB") else listOf("o", "Ko", "Mo", "Go", "To", "Po")
    var v = b.toDouble(); var i = 0
    while (v >= 1024 && i < u.lastIndex) { v /= 1024; i++ }
    return if (i == 0) "$b ${u[0]}" else String.format(Locale.FRANCE, "%.1f %s", v, u[i])
}

fun uptime(s: Long): String {
    if (s <= 0) return "—"
    val d = s / 86400; val h = (s % 86400) / 3600; val m = (s % 3600) / 60
    return when { d > 0 -> tr("%d j %d h", d, h); h > 0 -> "${h} h ${m} min"; else -> "${m} min" }
}

fun date(epoch: Long): String =
    if (epoch <= 0) "—" else SimpleDateFormat("dd/MM/yy HH:mm", Locale.FRANCE).format(Date(epoch * 1000))

fun pct(v: Double) = String.format(Locale.FRANCE, "%.0f %%", v * 100)

fun statusColor(status: String) = when (status) {
    "running", "online", "available", "OK" -> Green
    "paused", "suspended" -> Orange
    "stopped" -> Grey
    else -> Red
}

// ---------- Chargement asynchrone ----------

class LoaderState<T>(private val scope: CoroutineScope, private val block: suspend () -> T) {
    var data by mutableStateOf<T?>(null)
    var error by mutableStateOf<Throwable?>(null)
    var loading by mutableStateOf(false)
    private var job: Job? = null

    fun refresh() {
        job?.cancel()
        val j = scope.launch(start = CoroutineStart.LAZY) {
            loading = true
            try {
                data = block(); error = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                error = e
            } finally {
                if (job === coroutineContext[Job]) loading = false
            }
        }
        job = j
        j.start()
    }
}

@Composable
fun <T> rememberLoader(vararg keys: Any?, block: suspend () -> T): LoaderState<T> {
    val scope = rememberCoroutineScope()
    val current by rememberUpdatedState(block)
    val state = remember(*keys) { LoaderState(scope) { current() } }
    LaunchedEffect(state) { state.refresh() }
    return state
}

/** Lance une action API et affiche le résultat dans la snackbar. */
fun CoroutineScope.runAction(
    snackbar: SnackbarHostState,
    okMessage: String,
    onDone: () -> Unit = {},
    block: suspend () -> Unit,
) = launch {
    val msg = try {
        block(); okMessage
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        tr("Erreur : %s", e.message)
    }
    onDone()
    snackbar.showSnackbar(msg)
}

// ---------- Composants ----------

@Composable
fun StatusDot(status: String, size: Int = 10) {
    Box(Modifier.size(size.dp).background(statusColor(status), CircleShape))
}

@Composable
fun UsageBar(label: String, fraction: Float, detail: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(detail, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(4.dp))
        val f = fraction.coerceIn(0f, 1f)
        LinearProgressIndicator(
            progress = { f },
            modifier = Modifier.fillMaxWidth().height(6.dp),
            color = when { f > 0.9f -> Red; f > 0.75f -> Orange; else -> MaterialTheme.colorScheme.primary },
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
            drawStopIndicator = {},
        )
    }
}

@Composable
fun SectionCard(title: String? = null, content: @Composable () -> Unit) {
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(14.dp)) {
            if (title != null) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
            }
            content()
        }
    }
}

@Composable
fun KeyValue(k: String, v: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(k, Modifier.width(120.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(v, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirm: String = tr("Confirmer"),
    danger: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = { onConfirm(); onDismiss() }) {
                Text(confirm, color = if (danger) Red else MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annuler")) } },
    )
}

/**
 * Affiche une erreur et propose la bonne résolution :
 * certificat à approuver, code 2FA à saisir, ou simple réessai.
 */
@Composable
fun ErrorPanel(error: Throwable, server: ServerConfig, onRetry: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cert = error.findUntrustedCert()
    Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        when {
            cert != null -> {
                Icon(Icons.Default.Shield, null, tint = Orange, modifier = Modifier.size(40.dp))
                Spacer(Modifier.height(8.dp))
                Text(
                    if (cert.mismatch) tr("Le certificat de %s a changé !", server.label) else tr("Certificat non reconnu"),
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    if (cert.mismatch) tr("Ça peut être un renouvellement normal… ou une interception. Vérifie l'empreinte dans PVE (Nœud → Système → Certificats) avant d'accepter.")
                    else tr("Proxmox utilise souvent un certificat auto-signé. Compare cette empreinte SHA-256 avec celle affichée dans PVE (Nœud → Système → Certificats)."),
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(8.dp))
                Text(cert.sha256, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(12.dp))
                Button(onClick = {
                    ServerStore.get(context).pin(server.id, cert.sha256)
                    PveClient.forget(server.id)
                    onRetry()
                }) { Text(tr("Faire confiance à ce certificat")) }
            }
            error is TfaRequiredException -> {
                var code by remember { mutableStateOf("") }
                var err by remember { mutableStateOf<String?>(null) }
                Icon(Icons.Default.Lock, null, modifier = Modifier.size(40.dp))
                Spacer(Modifier.height(8.dp))
                Text(tr("Double authentification"), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = code, onValueChange = { code = it },
                    label = { Text(tr("Code TOTP")) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                err?.let { Text(it, color = Red, style = MaterialTheme.typography.bodySmall) }
                Spacer(Modifier.height(8.dp))
                Button(onClick = {
                    scope.launch {
                        try { PveClient(server).completeTfa(code); onRetry() }
                        catch (e: Throwable) { err = e.message }
                    }
                }) { Text(tr("Valider")) }
            }
            error is PasswordRequiredException -> {
                Icon(Icons.Default.Lock, null, modifier = Modifier.size(40.dp))
                Spacer(Modifier.height(8.dp))
                Text(tr("Aucun mot de passe enregistré pour %s. Ajoute-le dans la fiche du serveur.", server.label), style = MaterialTheme.typography.bodyMedium)
            }
            else -> {
                Icon(Icons.Default.ErrorOutline, null, tint = Red, modifier = Modifier.size(40.dp))
                Spacer(Modifier.height(8.dp))
                Text(error.message ?: error.javaClass.simpleName, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = onRetry) { Text(tr("Réessayer")) }
            }
        }
    }
}

@Composable
fun PasswordField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = modifier,
    )
}
