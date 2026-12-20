package fr.shellfox.pvemobile.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import fr.shellfox.pvemobile.api.PveClient
import fr.shellfox.pvemobile.api.aptRepositories
import fr.shellfox.pvemobile.api.certificates
import fr.shellfox.pvemobile.api.int
import fr.shellfox.pvemobile.api.lng
import fr.shellfox.pvemobile.api.objects
import fr.shellfox.pvemobile.api.servedCert
import fr.shellfox.pvemobile.api.str
import fr.shellfox.pvemobile.api.subscription
import fr.shellfox.pvemobile.tr
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonObject

/** Certificat servi, abonnement et dépôts apt d'un nœud. */
@Composable
fun CertSubSection(client: PveClient, node: String) {
    val st = rememberLoader(node, "certsub") {
        coroutineScope {
            val c = async { runCatching { client.certificates(node) }.getOrDefault(emptyList()) }
            val s = async { runCatching { client.subscription(node) }.getOrNull() }
            val r = async { runCatching { client.aptRepositories(node) }.getOrNull() }
            Triple(c.await(), s.await(), r.await())
        }
    }
    SectionCard(tr("Certificat, abonnement et dépôts")) {
        val (certs, sub, repos) = st.data ?: run { Text(if (st.loading) tr("Chargement…") else st.error?.message.orEmpty(), style = MaterialTheme.typography.bodySmall); return@SectionCard }
        val now = System.currentTimeMillis() / 1000
        servedCert(certs)?.let { c ->
            val end = c.lng("notafter"); val days = (end - now) / 86400
            val issuer = c.str("issuer").orEmpty()
            KeyValue(tr("Certificat"), when {
                issuer.contains("Let's Encrypt", true) || issuer.contains("O=Let", true) -> "Let's Encrypt"
                issuer.contains("Proxmox", true) -> tr("auto-signé Proxmox")
                else -> issuer.substringAfter("CN=").substringBefore(',').take(40)
            })
            Text(
                if (days < 0) tr("Expiré depuis le %s", date(end)) else tr("Expire le %s (dans %d jours)", date(end), days),
                color = when { days < 0 -> Red; days < 30 -> Orange; else -> MaterialTheme.colorScheme.onSurfaceVariant },
                style = MaterialTheme.typography.bodySmall,
            )
        }
        sub?.let { s ->
            val status = s.str("status") ?: "?"
            KeyValue(tr("Abonnement"), when (status.lowercase()) {
                "active" -> tr("actif") + (s.str("level")?.let { " ($it)" } ?: "")
                "notfound" -> tr("aucun (dépôts no-subscription)")
                "expired" -> tr("expiré")
                else -> status
            })
            s.str("nextduedate")?.takeIf { it.isNotBlank() }?.let { KeyValue(tr("Échéance"), it) }
        }
        repos?.let { r -> RepoInfo(r) }
    }
}

@Composable
private fun RepoInfo(r: JsonObject) {
    val std = r["standard-repos"].objects().filter { it.str("status") != null }
    std.forEach { s ->
        val on = s.int("status") == 1 || s.str("status") == "1"
        if (on) KeyValue(tr("Dépôt"), s.str("name") ?: s.str("handle") ?: "?")
    }
    val warn = r["infos"].objects().filter { it.str("kind") == "warning" }.mapNotNull { it.str("message") }.distinct()
    warn.take(4).forEach { Text("⚠ $it", color = Orange, style = MaterialTheme.typography.bodySmall) }
}
