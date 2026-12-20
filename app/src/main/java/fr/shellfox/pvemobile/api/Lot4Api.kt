package fr.shellfox.pvemobile.api

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// Appels Proxmox du lot 4 : matériel, restauration, pare-feu, stockage, réseau, cluster, VM.

private fun JsonElementUpid(e: kotlinx.serialization.json.JsonElement?): String = (e as? JsonPrimitive)?.content ?: ""

// ---------- Matériel ----------

suspend fun PveClient.guestConfig(node: String, type: GuestType, vmid: Int): JsonObject =
    get("/nodes/$node/${type.api}/$vmid/config").let { it as? JsonObject ?: JsonObject(emptyMap()) }

/** Modifie la configuration (PUT synchrone). [delete] : clés à supprimer. */
suspend fun PveClient.updateConfig(node: String, type: GuestType, vmid: Int, params: Map<String, String>, delete: List<String> = emptyList()) {
    put("/nodes/$node/${type.api}/$vmid/config", params + (if (delete.isNotEmpty()) mapOf("delete" to delete.joinToString(",")) else emptyMap()))
}

/** Agrandit un disque : [size] du type "+8G". */
suspend fun PveClient.resizeDisk(node: String, type: GuestType, vmid: Int, disk: String, size: String): String =
    JsonElementUpid(put("/nodes/$node/${type.api}/$vmid/resize", mapOf("disk" to disk, "size" to size)))

// ---------- Restauration ----------

/** Restaure une sauvegarde vzdump/PBS : sur place ([force]) ou vers un nouvel ID. */
suspend fun PveClient.restoreBackup(node: String, type: GuestType, vmid: Int, volid: String, storage: String?, force: Boolean, unique: Boolean, start: Boolean): String {
    val p = buildMap {
        put("vmid", vmid.toString())
        if (type == GuestType.QEMU) put("archive", volid) else { put("ostemplate", volid); put("restore", "1") }
        if (!storage.isNullOrBlank()) put("storage", storage)
        if (force) put("force", "1")
        if (unique) put("unique", "1")
        if (start) put("start", "1")
    }
    return JsonElementUpid(post("/nodes/$node/${type.api}", p))
}

// ---------- Pare-feu ----------

data class FwRule(val pos: Int, val type: String, val action: String, val enabled: Boolean, val proto: String?, val dport: String?, val source: String?, val dest: String?, val iface: String?, val macro: String?, val comment: String?) {
    companion object {
        fun from(o: JsonObject) = FwRule(
            o.int("pos"), o.str("type") ?: "", o.str("action") ?: "", o.int("enable") == 1,
            o.str("proto"), o.str("dport"), o.str("source"), o.str("dest"), o.str("iface"), o.str("macro"), o.str("comment"),
        )
    }
}

/** base : "/cluster", "/nodes/x" ou "/nodes/x/qemu/100". */
suspend fun PveClient.fwRules(base: String): List<FwRule> = get("$base/firewall/rules").objects().map(FwRule::from).sortedBy { it.pos }
suspend fun PveClient.fwOptions(base: String): JsonObject = get("$base/firewall/options") as? JsonObject ?: JsonObject(emptyMap())
suspend fun PveClient.fwSetOption(base: String, key: String, value: String) { put("$base/firewall/options", mapOf(key to value)) }
suspend fun PveClient.fwToggleRule(base: String, pos: Int, enable: Boolean) { put("$base/firewall/rules/$pos", mapOf("enable" to if (enable) "1" else "0")) }
suspend fun PveClient.fwDeleteRule(base: String, pos: Int) { delete("$base/firewall/rules/$pos") }
suspend fun PveClient.fwAddRule(base: String, params: Map<String, String>) { post("$base/firewall/rules", params) }

// ---------- Stockage ----------

data class Volume(val volid: String, val content: String, val format: String, val size: Long, val ctime: Long, val vmid: Int, val notes: String?) {
    val name: String get() = volid.substringAfter(':').substringAfterLast('/')
    companion object {
        fun from(o: JsonObject) = Volume(o.str("volid") ?: "", o.str("content") ?: "", o.str("format") ?: "", o.lng("size"), o.lng("ctime"), o.int("vmid"), o.str("notes"))
    }
}

suspend fun PveClient.storageContent(node: String, storage: String, content: String? = null): List<Volume> =
    get("/nodes/$node/storage/$storage/content", content?.let { mapOf("content" to it) } ?: emptyMap()).objects().map(Volume::from)

suspend fun PveClient.deleteVolume(node: String, storage: String, volid: String): String =
    JsonElementUpid(delete("/nodes/$node/storage/$storage/content/${java.net.URLEncoder.encode(volid, "UTF-8")}"))

/** Télécharge une ISO ou un modèle CT depuis une URL directement sur le serveur (PVE 7.2+). */
suspend fun PveClient.downloadUrl(node: String, storage: String, url: String, content: String, filename: String, checksum: String?, algo: String?): String =
    JsonElementUpid(post("/nodes/$node/storage/$storage/download-url", buildMap {
        put("url", url); put("content", content); put("filename", filename)
        if (!checksum.isNullOrBlank() && !algo.isNullOrBlank()) { put("checksum", checksum); put("checksum-algorithm", algo) }
    }))

/** Modèles CT officiels proposés par Proxmox (pveam). */
suspend fun PveClient.aplinfo(node: String): List<JsonObject> = get("/nodes/$node/aplinfo").objects()
suspend fun PveClient.aplDownload(node: String, storage: String, template: String): String =
    JsonElementUpid(post("/nodes/$node/aplinfo", mapOf("storage" to storage, "template" to template)))

// ---------- Réseau ----------

suspend fun PveClient.networkIfaces(node: String): List<JsonObject> = get("/nodes/$node/network").objects().sortedBy { it.str("iface") }

// ---------- Cluster : Ceph, HA, réplication, sauvegardes planifiées ----------

suspend fun PveClient.cephStatus(): JsonObject = get("/cluster/ceph/status") as? JsonObject ?: JsonObject(emptyMap())
suspend fun PveClient.haStatus(): List<JsonObject> = get("/cluster/ha/status/current").objects()
suspend fun PveClient.replicationJobs(): List<JsonObject> = get("/cluster/replication").objects()
suspend fun PveClient.replicationStatus(node: String): List<JsonObject> = get("/nodes/$node/replication").objects()
suspend fun PveClient.replicationRunNow(node: String, id: String) { post("/nodes/$node/replication/$id/schedule_now") }

suspend fun PveClient.backupJobs(): List<JsonObject> = get("/cluster/backup").objects()
suspend fun PveClient.setBackupJobEnabled(id: String, enabled: Boolean) { put("/cluster/backup/$id", mapOf("enabled" to if (enabled) "1" else "0")) }
suspend fun PveClient.notBackedUp(): List<JsonObject> = runCatching { get("/cluster/backup-info/not-backed-up").objects() }.getOrDefault(emptyList())

// ---------- Création de VM ----------

suspend fun PveClient.createVm(node: String, params: Map<String, String>): String = JsonElementUpid(post("/nodes/$node/qemu", params))

internal fun JsonArray?.orEmptyArr(): JsonArray = this ?: JsonArray(emptyList())
