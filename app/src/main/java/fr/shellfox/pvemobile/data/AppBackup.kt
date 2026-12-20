package fr.shellfox.pvemobile.data

import android.content.Context
import android.util.Base64
import fr.shellfox.pvemobile.work.ScheduleStore
import fr.shellfox.pvemobile.work.ScheduledAction
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Sauvegarde chiffrée de l'appli (serveurs avec leurs secrets, favoris, actions planifiées).
 * AES-256-GCM, clé dérivée du mot de passe par PBKDF2-HMAC-SHA256 (210 000 itérations, sel aléatoire).
 */
object AppBackup {
    private const val ITER = 210_000
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Serializable
    data class Payload(val servers: List<ServerConfig>, val favorites: Set<String> = emptySet(), val schedules: List<ScheduledAction> = emptyList(), val exportedAt: Long = 0)

    @Serializable
    private data class Envelope(val format: String = "pvemobile-backup", val v: Int = 1, val iter: Int = ITER, val salt: String, val iv: String, val data: String)

    private fun key(pw: CharArray, salt: ByteArray, iter: Int): SecretKeySpec {
        val k = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pw, salt, iter, 256)).encoded
        return SecretKeySpec(k, "AES")
    }

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun unb64(s: String) = Base64.decode(s, Base64.NO_WRAP)

    fun export(ctx: Context, password: String): ByteArray {
        val p = Payload(
            servers = ServerStore.get(ctx).servers.value.filter { !it.demo },
            favorites = AppPrefs.get(ctx).favorites.value,
            schedules = ScheduleStore.all(ctx),
            exportedAt = System.currentTimeMillis() / 1000,
        )
        val rnd = SecureRandom()
        val salt = ByteArray(16).also(rnd::nextBytes); val iv = ByteArray(12).also(rnd::nextBytes)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key(password.toCharArray(), salt, ITER), GCMParameterSpec(128, iv)) }
        val data = c.doFinal(json.encodeToString(p).toByteArray())
        return json.encodeToString(Envelope(salt = b64(salt), iv = b64(iv), data = b64(data))).toByteArray()
    }

    /** Déchiffre sans rien appliquer (pour afficher ce qui sera importé). Lève une exception si le mot de passe est faux. */
    fun decrypt(bytes: ByteArray, password: String): Payload {
        val e = runCatching { json.decodeFromString<Envelope>(String(bytes)) }.getOrElse { throw IllegalArgumentException(fr.shellfox.pvemobile.tr("Ce fichier n'est pas une sauvegarde PVE Mobile.")) }
        if (e.format != "pvemobile-backup") throw IllegalArgumentException(fr.shellfox.pvemobile.tr("Ce fichier n'est pas une sauvegarde PVE Mobile."))
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(password.toCharArray(), unb64(e.salt), e.iter), GCMParameterSpec(128, unb64(e.iv))) }
        val plain = runCatching { c.doFinal(unb64(e.data)) }.getOrElse { throw IllegalArgumentException(fr.shellfox.pvemobile.tr("Mot de passe incorrect (ou fichier abîmé).")) }
        return json.decodeFromString(String(plain))
    }

    /** Ajoute ou met à jour (même identifiant) ; ne supprime jamais rien de ce qui existe déjà. */
    fun apply(ctx: Context, p: Payload) {
        val store = ServerStore.get(ctx)
        p.servers.forEach { store.upsert(it) }
        AppPrefs.get(ctx).mergeFavorites(p.favorites)
        p.schedules.forEach { ScheduleStore.upsert(ctx, it) }
    }
}
