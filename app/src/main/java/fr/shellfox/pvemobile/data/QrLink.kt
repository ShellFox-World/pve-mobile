package fr.shellfox.pvemobile.data

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Lien d'ajout de serveur (QR code ou lien cliquable) :
 * pvemobile://add?name=Box&host=192.168.1.10&port=8006&user=root@pam&tokenid=pvemobile&secret=xxxx&fp=AB:CD:…
 * « fp » = empreinte SHA-256 du certificat de pveproxy, épinglée directement (le QR vient du serveur lui-même).
 */
object QrLink {
    /** Lien reçu de l'extérieur (appareil photo, navigateur), en attente d'être traité par l'écran d'accueil. */
    val pending = MutableStateFlow<String?>(null)

    fun parse(raw: String, base: ServerConfig = ServerConfig()): ServerConfig? {
        val uri = runCatching { Uri.parse(raw.trim()) }.getOrNull() ?: return null
        if (uri.scheme != "pvemobile" || uri.host != "add") return null
        val host = uri.getQueryParameter("host")?.takeIf { it.isNotBlank() } ?: return null
        val secret = uri.getQueryParameter("secret").orEmpty()
        return base.copy(
            name = uri.getQueryParameter("name") ?: base.name,
            host = host,
            port = uri.getQueryParameter("port")?.toIntOrNull() ?: 8006,
            authMode = if (secret.isNotEmpty()) AuthMode.TOKEN else AuthMode.PASSWORD,
            username = uri.getQueryParameter("user") ?: base.username,
            tokenId = uri.getQueryParameter("tokenid") ?: base.tokenId,
            tokenSecret = secret,
            pinnedSha256 = uri.getQueryParameter("fp")?.uppercase()?.takeIf { it.length >= 64 },
        )
    }
}
