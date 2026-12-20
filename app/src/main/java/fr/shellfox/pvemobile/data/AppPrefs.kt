package fr.shellfox.pvemobile.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Réglages de l'appli (pas de secret ici : thème, verrouillage, favoris). */
class AppPrefs private constructor(private val sp: SharedPreferences) {

    enum class Theme(val label: String) {
        SHELLFOX_DARK("ShellFox sombre"), SHELLFOX_LIGHT("ShellFox clair"), SYSTEM("ShellFox, selon le système"), DYNAMIC("Couleurs du téléphone (Material You)")
    }

    private val _theme = MutableStateFlow(runCatching { Theme.valueOf(sp.getString("theme", null) ?: "") }.getOrDefault(Theme.SHELLFOX_DARK))
    val theme: StateFlow<Theme> = _theme
    fun setTheme(t: Theme) { sp.edit().putString("theme", t.name).apply(); _theme.value = t }

    /** Langue : "auto" (celle du téléphone), "fr" ou "en". */
    private val _language = MutableStateFlow(sp.getString("language", "auto")!!)
    val language: StateFlow<String> = _language
    fun setLanguage(l: String) { sp.edit().putString("language", l).apply(); fr.shellfox.pvemobile.I18n.apply(l); _language.value = l }

    /** Sujet ntfy des alertes, un par serveur (aléatoire : c'est lui qui protège le canal sur ntfy.sh). */
    fun ntfyTopic(serverId: String): String = sp.getString("ntfy_topic_$serverId", null) ?: run {
        val chars = ('a'..'z') + ('0'..'9')
        val rnd = java.security.SecureRandom()
        ("pvemobile-" + (1..20).map { chars[rnd.nextInt(chars.size)] }.joinToString("")).also { setNtfyTopic(serverId, it) }
    }
    fun setNtfyTopic(serverId: String, t: String) { sp.edit().putString("ntfy_topic_$serverId", t).apply() }
    fun ntfyServer(serverId: String): String = sp.getString("ntfy_server_$serverId", "https://ntfy.sh")!!
    fun setNtfyServer(serverId: String, s: String) { sp.edit().putString("ntfy_server_$serverId", s).apply() }

    private val _lock = MutableStateFlow(sp.getBoolean("lock", false))
    val lock: StateFlow<Boolean> = _lock
    fun setLock(v: Boolean) { sp.edit().putBoolean("lock", v).apply(); _lock.value = v }

    private val _favorites = MutableStateFlow(sp.getStringSet("favorites", emptySet())!!.toSet())
    val favorites: StateFlow<Set<String>> = _favorites
    fun favKey(serverId: String, vmid: Int) = "$serverId:$vmid"
    fun isFavorite(serverId: String, vmid: Int) = favKey(serverId, vmid) in _favorites.value
    fun toggleFavorite(serverId: String, vmid: Int) {
        val k = favKey(serverId, vmid)
        val next = _favorites.value.toMutableSet().apply { if (!add(k)) remove(k) }
        sp.edit().putStringSet("favorites", next).apply(); _favorites.value = next
    }

    /** Remplace/complète les favoris (import d'une sauvegarde). */
    fun mergeFavorites(extra: Set<String>) {
        val next = _favorites.value + extra
        sp.edit().putStringSet("favorites", next).apply(); _favorites.value = next
    }

    companion object {
        @Volatile private var inst: AppPrefs? = null
        fun get(ctx: Context) = inst ?: synchronized(this) {
            inst ?: AppPrefs(ctx.applicationContext.getSharedPreferences("app", Context.MODE_PRIVATE)).also {
                inst = it; fr.shellfox.pvemobile.I18n.apply(it.language.value)
            }
        }
    }
}
