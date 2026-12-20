package fr.shellfox.pvemobile.api

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// Appels du lot 6 : utilisateurs/jetons/ACL, certificats/abonnement/dépôts, PBS avancé, journal de tâche.

// ---------- Utilisateurs, jetons, permissions ----------

suspend fun PveClient.users(): List<JsonObject> = get("/access/users", mapOf("full" to "1")).objects().sortedBy { it.str("userid") }
suspend fun PveClient.setUserEnabled(userid: String, enabled: Boolean) { put("/access/users/${enc(userid)}", mapOf("enable" to if (enabled) "1" else "0")) }
suspend fun PveClient.userTokens(userid: String): List<JsonObject> = get("/access/users/${enc(userid)}/token").objects()

/** Crée un jeton et renvoie son secret (affiché une seule fois par Proxmox). */
suspend fun PveClient.createToken(userid: String, tokenid: String, privsep: Boolean, comment: String, expire: Long = 0): String {
    val r = post("/access/users/${enc(userid)}/token/${enc(tokenid)}", buildMap {
        put("privsep", if (privsep) "1" else "0"); if (comment.isNotBlank()) put("comment", comment); if (expire > 0) put("expire", "$expire")
    }) as? JsonObject
    return r?.str("value") ?: throw PveApiException(500, "Proxmox n'a pas renvoyé le secret du jeton")
}

suspend fun PveClient.deleteToken(userid: String, tokenid: String) { delete("/access/users/${enc(userid)}/token/${enc(tokenid)}") }

suspend fun PveClient.acl(): List<JsonObject> = get("/access/acl").objects().sortedWith(compareBy({ it.str("path") }, { it.str("ugid") }))
suspend fun PveClient.roles(): List<String> = get("/access/roles").objects().mapNotNull { it.str("roleid") }.sorted()

/** Ajoute ou retire une permission. [kind] : "users", "tokens" ou "groups". */
suspend fun PveClient.setAcl(path: String, role: String, kind: String, ugid: String, propagate: Boolean = true, remove: Boolean = false) {
    put("/access/acl", buildMap {
        put("path", path); put("roles", role); put(kind, ugid); put("propagate", if (propagate) "1" else "0")
        if (remove) put("delete", "1")
    })
}

private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")

// ---------- Certificats, abonnement, dépôts ----------

suspend fun PveClient.certificates(node: String): List<JsonObject> = get("/nodes/$node/certificates/info").objects()
suspend fun PveClient.subscription(node: String): JsonObject = get("/nodes/$node/subscription") as? JsonObject ?: JsonObject(emptyMap())
suspend fun PveClient.aptRepositories(node: String): JsonObject = get("/nodes/$node/apt/repositories") as? JsonObject ?: JsonObject(emptyMap())

/** Certificat servi par pveproxy (pveproxy-ssl.pem s'il existe, sinon pve-ssl.pem). */
fun servedCert(certs: List<JsonObject>): JsonObject? =
    certs.firstOrNull { it.str("filename") == "pveproxy-ssl.pem" } ?: certs.firstOrNull { it.str("filename") == "pve-ssl.pem" }

// ---------- PBS avancé ----------

suspend fun PveClient.pbsSnapshots(store: String, type: String, id: String): List<JsonObject> =
    get("/admin/datastore/$store/snapshots", mapOf("backup-type" to type, "backup-id" to id)).objects().sortedByDescending { it.lng("backup-time") }

private fun snapParams(type: String, id: String, time: Long) = mapOf("backup-type" to type, "backup-id" to id, "backup-time" to "$time")

suspend fun PveClient.pbsSetProtected(store: String, type: String, id: String, time: Long, protected: Boolean) {
    put("/admin/datastore/$store/protected", snapParams(type, id, time) + ("protected" to if (protected) "1" else "0"))
}
suspend fun PveClient.pbsSetNotes(store: String, type: String, id: String, time: Long, notes: String) {
    put("/admin/datastore/$store/notes", snapParams(type, id, time) + ("notes" to notes))
}
suspend fun PveClient.pbsDeleteSnapshot(store: String, type: String, id: String, time: Long) {
    delete("/admin/datastore/$store/snapshots", snapParams(type, id, time))
}
suspend fun PveClient.pbsVerifyGroup(store: String, type: String, id: String): String =
    (post("/admin/datastore/$store/verify", mapOf("backup-type" to type, "backup-id" to id)) as? JsonPrimitive)?.content ?: ""

/** Élagage d'un groupe ; dryRun = simulation (liste ce qui serait gardé/supprimé). */
suspend fun PveClient.pbsPrune(store: String, type: String, id: String, keep: Map<String, Int>, dryRun: Boolean): List<JsonObject> =
    post("/admin/datastore/$store/prune", buildMap {
        put("backup-type", type); put("backup-id", id); put("dry-run", if (dryRun) "1" else "0")
        keep.filterValues { it > 0 }.forEach { (k, v) -> put(k, "$v") }
    }).objects()

// ---------- Journal d'une tâche (pour relancer une sauvegarde) ----------

/** Arguments du vzdump d'origine, lus dans la première ligne du journal de la tâche. */
suspend fun PveClient.vzdumpArgs(node: String, upid: String): Map<String, String>? {
    val lines = get("/nodes/$node/tasks/${java.net.URLEncoder.encode(upid, "UTF-8")}/log", mapOf("limit" to "5")).objects().mapNotNull { it.str("t") }
    val cmd = lines.firstOrNull { it.contains("vzdump ") }?.substringAfter("vzdump ") ?: return null
    val parts = cmd.trim().split(Regex("\\s+"))
    val out = mutableMapOf<String, String>()
    var i = 0
    while (i < parts.size) {
        val p = parts[i]
        if (p.startsWith("--")) { val k = p.removePrefix("--"); val v = parts.getOrNull(i + 1)?.takeIf { !it.startsWith("--") }; out[k] = v?.trim('\'', '"') ?: "1"; i += if (v != null) 2 else 1 }
        else { if (p.all { it.isDigit() }) out["vmid"] = (out["vmid"]?.let { "$it," } ?: "") + p; i++ }
    }
    return out.takeIf { it.containsKey("vmid") || it.containsKey("all") }
}
