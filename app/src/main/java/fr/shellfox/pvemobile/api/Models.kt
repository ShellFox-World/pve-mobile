package fr.shellfox.pvemobile.api

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

// L'API PVE renvoie parfois des nombres sous forme de chaînes : lecture tolérante.
fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.contentOrNull
fun JsonObject.dbl(k: String): Double =
    (this[k] as? JsonPrimitive)?.let { it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() } ?: 0.0
fun JsonObject.lng(k: String): Long = dbl(k).toLong()
fun JsonObject.int(k: String): Int = dbl(k).toInt()
fun JsonObject.obj(k: String): JsonObject? = this[k] as? JsonObject
fun JsonElement?.objects(): List<JsonObject> =
    (this as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()

enum class GuestType(val api: String, val label: String) {
    QEMU("qemu", "VM"), LXC("lxc", "LXC");
    companion object { fun of(s: String?) = if (s == "lxc") LXC else QEMU }
}

/** Entrée de /cluster/resources (nœud, invité ou stockage). */
data class Resource(
    val type: String,
    val id: String,
    val node: String,
    val name: String,
    val status: String,
    val vmid: Int,
    val cpu: Double,
    val maxcpu: Int,
    val mem: Long,
    val maxmem: Long,
    val disk: Long,
    val maxdisk: Long,
    val uptime: Long,
    val template: Boolean,
    val storage: String,
    val tags: String,
    val hastate: String?,
) {
    val isRunning get() = status == "running" || status == "online" || status == "available"
    val guestType get() = GuestType.of(type)

    companion object {
        fun from(o: JsonObject) = Resource(
            type = o.str("type") ?: "",
            id = o.str("id") ?: "",
            node = o.str("node") ?: "",
            name = o.str("name") ?: o.str("storage") ?: o.str("node") ?: "",
            status = o.str("status") ?: "unknown",
            vmid = o.int("vmid"),
            cpu = o.dbl("cpu"),
            maxcpu = o.int("maxcpu"),
            mem = o.lng("mem"),
            maxmem = o.lng("maxmem"),
            disk = o.lng("disk"),
            maxdisk = o.lng("maxdisk"),
            uptime = o.lng("uptime"),
            template = o.int("template") == 1,
            storage = o.str("storage") ?: "",
            tags = o.str("tags") ?: "",
            hastate = o.str("hastate"),
        )
    }
}

data class PveTask(
    val upid: String,
    val node: String,
    val type: String,
    val id: String,
    val user: String,
    val status: String?,
    val starttime: Long,
    val endtime: Long,
) {
    val running get() = status == null && endtime == 0L
    val ok get() = status == "OK"
    companion object {
        fun from(o: JsonObject) = PveTask(
            upid = o.str("upid") ?: "",
            node = o.str("node") ?: "",
            type = o.str("type") ?: "",
            id = o.str("id") ?: "",
            user = o.str("user") ?: "",
            status = o.str("status"),
            starttime = o.lng("starttime"),
            endtime = o.lng("endtime"),
        )
    }
}

data class Snapshot(val name: String, val description: String, val snaptime: Long, val vmstate: Boolean) {
    companion object {
        fun from(o: JsonObject) = Snapshot(
            name = o.str("name") ?: "",
            description = o.str("description") ?: "",
            snaptime = o.lng("snaptime"),
            vmstate = o.int("vmstate") == 1,
        )
    }
}

data class BackupFile(val volid: String, val size: Long, val ctime: Long, val notes: String, val storage: String) {
    companion object {
        fun from(o: JsonObject, storage: String) = BackupFile(
            volid = o.str("volid") ?: "",
            size = o.lng("size"),
            ctime = o.lng("ctime"),
            notes = o.str("notes") ?: "",
            storage = storage,
        )
    }
}

data class StorageInfo(val storage: String, val type: String, val content: String, val active: Boolean, val used: Long, val total: Long) {
    companion object {
        fun from(o: JsonObject) = StorageInfo(
            storage = o.str("storage") ?: "",
            type = o.str("type") ?: "",
            content = o.str("content") ?: "",
            active = o.int("active") == 1,
            used = o.lng("used"),
            total = o.lng("total"),
        )
    }
}

fun JsonElement.asObj(): JsonObject = jsonObject
fun JsonElement.asArr(): JsonArray = jsonArray
