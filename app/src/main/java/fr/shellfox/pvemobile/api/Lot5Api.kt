package fr.shellfox.pvemobile.api

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

// Appels Proxmox du lot 5 : agent QEMU, IP des conteneurs, disques/ZFS, journal, tags/notes, Wake-on-LAN.

/** Une interface réseau vue de l'intérieur de l'invité. */
data class GuestIface(val name: String, val mac: String?, val ips: List<String>)

/** IP d'une VM via l'agent QEMU (vide si l'agent ne répond pas). */
suspend fun PveClient.agentInterfaces(node: String, vmid: Int): List<GuestIface> {
    val r = (get("/nodes/$node/qemu/$vmid/agent/network-get-interfaces") as? JsonObject)?.get("result") as? JsonArray ?: return emptyList()
    return r.mapNotNull { it as? JsonObject }.map { o ->
        GuestIface(
            o.str("name") ?: "?", o.str("hardware-address"),
            (o["ip-addresses"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let { a -> a.str("ip-address")?.let { ip -> "$ip/${a.int("prefix")}" } } },
        )
    }.filter { it.name != "lo" }
}

suspend fun PveClient.agentOsInfo(node: String, vmid: Int): JsonObject? =
    ((get("/nodes/$node/qemu/$vmid/agent/get-osinfo") as? JsonObject)?.get("result")) as? JsonObject

suspend fun PveClient.agentFsInfo(node: String, vmid: Int): List<JsonObject> =
    (((get("/nodes/$node/qemu/$vmid/agent/get-fsinfo") as? JsonObject)?.get("result")) as? JsonArray).orEmpty()
        .mapNotNull { it as? JsonObject }
        .filter { (it.lng("total-bytes") > 0) && it.str("type") !in setOf("squashfs", "tmpfs", "devtmpfs", "overlay") }
        .distinctBy { it.str("mountpoint") }

/** IP d'un conteneur (PVE 7.3+). */
suspend fun PveClient.lxcInterfaces(node: String, vmid: Int): List<GuestIface> =
    get("/nodes/$node/lxc/$vmid/interfaces").objects().map { o ->
        GuestIface(o.str("name") ?: "?", o.str("hwaddr"), listOfNotNull(o.str("inet"), o.str("inet6")?.takeIf { !it.startsWith("fe80") }))
    }.filter { it.name != "lo" }

/** IP d'un invité, quel que soit son type ; vide si inconnu. */
suspend fun PveClient.guestIps(node: String, type: GuestType, vmid: Int): List<String> = runCatching {
    (if (type == GuestType.LXC) lxcInterfaces(node, vmid) else agentInterfaces(node, vmid))
        .flatMap { it.ips }.filter { !it.startsWith("127.") && !it.startsWith("::1") && !it.startsWith("fe80") }
}.getOrDefault(emptyList())

// ---------- Disques et ZFS ----------

suspend fun PveClient.nodeDisks(node: String): List<JsonObject> = get("/nodes/$node/disks/list").objects()
suspend fun PveClient.diskSmart(node: String, dev: String): JsonObject =
    get("/nodes/$node/disks/smart", mapOf("disk" to dev)) as? JsonObject ?: JsonObject(emptyMap())
suspend fun PveClient.zfsPools(node: String): List<JsonObject> = get("/nodes/$node/disks/zfs").objects()
suspend fun PveClient.zfsPool(node: String, name: String): JsonObject = get("/nodes/$node/disks/zfs/$name") as? JsonObject ?: JsonObject(emptyMap())

// ---------- Journal ----------

data class LogLine(val n: Int, val t: String)

suspend fun PveClient.syslog(node: String, limit: Int = 500, service: String? = null, since: String? = null): List<LogLine> =
    get("/nodes/$node/syslog", buildMap {
        put("limit", "$limit"); put("start", "0")
        service?.let { put("service", it) }; since?.let { put("since", it) }
    }).objects().map { LogLine(it.int("n"), it.str("t") ?: "") }

/** Journal systemd (PVE 7+) : les N dernières lignes. */
suspend fun PveClient.journal(node: String, last: Int = 500): List<String> =
    (get("/nodes/$node/journal", mapOf("lastentries" to "$last")) as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }

// ---------- Tags et notes ----------

fun splitTags(s: String): List<String> = s.split(';', ',', ' ').map { it.trim() }.filter { it.isNotEmpty() }

suspend fun PveClient.setTagsAndNotes(node: String, type: GuestType, vmid: Int, tags: List<String>, notes: String) {
    val p = mapOf("tags" to tags.joinToString(";"), "description" to notes)
    val del = buildList { if (tags.isEmpty()) add("tags"); if (notes.isBlank()) add("description") }
    updateConfig(node, type, vmid, p.filterKeys { it !in del }, del)
}

// ---------- Wake-on-LAN ----------

suspend fun PveClient.nodeWolMac(node: String): String? = (get("/nodes/$node/config") as? JsonObject)?.str("wakeonlan")?.let { getOptFirst(it) }
suspend fun PveClient.setNodeWolMac(node: String, mac: String) { put("/nodes/$node/config", mapOf("wakeonlan" to mac)) }

/** Réveille [node] : le paquet magique part du nœud auquel on est connecté. */
suspend fun PveClient.wakeNode(node: String): String = (post("/nodes/$node/wakeonlan") as? JsonPrimitive)?.content ?: ""

/** « mac=AA:BB…,bind-interface=… » ou juste la MAC → la MAC. */
private fun getOptFirst(v: String): String = v.split(',').firstOrNull { !it.contains('=') || it.startsWith("mac=") }?.substringAfter("mac=") ?: v
