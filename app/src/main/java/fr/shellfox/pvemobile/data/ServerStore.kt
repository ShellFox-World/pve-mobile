package fr.shellfox.pvemobile.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

enum class AuthMode { TOKEN, PASSWORD }

@Serializable
data class ServerConfig(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val host: String = "",
    val port: Int = 8006,
    val authMode: AuthMode = AuthMode.TOKEN,
    /** user@realm, ex. root@pam — sert au login et au nom du token */
    val username: String = "root@pam",
    /** Pour un token : l'ID (partie après le '!'), ex. "mobile" */
    val tokenId: String = "",
    val tokenSecret: String = "",
    val password: String = "",
    /** Empreinte SHA-256 du certificat accepté (TOFU), null = validation système */
    val pinnedSha256: String? = null,
    val alertsEnabled: Boolean = true,
    /** Faux cluster en mémoire (mode démo) : aucune connexion réseau. */
    val demo: Boolean = false,
    /** "pve" (Proxmox VE) ou "pbs" (Proxmox Backup Server). */
    val kind: String = "pve",
) {
    val isPbs: Boolean get() = kind == "pbs"
    val baseUrl: String get() = "https://${host.trim()}:$port"
    val label: String get() = name.ifBlank { host }

    companion object {
        const val DEMO_ID = "demo"
        fun demo() = ServerConfig(
            id = DEMO_ID, name = "Démo (faux cluster)", host = "demo.pve-mobile", port = 8006,
            authMode = AuthMode.TOKEN, username = "demo@pve", tokenId = "demo", tokenSecret = "demo",
            alertsEnabled = false, demo = true,
        )
    }
}

/** Stockage chiffré (Android Keystore) de la liste des serveurs. */
class ServerStore private constructor(context: Context) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val prefs: SharedPreferences = run {
        val key = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "servers_secure",
            key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    private val _servers = MutableStateFlow(load())
    val servers: StateFlow<List<ServerConfig>> = _servers

    private fun load(): List<ServerConfig> =
        prefs.getString("servers", null)?.let {
            runCatching { json.decodeFromString<List<ServerConfig>>(it) }.getOrNull()
        } ?: emptyList()

    private fun save(list: List<ServerConfig>) {
        prefs.edit().putString("servers", json.encodeToString(list)).apply()
        _servers.value = list
    }

    fun get(id: String): ServerConfig? = _servers.value.firstOrNull { it.id == id }

    fun upsert(server: ServerConfig) {
        val list = _servers.value.toMutableList()
        val i = list.indexOfFirst { it.id == server.id }
        if (i >= 0) list[i] = server else list.add(server)
        save(list)
    }

    fun delete(id: String) = save(_servers.value.filterNot { it.id == id })

    fun pin(id: String, sha256: String) {
        get(id)?.let { upsert(it.copy(pinnedSha256 = sha256)) }
    }

    companion object {
        @Volatile private var instance: ServerStore? = null
        fun get(context: Context): ServerStore =
            instance ?: synchronized(this) {
                instance ?: ServerStore(context.applicationContext).also { instance = it }
            }
    }
}
