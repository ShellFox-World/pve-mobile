package fr.shellfox.pvemobile.api

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.URLDecoder
import kotlin.math.abs
import kotlin.math.sin

/**
 * Faux cluster Proxmox pour le mode démo : répond aux mêmes chemins d'API que PVE,
 * entièrement en mémoire. Les actions (démarrer, snapshot, sauvegarde…) sont simulées.
 */
object DemoBackend {

    private const val GB = 1024L * 1024 * 1024

    private data class Node(val name: String, val cores: Int, val mem: Long, val root: Long, val model: String)

    private data class Guest(
        val vmid: Int, val name: String, val type: String, val node: String,
        var status: String, val cores: Int, val mem: Long, val disk: Long,
        val tags: String, val os: String, val template: Boolean = false,
        val notes: String = "",
    )

    private data class Snap(val name: String, val description: String, val time: Long, val vmstate: Boolean)
    private data class Backup(val vmid: Int, val storage: String, val time: Long, val size: Long, val notes: String)
    private data class Task(val upid: String, val node: String, val type: String, val id: String, val start: Long, val end: Long, val status: String)

    private val boot = now() - 6 * 86400 - 4 * 3600

    private val nodes = listOf(
        Node("pve-alpha", 8, 64 * GB, 100 * GB, "AMD Ryzen 7 5700G"),
        Node("pve-beta", 4, 32 * GB, 60 * GB, "Intel Core i5-8500T"),
    )

    private val guests = mutableListOf(
        Guest(100, "opnsense", "qemu", "pve-alpha", "running", 2, 4 * GB, 32 * GB, "firewall;network", "other"),
        Guest(101, "home-assistant", "qemu", "pve-alpha", "running", 2, 4 * GB, 32 * GB, "smarthome", "l26",
            notes = "Home Assistant OS\nhttp://192.168.1.101:8123"),
        Guest(102, "windows-11", "qemu", "pve-beta", "stopped", 4, 8 * GB, 80 * GB, "desktop", "win11"),
        Guest(200, "nginx-proxy", "lxc", "pve-alpha", "running", 1, 512L * 1024 * 1024, 4 * GB, "proxy", "debian"),
        Guest(201, "jellyfin", "lxc", "pve-alpha", "running", 4, 4 * GB, 32 * GB, "media", "ubuntu",
            notes = "Jellyfin\nhttp://192.168.1.201:8096"),
        Guest(202, "nextcloud", "lxc", "pve-beta", "running", 2, 2 * GB, 64 * GB, "cloud", "debian"),
        Guest(203, "n8n", "lxc", "pve-beta", "running", 2, 2 * GB, 8 * GB, "automation", "debian"),
        Guest(204, "pihole", "lxc", "pve-alpha", "running", 1, 512L * 1024 * 1024, 4 * GB, "dns;network", "debian"),
        Guest(205, "gitea", "lxc", "pve-beta", "stopped", 1, GB, 16 * GB, "dev", "alpine"),
        Guest(9000, "debian-13-template", "qemu", "pve-beta", "stopped", 2, 2 * GB, 20 * GB, "template", "l26", template = true),
    )

    private val snapshots = mutableMapOf(
        201 to mutableListOf(Snap("avant-maj-10-11", "Avant la mise à jour de Jellyfin", now() - 3 * 86400, false)),
        101 to mutableListOf(
            Snap("hass-2026-12", "Sauvegarde avant HA 2026.12", now() - 9 * 86400, true),
            Snap("propre", "Installation de base", now() - 40 * 86400, false),
        ),
        202 to mutableListOf(Snap("avant-nextcloud-32", "", now() - 12 * 86400, false)),
    )

    private val backups = mutableListOf<Backup>().apply {
        for (g in listOf(100, 101, 200, 201, 202, 203, 204)) for (d in 1..3)
            add(Backup(g, "pbs-backup", now() - d * 86400 - 3 * 3600, (1 + g % 7) * 900L * 1024 * 1024, "Sauvegarde nocturne"))
    }

    private val tasks = mutableListOf<Task>().apply {
        var t = now() - 5 * 3600
        for (g in listOf(100, 101, 200, 201, 202, 203, 204)) {
            val ok = g != 203
            add(task(nodeOf(g), "vzdump", "$g", t, t + 95, if (ok) "OK" else "ERROR: job failed: no space left on device"))
            t += 120
        }
        add(task("pve-beta", "qmstop", "102", now() - 26 * 3600, now() - 26 * 3600 + 8, "OK"))
        add(task("pve-alpha", "vncshell", "", now() - 2 * 3600, now() - 2 * 3600 + 600, "OK"))
    }

    private fun now() = System.currentTimeMillis() / 1000
    private fun nodeOf(vmid: Int) = guests.first { it.vmid == vmid }.node

    private fun task(node: String, type: String, id: String, start: Long, end: Long, status: String): Task {
        val upid = "UPID:$node:%08X:%08X:%08X:$type:$id:root@pam:".format(abs((type + id + start).hashCode()), start % 99999, start)
        return Task(upid, node, type, id, start, end, status)
    }

    private fun addTask(node: String, type: String, id: String): String {
        val t = task(node, type, id, now(), now() + 2, "OK")
        tasks.add(0, t)
        return t.upid
    }

    /** Charge « vivante » : varie doucement dans le temps pour que l'écran ne soit pas figé. */
    private fun wave(seed: Int, base: Double, amp: Double) =
        (base + amp * sin(System.currentTimeMillis() / 9000.0 + seed)).coerceIn(0.0, 1.0)

    private fun guestCpu(g: Guest) = if (g.status == "running") wave(g.vmid, 0.06 + (g.vmid % 5) * 0.03, 0.04) else 0.0
    private fun guestMem(g: Guest) = if (g.status == "running") (g.mem * wave(g.vmid + 3, 0.45, 0.1)).toLong() else 0L

    // ------------------------------------------------------------------ routeur

    fun handle(method: String, rawPath: String, params: Map<String, String>): JsonElement {
        val path = rawPath.trimEnd('/')
        val p = path.split('/').filter { it.isNotEmpty() }.map { URLDecoder.decode(it, "UTF-8") }
        return when {
            path == "/version" -> buildJsonObject { put("version", "9.1.2"); put("release", "9.1"); put("repoid", "demo") }
            path == "/cluster/resources" -> resources(params["type"])
            path == "/cluster/tasks" -> JsonArray(tasks.take(50).map(::taskJson))
            p.size >= 3 && p[0] == "cluster" && p[1] == "notifications" -> notif(method, p.drop(2), params)
            path == "/cluster/nextid" -> JsonPrimitive("${(guests.filter { it.vmid < 9000 }.maxOf { it.vmid }) + 1}")
            p.size == 3 && p[2] == "lxc" && method == "POST" ->
                if (params["restore"] == "1") restore(p[1], "lxc", params) else createCt(p[1], params)
            p.size == 3 && p[2] == "qemu" && method == "POST" ->
                if (params["archive"] != null) restore(p[1], "qemu", params) else createVm(p[1], params)
            p.size == 4 && p[2] == "disks" && p[3] == "list" -> buildJsonArray {
                add(buildJsonObject { put("devpath", "/dev/nvme0n1"); put("model", "Samsung SSD 980 PRO 1TB"); put("serial", "S5GXNF0R123456"); put("size", 1000 * GB); put("type", "nvme"); put("health", "PASSED"); put("wearout", 94); put("used", "LVM") })
                add(buildJsonObject { put("devpath", "/dev/sda"); put("model", "WDC WD40EFRX-68N32N0"); put("serial", "WD-WCC7K1234567"); put("size", 4000 * GB); put("type", "hdd"); put("health", "PASSED"); put("wearout", "N/A"); put("used", "ZFS") })
                add(buildJsonObject { put("devpath", "/dev/sdb"); put("model", "WDC WD40EFRX-68N32N0"); put("serial", "WD-WCC7K7654321"); put("size", 4000 * GB); put("type", "hdd"); put("health", "FAILED"); put("wearout", "N/A"); put("used", "ZFS") })
            }
            p.size == 4 && p[2] == "disks" && p[3] == "smart" -> buildJsonObject {
                put("health", if (params["disk"] == "/dev/sdb") "FAILED" else "PASSED"); put("type", "ata")
                put("attributes", buildJsonArray {
                    listOf(Triple(5, "Reallocated_Sector_Ct", if (params["disk"] == "/dev/sdb") "184" else "0"), Triple(9, "Power_On_Hours", "21877"),
                        Triple(194, "Temperature_Celsius", "36"), Triple(197, "Current_Pending_Sector", if (params["disk"] == "/dev/sdb") "12" else "0")).forEach { (id, n, raw) ->
                        add(buildJsonObject { put("id", id); put("name", n); put("raw", raw); put("value", "100"); put("fail", if (params["disk"] == "/dev/sdb" && id == 5) "FAILING_NOW" else "-") })
                    }
                })
            }
            p.size == 4 && p[2] == "disks" && p[3] == "zfs" -> buildJsonArray {
                add(buildJsonObject { put("name", "tank"); put("size", 4000 * GB); put("alloc", 2700 * GB); put("free", 1300 * GB); put("frag", 12); put("dedup", "1.00"); put("health", "DEGRADED") })
            }
            p.size == 5 && p[2] == "disks" && p[3] == "zfs" -> buildJsonObject {
                put("name", p[4]); put("state", "DEGRADED"); put("status", "One or more devices are faulted in response to persistent errors.")
                put("action", "Replace the faulted device, or use 'zpool clear' to mark the device repaired."); put("scan", "scrub repaired 0B in 05:12:44 with 0 errors on Sun Dec 13 05:36:45 2026"); put("errors", "No known data errors")
                put("children", buildJsonArray {
                    add(buildJsonObject { put("name", "mirror-0"); put("state", "DEGRADED"); put("children", buildJsonArray {
                        add(buildJsonObject { put("name", "ata-WDC_WD40EFRX-68N32N0_WD-WCC7K1234567"); put("state", "ONLINE") })
                        add(buildJsonObject { put("name", "ata-WDC_WD40EFRX-68N32N0_WD-WCC7K7654321"); put("state", "FAULTED"); put("read", 3); put("cksum", 41) })
                    }) })
                })
            }
            p.size == 3 && (p[2] == "syslog" || p[2] == "journal") -> {
                val svc = params["service"]
                val lines = (0 until 120).map { i ->
                    val t = java.time.LocalDateTime.now().minusMinutes((120 - i).toLong()).toString().take(19).replace('T', ' ')
                    when {
                        i % 37 == 0 -> "$t ${p[1]} pvedaemon[1234]: <root@pam> end task UPID:${p[1]}:vzdump: job errors"
                        i % 23 == 0 -> "$t ${p[1]} kernel: ata2.00: failed command: READ FPDMA QUEUED"
                        i % 5 == 0 -> "$t ${p[1]} pveproxy[2201]: worker 2210 finished"
                        i % 7 == 0 -> "$t ${p[1]} pvescheduler[3301]: starting task UPID:${p[1]}:replicate"
                        else -> "$t ${p[1]} systemd[1]: Started session-$i.scope - Session $i of User root."
                    }
                }.filter { svc == null || it.contains(svc) }
                if (p[2] == "journal") JsonArray(lines.map { JsonPrimitive(it) })
                else JsonArray(lines.mapIndexed { i, l -> buildJsonObject { put("n", i + 1); put("t", l) } })
            }
            p.size == 3 && p[2] == "config" && p[0] == "nodes" ->
                if (method == "GET") buildJsonObject { wolMacs[p[1]]?.let { put("wakeonlan", it) } } else { params["wakeonlan"]?.let { wolMacs[p[1]] = it }; JsonNull }
            p.size == 3 && p[2] == "wakeonlan" -> {
                if (wolMacs[p[1]] == null) throw PveApiException(500, "node '${p[1]}' has no wakeonlan configuration")
                JsonPrimitive(wolMacs[p[1]]!!)
            }
            p.isNotEmpty() && p[0] == "access" -> access(method, p.drop(1), params)
            p.size == 4 && p[2] == "certificates" && p[3] == "info" -> buildJsonArray {
                add(buildJsonObject { put("filename", "pve-root-ca.pem"); put("issuer", "/CN=Proxmox Virtual Environment/OU=demo/O=PVE Cluster Manager CA"); put("notafter", now() + 3000 * 86400L) })
                add(buildJsonObject { put("filename", "pve-ssl.pem"); put("issuer", "/CN=Proxmox Virtual Environment/OU=demo/O=PVE Cluster Manager CA")
                    put("notafter", now() + (if (p[1] == "pve-beta") 12 else 400) * 86400L); put("subject", "/CN=${p[1]}.demo") })
            }
            p.size == 3 && p[2] == "subscription" -> buildJsonObject { put("status", "notfound"); put("message", "There is no subscription key") }
            p.size == 4 && p[2] == "apt" && p[3] == "repositories" -> buildJsonObject {
                put("standard-repos", buildJsonArray {
                    add(buildJsonObject { put("handle", "no-subscription"); put("name", "No-Subscription"); put("status", 1) })
                    add(buildJsonObject { put("handle", "enterprise"); put("name", "Enterprise"); put("status", 0) })
                })
                put("infos", buildJsonArray { add(buildJsonObject { put("kind", "warning"); put("message", "The no-subscription repository is not recommended for production use") }) })
            }
            p.contains("firewall") -> firewall(method, p.subList(0, p.indexOf("firewall")).joinToString("/"), p.drop(p.indexOf("firewall") + 1), params)
            path == "/cluster/ceph/status" -> throw PveApiException(500, "binary not installed: /usr/bin/ceph-mon")
            path == "/cluster/ha/status/current" -> buildJsonArray {
                add(buildJsonObject { put("id", "quorum"); put("type", "quorum"); put("status", "OK") })
                add(buildJsonObject { put("id", "master"); put("type", "master"); put("status", "pve-alpha (active, ${now()})"); put("node", "pve-alpha") })
                listOf("pve-alpha", "pve-beta").forEach { n -> add(buildJsonObject { put("id", "lrm:$n"); put("type", "lrm"); put("node", n); put("status", "active") }) }
                add(buildJsonObject { put("id", "service:vm:101"); put("type", "service"); put("sid", "vm:101"); put("node", "pve-alpha"); put("state", "started"); put("status", "started") })
            }
            path == "/cluster/replication" -> buildJsonArray {
                add(buildJsonObject { put("id", "101-0"); put("guest", 101); put("target", "pve-beta"); put("schedule", "*/15"); put("source", "pve-alpha"); put("type", "local") })
            }
            p.size == 3 && p[0] == "nodes" && p[2] == "replication" -> buildJsonArray {
                if (p[1] == "pve-alpha") add(buildJsonObject {
                    put("id", "101-0"); put("guest", 101); put("source", "pve-alpha"); put("last_sync", now() - 420); put("next_sync", now() + 480)
                    put("fail_count", 0); put("duration", 3.2)
                })
            }
            p.size == 5 && p[2] == "replication" && p[4] == "schedule_now" -> JsonPrimitive("ok")
            path == "/cluster/backup" && method == "GET" -> buildJsonArray {
                add(buildJsonObject {
                    put("id", "backup-demo-1"); put("schedule", "sun 01:00"); put("all", 1); put("storage", "pbs-backup"); put("mode", "snapshot")
                    put("enabled", if (backupJobOn) "1" else "0"); put("next-run", now() + 3 * 86400); put("comment", "Sauvegarde hebdo")
                })
            }
            p.size == 3 && p[0] == "cluster" && p[1] == "backup" && method == "PUT" -> { backupJobOn = params["enabled"] != "0"; JsonNull }
            path == "/cluster/backup-info/not-backed-up" -> buildJsonArray { add(buildJsonObject { put("vmid", 205); put("name", "test-k3s"); put("type", "qemu") }) }
            p.size == 3 && p[2] == "aplinfo" ->
                if (method == "GET") buildJsonArray {
                    listOf("debian-13-standard_13.1-2_amd64.tar.zst" to "Debian 13 (Trixie)", "ubuntu-24.04-standard_24.04-2_amd64.tar.zst" to "Ubuntu 24.04 LTS",
                        "alpine-3.22-default_20250617_amd64.tar.xz" to "Alpine Linux 3.22", "rockylinux-9-default_20240912_amd64.tar.xz" to "Rocky Linux 9").forEach { (t, h) ->
                        add(buildJsonObject { put("template", t); put("headline", h); put("section", "system"); put("type", "lxc"); put("os", t.substringBefore('-')) })
                    }
                } else JsonPrimitive(addTask(p[1], "download", params["template"] ?: ""))
            p.size == 5 && p[2] == "storage" && p[4] == "download-url" -> JsonPrimitive(addTask(p[1], "download", params["filename"] ?: ""))
            p.size == 6 && p[2] == "storage" && p[4] == "content" && method == "DELETE" -> JsonPrimitive(addTask(p[1], "imgdel", p[5]))
            p.size == 3 && p[0] == "nodes" && p[2] == "status" ->
                if (method == "GET") nodeStatus(p[1]) else JsonPrimitive(addTask(p[1], params["command"] ?: "reboot", ""))
            p.lastOrNull() == "rrddata" -> rrd(p, params["timeframe"] ?: "hour")
            p.size == 4 && p[2] == "apt" && p[3] == "update" ->
                if (method == "GET") aptList() else JsonPrimitive(addTask(p[1], "aptupdate", ""))
            p.size == 3 && p[0] == "nodes" && p[2] == "tasks" ->
                JsonArray(tasks.filter { it.node == p[1] && (params["vmid"] == null || it.id == params["vmid"]) }.map(::taskJson))
            p.size == 5 && p[2] == "tasks" && p[4] == "status" -> taskStatus(p[3])
            p.size == 5 && p[2] == "tasks" && p[4] == "log" -> taskLog(p[3])
            p.size == 3 && p[2] == "storage" -> storageList(p[1], params["content"])
            p.size == 3 && p[2] == "network" -> network(params["type"])
            p.size == 5 && p[2] == "storage" && p[4] == "content" ->
                when (params["content"]) {
                    "vztmpl" -> vztmpl(p[3])
                    "iso" -> JsonArray(isoList(p[3]))
                    "backup" -> backupList(p[3], params["vmid"]?.toIntOrNull())
                    null -> JsonArray(vztmpl(p[3]) + isoList(p[3]) + backupList(p[3], null))
                    else -> JsonArray(emptyList())
                }
            p.size == 3 && p[2] == "vzdump" -> vzdump(p[1], params)
            p.size >= 4 && (p[2] == "qemu" || p[2] == "lxc") -> guestRoute(method, p, params)
            p.lastOrNull() == "termproxy" -> throw PveApiException(0, "Mode démo : le terminal est simulé localement.")
            else -> throw PveApiException(501, "Mode démo : « $path » n'est pas simulé.")
        }
    }

    private fun guestRoute(method: String, p: List<String>, params: Map<String, String>): JsonElement {
        val g = guests.firstOrNull { it.vmid == p[3].toIntOrNull() } ?: throw PveApiException(404, "Invité introuvable")
        val rest = p.drop(4)
        return when {
            rest == listOf("status", "current") -> guestStatus(g)
            rest == listOf("agent", "network-get-interfaces") -> {
                if (g.status != "running") throw PveApiException(500, "VM ${g.vmid} is not running")
                buildJsonObject { put("result", buildJsonArray {
                    add(buildJsonObject { put("name", "lo"); put("ip-addresses", buildJsonArray { add(buildJsonObject { put("ip-address", "127.0.0.1"); put("prefix", 8) }) }) })
                    add(buildJsonObject { put("name", "eth0"); put("hardware-address", "bc:24:11:4a:${(g.vmid % 100).toString().padStart(2, '0')}:01")
                        put("ip-addresses", buildJsonArray { add(buildJsonObject { put("ip-address", "192.168.1.${g.vmid % 200 + 20}"); put("ip-address-type", "ipv4"); put("prefix", 24) }) }) })
                }) }
            }
            rest == listOf("agent", "get-osinfo") -> buildJsonObject { put("result", buildJsonObject { put("pretty-name", if (g.os.startsWith("win")) "Windows Server 2022 Standard" else "Debian GNU/Linux 13 (trixie)"); put("kernel-release", "6.12.43+deb13-amd64") }) }
            rest == listOf("agent", "get-fsinfo") -> buildJsonObject { put("result", buildJsonArray {
                add(buildJsonObject { put("mountpoint", "/"); put("type", "ext4"); put("total-bytes", g.disk); put("used-bytes", g.disk * 42 / 100) })
            }) }
            rest == listOf("interfaces") -> buildJsonArray {
                add(buildJsonObject { put("name", "lo"); put("inet", "127.0.0.1/8") })
                add(buildJsonObject { put("name", "eth0"); put("hwaddr", "bc:24:11:00:${g.vmid % 100}:02"); put("inet", "192.168.1.${g.vmid % 200 + 20}/24") })
            }
            rest == listOf("config") && method == "PUT" -> {
                val o = configEdits.getOrPut(g.vmid) { mutableMapOf() }
                params.forEach { (k, v) -> if (k != "delete") o[k] = v }
                params["delete"]?.split(',')?.forEach { o[it] = "" }
                val i = guests.indexOf(g)
                guests[i] = g.copy(cores = params["cores"]?.toIntOrNull() ?: g.cores, mem = params["memory"]?.toLongOrNull()?.let { it * 1024 * 1024 } ?: g.mem)
                JsonNull
            }
            rest == listOf("resize") && method == "PUT" -> {
                val add = params["size"]?.trimStart('+')?.trimEnd('G')?.toLongOrNull() ?: 0
                val i = guests.indexOf(g); guests[i] = g.copy(disk = g.disk + add * GB)
                JsonPrimitive(addTask(g.node, "resize", "${g.vmid}"))
            }
            rest == listOf("config") -> guestConfig(guests.first { it.vmid == g.vmid })
            rest == listOf("clone") && method == "POST" -> {
                val id = params["newid"]?.toIntOrNull() ?: throw PveApiException(400, "newid")
                if (guests.any { it.vmid == id }) throw PveApiException(400, "VMID $id déjà utilisé")
                val name = params["name"] ?: params["hostname"] ?: "${g.name}-clone"
                guests.add(g.copy(vmid = id, name = name, node = params["target"] ?: g.node, status = "stopped", template = false, tags = g.tags.replace("template", "")))
                JsonPrimitive(addTask(g.node, if (g.type == "lxc") "vzclone" else "qmclone", "${g.vmid}"))
            }
            rest == listOf("migrate") && method == "POST" -> {
                val target = params["target"] ?: throw PveApiException(400, "target")
                val i = guests.indexOf(g); guests[i] = g.copy(node = target)
                JsonPrimitive(addTask(g.node, if (g.type == "lxc") "vzmigrate" else "qmigrate", "${g.vmid}"))
            }
            rest.size == 2 && rest[0] == "status" && method == "POST" -> {
                if (g.template) throw PveApiException(400, "Un modèle ne peut pas être démarré.")
                g.status = when (rest[1]) {
                    "start", "resume", "reboot" -> "running"
                    "stop", "shutdown" -> "stopped"
                    "suspend" -> "paused"
                    else -> g.status
                }
                JsonPrimitive(addTask(g.node, (if (g.type == "lxc") "vz" else "qm") + rest[1], "${g.vmid}"))
            }
            rest == listOf("snapshot") && method == "GET" -> buildJsonArray {
                snapshots[g.vmid].orEmpty().forEach { s ->
                    add(buildJsonObject {
                        put("name", s.name); put("description", s.description)
                        put("snaptime", s.time); put("vmstate", if (s.vmstate) 1 else 0)
                    })
                }
                add(buildJsonObject { put("name", "current"); put("description", "You are here!") })
            }
            rest == listOf("snapshot") && method == "POST" -> {
                val name = params["snapname"] ?: "snap"
                snapshots.getOrPut(g.vmid) { mutableListOf() }
                    .add(0, Snap(name, params["description"] ?: "", now(), params["vmstate"] == "1"))
                JsonPrimitive(addTask(g.node, "${g.type}snapshot", "${g.vmid}"))
            }
            rest.size == 3 && rest[0] == "snapshot" && rest[2] == "rollback" ->
                JsonPrimitive(addTask(g.node, "${g.type}rollback", "${g.vmid}"))
            rest.size == 2 && rest[0] == "snapshot" && method == "DELETE" -> {
                snapshots[g.vmid]?.removeAll { it.name == rest[1] }
                JsonPrimitive(addTask(g.node, "${g.type}delsnapshot", "${g.vmid}"))
            }
            else -> throw PveApiException(501, "Mode démo : action non simulée.")
        }
    }

    // ------------------------------------------------------------------ réponses

    private fun resources(type: String?): JsonArray = buildJsonArray {
        if (type == null || type == "node") nodes.forEachIndexed { i, n ->
            add(buildJsonObject {
                put("type", "node"); put("id", "node/${n.name}"); put("node", n.name); put("status", "online")
                put("cpu", wave(i, 0.18, 0.08)); put("maxcpu", n.cores)
                put("mem", (n.mem * wave(i + 7, 0.42, 0.05)).toLong()); put("maxmem", n.mem)
                put("disk", (n.root * 0.37).toLong()); put("maxdisk", n.root); put("uptime", now() - boot)
            })
        }
        if (type == null || type == "vm") guests.forEach { g ->
            add(buildJsonObject {
                put("type", g.type); put("id", "${g.type}/${g.vmid}"); put("node", g.node); put("vmid", g.vmid)
                put("name", g.name); put("status", g.status); put("cpu", guestCpu(g)); put("maxcpu", g.cores)
                put("mem", guestMem(g)); put("maxmem", g.mem); put("disk", (g.disk * 0.3).toLong()); put("maxdisk", g.disk)
                put("uptime", if (g.status == "running") now() - boot + g.vmid else 0); put("template", if (g.template) 1 else 0)
                put("tags", g.tags)
            })
        }
        if (type == null || type == "storage") nodes.forEach { n ->
            storages(n.name).forEach { s ->
                add(buildJsonObject {
                    put("type", "storage"); put("id", "storage/${n.name}/${s.first}"); put("node", n.name)
                    put("storage", s.first); put("status", "available"); put("disk", s.third); put("maxdisk", s.fourth)
                })
            }
        }
    }

    private data class Quad(val first: String, val second: String, val third: Long, val fourth: Long, val content: String)

    private fun storages(node: String): List<Quad> = listOf(
        Quad("local", "dir", if (node == "pve-alpha") 37 * GB else 22 * GB, if (node == "pve-alpha") 100 * GB else 60 * GB, "iso,vztmpl,backup"),
        Quad("local-lvm", "lvmthin", if (node == "pve-alpha") 312 * GB else 140 * GB, if (node == "pve-alpha") 800 * GB else 400 * GB, "images,rootdir"),
        Quad("pbs-backup", "pbs", 1210 * GB, 4000 * GB, "backup"),
        Quad("nas-nfs", "nfs", 2650 * GB, 8000 * GB, "iso,backup,images"),
    )

    private fun storageList(node: String, content: String?): JsonArray = JsonArray(
        storages(node).filter { content == null || it.content.split(',').contains(content) }.map { s ->
            buildJsonObject {
                put("storage", s.first); put("type", s.second); put("content", s.content)
                put("active", 1); put("enabled", 1); put("used", s.third); put("total", s.fourth); put("avail", s.fourth - s.third)
            }
        },
    )

    private fun nodeStatus(name: String): JsonObject {
        val n = nodes.firstOrNull { it.name == name } ?: throw PveApiException(404, "Nœud introuvable")
        val i = nodes.indexOf(n)
        return buildJsonObject {
            put("cpu", wave(i, 0.18, 0.08)); put("uptime", now() - boot)
            put("loadavg", buildJsonArray { add(JsonPrimitive("0.%02d".format(40 + i * 20))); add(JsonPrimitive("0.38")); add(JsonPrimitive("0.35")) })
            put("memory", buildJsonObject { put("used", (n.mem * wave(i + 7, 0.42, 0.05)).toLong()); put("total", n.mem); put("free", n.mem / 2) })
            put("swap", buildJsonObject { put("used", 0); put("total", 8 * GB) })
            put("rootfs", buildJsonObject { put("used", (n.root * 0.37).toLong()); put("total", n.root) })
            put("cpuinfo", buildJsonObject { put("model", n.model); put("cpus", n.cores * 2); put("sockets", 1) })
            put("pveversion", "pve-manager/9.1.2/demo")
            put("kversion", "Linux 6.17.2-1-pve")
            put("current-kernel", buildJsonObject { put("release", "6.17.2-1-pve") })
        }
    }

    private fun guestStatus(g: Guest) = buildJsonObject {
        put("vmid", g.vmid); put("name", g.name); put("status", g.status)
        if (g.type == "qemu") put("qmpstatus", g.status)
        put("cpu", guestCpu(g)); put("cpus", g.cores)
        put("mem", guestMem(g)); put("maxmem", g.mem)
        put("disk", (g.disk * 0.3).toLong()); put("maxdisk", g.disk)
        put("uptime", if (g.status == "running") now() - boot + g.vmid else 0)
        put("netin", if (g.status == "running") 380L * 1024 * 1024 + g.vmid * 7_000_000L else 0)
        put("netout", if (g.status == "running") 120L * 1024 * 1024 + g.vmid * 3_000_000L else 0)
        if (g.template) put("template", 1)
    }

    private val configEdits = mutableMapOf<Int, MutableMap<String, String>>()
    private var backupJobOn = true
    private val demoUsers = mutableListOf(
        mutableMapOf("userid" to "root@pam", "enable" to "1", "email" to "admin@demo.local"),
        mutableMapOf("userid" to "leo@pve", "enable" to "1", "firstname" to "Léo"),
        mutableMapOf("userid" to "stagiaire@pve", "enable" to "0", "expire" to "${now() + 30 * 86400}"),
    )
    private val demoTokens = mutableMapOf("root@pam" to mutableListOf("mobile" to "1"), "leo@pve" to mutableListOf<Pair<String, String>>())
    private val demoAcl = mutableListOf(
        mutableMapOf("path" to "/", "roleid" to "Administrator", "type" to "user", "ugid" to "leo@pve", "propagate" to "1"),
        mutableMapOf("path" to "/vms/101", "roleid" to "PVEVMUser", "type" to "user", "ugid" to "stagiaire@pve", "propagate" to "1"),
    )

    private fun access(method: String, p: List<String>, params: Map<String, String>): JsonElement = when {
        p == listOf("users") -> JsonArray(demoUsers.map { u -> buildJsonObject {
            u.forEach { (k, v) -> put(k, if (k == "enable" || k == "expire") JsonPrimitive(v.toLong()) else JsonPrimitive(v)) }
            put("tokens", buildJsonArray { demoTokens[u["userid"]].orEmpty().forEach { (t, ps) -> add(buildJsonObject { put("tokenid", t); put("privsep", ps.toInt()); put("comment", "PVE Mobile") }) } })
        } })
        p.size == 2 && p[0] == "users" && method == "PUT" -> { demoUsers.firstOrNull { it["userid"] == p[1] }?.set("enable", params["enable"] ?: "1"); JsonNull }
        p.size == 4 && p[0] == "users" && p[2] == "token" && method == "POST" -> {
            demoTokens.getOrPut(p[1]) { mutableListOf() }.add(p[3] to (params["privsep"] ?: "1"))
            buildJsonObject { put("full-tokenid", "${p[1]}!${p[3]}"); put("value", java.util.UUID.randomUUID().toString()) }
        }
        p.size == 4 && p[0] == "users" && p[2] == "token" && method == "DELETE" -> { demoTokens[p[1]]?.removeAll { it.first == p[3] }; JsonNull }
        p == listOf("acl") && method == "GET" -> JsonArray(demoAcl.map { a -> buildJsonObject { a.forEach { (k, v) -> put(k, if (k == "propagate") JsonPrimitive(v.toInt()) else JsonPrimitive(v)) } } })
        p == listOf("acl") && method == "PUT" -> {
            val ug = params["users"] ?: params["tokens"] ?: params["groups"] ?: ""
            val type = if (params.containsKey("tokens")) "token" else if (params.containsKey("groups")) "group" else "user"
            if (params["delete"] == "1") demoAcl.removeAll { it["path"] == params["path"] && it["ugid"] == ug && it["roleid"] == params["roles"] }
            else demoAcl.add(mutableMapOf("path" to params["path"]!!, "roleid" to params["roles"]!!, "type" to type, "ugid" to ug, "propagate" to (params["propagate"] ?: "1")))
            JsonNull
        }
        p == listOf("roles") -> JsonArray(listOf("Administrator", "NoAccess", "PVEAdmin", "PVEAuditor", "PVEDatastoreUser", "PVEVMAdmin", "PVEVMUser").map { buildJsonObject { put("roleid", it) } })
        else -> throw PveApiException(501, "Mode démo : /access/${p.joinToString("/")} non simulé.")
    }
    private val wolMacs = mutableMapOf("pve-beta" to "AA:BB:CC:11:22:33")
    private val fwStore = mutableMapOf<String, MutableList<MutableMap<String, String>>>()
    private val fwOpts = mutableMapOf<String, MutableMap<String, String>>()

    private fun firewall(method: String, base: String, rest: List<String>, params: Map<String, String>): JsonElement {
        val rules = fwStore.getOrPut(base) {
            mutableListOf(
                mutableMapOf("type" to "in", "action" to "ACCEPT", "proto" to "tcp", "dport" to "22", "source" to "192.168.1.0/24", "enable" to "1", "comment" to "SSH depuis le LAN"),
                mutableMapOf("type" to "in", "action" to "ACCEPT", "macro" to "HTTPS", "enable" to "1"),
                mutableMapOf("type" to "in", "action" to "DROP", "proto" to "icmp", "enable" to "0"),
            )
        }
        val opts = fwOpts.getOrPut(base) { mutableMapOf("enable" to if (base == "cluster") "1" else "0", "policy_in" to "DROP", "policy_out" to "ACCEPT") }
        return when {
            rest == listOf("options") && method == "GET" -> buildJsonObject { opts.forEach { (k, v) -> put(k, v) } }
            rest == listOf("options") && method == "PUT" -> { opts.putAll(params); JsonNull }
            rest == listOf("rules") && method == "GET" -> JsonArray(rules.mapIndexed { i, r -> buildJsonObject { put("pos", i); r.forEach { (k, v) -> put(k, if (k == "enable") JsonPrimitive(v.toInt()) else JsonPrimitive(v)) } } })
            rest == listOf("rules") && method == "POST" -> { rules.add(0, params.toMutableMap()); JsonNull }
            rest.size == 2 && rest[0] == "rules" -> {
                val i = rest[1].toInt()
                if (method == "DELETE") rules.removeAt(i) else rules[i].putAll(params)
                JsonNull
            }
            else -> throw PveApiException(501, "Mode démo : pare-feu « $rest » non simulé.")
        }
    }

    private fun network(type: String?): JsonArray = JsonArray(listOf(
        buildJsonObject { put("iface", "enp3s0"); put("type", "eth"); put("active", 1); put("autostart", 0) },
        buildJsonObject { put("iface", "enp4s0"); put("type", "eth"); put("active", 0); put("autostart", 0) },
        buildJsonObject { put("iface", "vmbr0"); put("type", "bridge"); put("active", 1); put("autostart", 1); put("cidr", "192.168.1.10/24"); put("gateway", "192.168.1.1"); put("bridge_ports", "enp3s0"); put("bridge_vlan_aware", "1") },
        buildJsonObject { put("iface", "vmbr1"); put("type", "bridge"); put("active", 1); put("autostart", 1); put("cidr", "10.10.0.1/24"); put("bridge_ports", ""); put("comments", "Réseau interne des labs") },
    ).filter { type == null || (type == "any_bridge" && it["type"]?.toString()?.contains("bridge") == true) })

    private fun isoList(storage: String): List<JsonObject> =
        if (storage != "local") emptyList() else listOf("debian-13.1.0-amd64-netinst.iso" to 754L, "ubuntu-24.04.3-live-server-amd64.iso" to 3100L, "virtio-win-0.1.271.iso" to 709L).map { (n, mb) ->
            buildJsonObject { put("volid", "local:iso/$n"); put("content", "iso"); put("format", "iso"); put("size", mb * 1024 * 1024); put("ctime", now() - 30 * 86400) }
        }

    private fun restore(node: String, type: String, params: Map<String, String>): JsonElement {
        val id = params["vmid"]?.toIntOrNull() ?: throw PveApiException(400, "vmid")
        val existing = guests.firstOrNull { it.vmid == id }
        if (existing != null && params["force"] != "1") throw PveApiException(400, "L'ID $id existe déjà")
        if (existing == null) guests.add(Guest(id, "restaure-$id", type, node, if (params["start"] == "1") "running" else "stopped", 2, 2 * GB, 16 * GB, "", "l26"))
        return JsonPrimitive(addTask(node, if (type == "lxc") "vzrestore" else "qmrestore", "$id"))
    }

    private fun createVm(node: String, params: Map<String, String>): JsonElement {
        val id = params["vmid"]?.toIntOrNull() ?: throw PveApiException(400, "vmid")
        if (guests.any { it.vmid == id }) throw PveApiException(400, "VMID $id déjà utilisé")
        val disk = params["scsi0"]?.substringAfter(':')?.substringBefore(',')?.toLongOrNull() ?: 32
        guests.add(Guest(id, params["name"] ?: "vm$id", "qemu", node, if (params["start"] == "1") "running" else "stopped",
            params["cores"]?.toIntOrNull() ?: 2, (params["memory"]?.toLongOrNull() ?: 2048) * 1024 * 1024, disk * GB, "", params["ostype"] ?: "l26"))
        return JsonPrimitive(addTask(node, "qmcreate", "$id"))
    }

    private fun guestConfig(g: Guest): JsonObject {
        val base = baseConfig(g).toMutableMap()
        configEdits[g.vmid]?.forEach { (k, v) -> if (v.isEmpty()) base.remove(k) else base[k] = JsonPrimitive(v) }
        return JsonObject(base)
    }

    private fun baseConfig(g: Guest) = buildJsonObject {
        put("ostype", g.os)
        if (g.type == "lxc") { put("rootfs", "local-lvm:vm-${g.vmid}-disk-0,size=${g.disk / GB}G"); put("swap", "512") }
        else { put("scsi0", "local-lvm:vm-${g.vmid}-disk-0,iothread=1,size=${g.disk / GB}G"); put("sockets", "1"); put("agent", "1") }
        if (g.type == "lxc") put("hostname", g.name) else put("name", g.name)
        put("cores", g.cores); put("memory", g.mem / (1024 * 1024))
        put("net0", if (g.type == "lxc") "name=eth0,bridge=vmbr0,ip=dhcp,type=veth" else "virtio,bridge=vmbr0")
        put("onboot", if (g.status == "running") "1" else "0")
        put("tags", g.tags)
        if (g.notes.isNotEmpty()) put("description", g.notes)
    }

    private fun taskJson(t: Task) = buildJsonObject {
        put("upid", t.upid); put("node", t.node); put("type", t.type); put("id", t.id); put("user", "root@pam")
        put("starttime", t.start); put("endtime", t.end); put("status", t.status)
    }

    private fun taskStatus(upid: String): JsonObject {
        val t = tasks.firstOrNull { it.upid == upid }
        return buildJsonObject {
            put("upid", upid); put("status", "stopped"); put("type", t?.type ?: "task"); put("id", t?.id ?: "")
            put("exitstatus", t?.status ?: "OK"); put("node", t?.node ?: "")
        }
    }

    private fun taskLog(upid: String): JsonArray {
        val t = tasks.firstOrNull { it.upid == upid }
        val lines = when (t?.type) {
            "vzdump" -> listOf(
                "INFO: starting new backup job: vzdump ${t.id} --storage pbs-backup --mode snapshot --compress zstd",
                "INFO: Starting Backup of VM ${t.id}",
                "INFO: creating Proxmox Backup Server archive",
                "INFO: transferred 2.41 GiB in 38 seconds (64.9 MiB/s)",
            ) + if (t.status == "OK") listOf("INFO: Finished Backup of VM ${t.id} (00:00:41)", "TASK OK")
            else listOf("ERROR: backup write data failed: no space left on device", "TASK ERROR: job failed")
            null -> listOf("TASK OK")
            else -> listOf("mode démo : tâche ${t.type} ${t.id} simulée", "TASK OK")
        }
        return JsonArray(lines.mapIndexed { i, s -> buildJsonObject { put("n", i + 1); put("t", s) } })
    }

    private fun backupList(storage: String, vmid: Int?): JsonArray = JsonArray(
        backups.filter { it.storage == storage && (vmid == null || it.vmid == vmid) }.map { b ->
            val g = guests.first { it.vmid == b.vmid }
            val kind = if (g.type == "lxc") "ct" else "vm"
            buildJsonObject {
                put("volid", "$storage:backup/$kind/${b.vmid}/" + java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.ROOT).format(java.util.Date(b.time * 1000)))
                put("size", b.size); put("ctime", b.time); put("notes", b.notes); put("vmid", b.vmid); put("format", "pbs-$kind")
            }
        },
    )

    private fun vzdump(node: String, params: Map<String, String>): JsonElement {
        val vmid = params["vmid"]?.toIntOrNull() ?: return JsonNull
        backups.add(0, Backup(vmid, params["storage"] ?: "pbs-backup", now(), 1500L * 1024 * 1024, params["notes-template"] ?: "Sauvegarde manuelle"))
        return JsonPrimitive(addTask(node, "vzdump", "$vmid"))
    }

    private fun rrd(p: List<String>, timeframe: String): JsonArray {
        val step = when (timeframe) { "day" -> 1200L; "week" -> 8400L; "month" -> 36000L; else -> 60L }
        val isNode = p.size == 3
        val seed = p.getOrNull(3)?.toIntOrNull() ?: p[1].length
        val g = if (isNode) null else guests.firstOrNull { it.vmid == seed }
        val n = nodes.firstOrNull { it.name == p[1] }
        val end = now() / step * step
        return buildJsonArray {
            for (i in 70 downTo 0) {
                val t = end - i * step
                val x = t / step.toDouble()
                val running = g == null || g.status == "running"
                val cpu = if (running) (0.12 + 0.08 * sin(x / 6 + seed) + 0.05 * sin(x / 1.7 + seed * 3)).coerceIn(0.01, 0.95) else 0.0
                add(buildJsonObject {
                    put("time", t); put("cpu", cpu)
                    if (isNode && n != null) {
                        put("memtotal", n.mem); put("memused", (n.mem * (0.4 + 0.05 * sin(x / 9))).toLong())
                        put("loadavg", 0.4 + 0.3 * sin(x / 5))
                    } else if (g != null) {
                        put("maxmem", g.mem); put("mem", if (running) (g.mem * (0.45 + 0.08 * sin(x / 7 + seed))).toLong() else 0L)
                    }
                    put("netin", if (running) 40_000 + 30_000 * (1 + sin(x / 3 + seed)) else 0.0)
                    put("netout", if (running) 12_000 + 9_000 * (1 + sin(x / 4 + seed)) else 0.0)
                })
            }
        }
    }

    private fun aptList(): JsonArray = JsonArray(
        listOf(
            Triple("pve-manager", "9.1.2", "9.1.3"), Triple("proxmox-kernel-6.17", "6.17.2-1", "6.17.4-1"),
            Triple("qemu-server", "9.0.18", "9.0.21"), Triple("openssl", "3.5.1-1", "3.5.1-1+deb13u1"),
        ).map { (pkg, old, new) ->
            buildJsonObject {
                put("Package", pkg); put("OldVersion", old); put("Version", new)
                put("Title", "Mise à jour de $pkg"); put("Origin", if (pkg == "openssl") "Debian" else "Proxmox")
            }
        },
    )

    private fun vztmpl(storage: String): JsonArray =
        if (storage != "local") JsonArray(emptyList()) else JsonArray(
            listOf("debian-13-standard_13.1-2_amd64.tar.zst", "ubuntu-24.04-standard_24.04-2_amd64.tar.zst", "alpine-3.22-default_20250617_amd64.tar.xz")
                .map { buildJsonObject { put("volid", "local:vztmpl/$it"); put("content", "vztmpl"); put("format", "tzst") } },
        )

    private fun createCt(node: String, params: Map<String, String>): JsonElement {
        val id = params["vmid"]?.toIntOrNull() ?: throw PveApiException(400, "vmid")
        if (guests.any { it.vmid == id }) throw PveApiException(400, "VMID $id déjà utilisé")
        val disk = params["rootfs"]?.substringAfter(':')?.toLongOrNull() ?: 8
        guests.add(
            Guest(id, params["hostname"] ?: "ct$id", "lxc", node, if (params["start"] == "1") "running" else "stopped",
                params["cores"]?.toIntOrNull() ?: 1, (params["memory"]?.toLongOrNull() ?: 512) * 1024 * 1024, disk * GB, "", "debian"),
        )
        return JsonPrimitive(addTask(node, "vzcreate", "$id"))
    }

    private val notifStore = mutableMapOf<String, Map<String, String>>()

    private fun notif(method: String, p: List<String>, params: Map<String, String>): JsonElement {
        val kind = when { p[0] == "matchers" -> "m"; p.getOrNull(1) == "webhook" -> "w"; p[0] == "targets" -> "t"; else -> "?" }
        val name = if (kind == "w") p.getOrNull(2) else p.getOrNull(1)
        return when {
            kind == "t" -> if (notifStore.containsKey("w:$name")) JsonNull else throw PveApiException(500, "cible inconnue")
            method == "GET" && name != null -> notifStore["$kind:$name"]?.let { m -> buildJsonObject { m.forEach { (k, v) -> put(k, v) } } }
                ?: throw PveApiException(500, "$name n'existe pas")
            method == "POST" -> { notifStore["$kind:${params["name"]}"] = params; JsonNull }
            method == "PUT" && name != null -> { notifStore["$kind:$name"] = params + ("name" to name); JsonNull }
            method == "DELETE" && name != null -> { notifStore.remove("$kind:$name"); JsonNull }
            else -> JsonNull
        }
    }

    fun catalog(): JsonObject = buildJsonObject {
        put("generated", now())
        put("categories", buildJsonArray { listOf("Media", "Automation", "Monitoring", "Network").forEach { add(buildJsonObject { put("name", it) }) } })
        put("apps", buildJsonArray {
            data class A(val slug: String, val name: String, val cat: String, val desc: String, val port: Int, val cpu: Int, val ram: Int, val disk: Int)
            listOf(
                A("jellyfin", "Jellyfin", "Media", "Serveur multimédia libre : films, séries, musique.", 8096, 2, 2048, 16),
                A("n8n", "n8n", "Automation", "Automatisation de workflows, alternative auto-hébergée à Zapier.", 5678, 2, 2048, 10),
                A("uptimekuma", "Uptime Kuma", "Monitoring", "Supervision de sites et services avec alertes.", 3001, 1, 1024, 4),
                A("adguard", "AdGuard Home", "Network", "Bloqueur de publicités et de traqueurs pour tout le réseau.", 3000, 1, 512, 2),
                A("homeassistant-core", "Home Assistant Core", "Automation", "Domotique : appareils, scènes et automatisations.", 8123, 2, 2048, 8),
                A("grafana", "Grafana", "Monitoring", "Tableaux de bord et graphiques pour tes métriques.", 3000, 1, 512, 2),
            ).forEach { a ->
                add(buildJsonObject {
                    put("key", "cs:${a.slug}"); put("source", "community"); put("slug", a.slug); put("name", a.name)
                    put("description", a.desc); put("type", "lxc"); put("port", a.port); put("quick", true)
                    put("categories", buildJsonArray { add(JsonPrimitive(a.cat)) })
                    put("website", "https://community-scripts.github.io/ProxmoxVE/scripts?id=${a.slug}")
                    put("variants", buildJsonObject {
                        put("default", buildJsonObject {
                            put("script", "ct/${a.slug}.sh")
                            put("resources", buildJsonObject { put("cpu", a.cpu); put("ram", a.ram); put("hdd", a.disk); put("os", "debian") })
                        })
                    })
                })
            }
        })
    }

    fun fakeInstall(name: String) =
        "\u001b[1;33m⚙ Installation de $name (mode démo)\u001b[0m\r\n" +
            "  ✔ Conteneur LXC créé\r\n  ✔ Système mis à jour\r\n  ✔ $name installé\r\n  ✔ Service démarré\r\n" +
            "\u001b[1;32m✔ Terminé\u001b[0m (rien n'a été réellement installé)\r\n\r\n"

    // ------------------------------------------------------------------ terminal simulé

    fun shellBanner(target: String) =
        "\u001b[33mMode démo\u001b[0m : terminal simulé ($target). Tape \u001b[1mhelp\u001b[0m.\r\n\r\n"

    fun shellPrompt(target: String) = "\u001b[1;32mroot@$target\u001b[0m:~# "

    fun shellRun(cmd: String, target: String): String = when (cmd.trim().split(" ").first()) {
        "" -> ""
        "help" -> "Commandes simulées : ls, uptime, df, free, pveversion, qm list, pct list, whoami, clear\r\n"
        "ls" -> "backup  iso  scripts  notes.txt\r\n"
        "whoami" -> "root\r\n"
        "uptime" -> " 14:02:11 up 6 days,  4:00,  1 user,  load average: 0.42, 0.38, 0.35\r\n"
        "free" -> "               total        used        free\r\nMem:            62Gi        26Gi        36Gi\r\nSwap:          8.0Gi          0B       8.0Gi\r\n"
        "df" -> "Filesystem      Size  Used Avail Use% Mounted on\r\n/dev/sda2       100G   37G   63G  37% /\r\n"
        "pveversion" -> "pve-manager/9.1.2/demo (running kernel: 6.17.2-1-pve)\r\n"
        "qm" -> guests.filter { it.type == "qemu" }.joinToString("") { "%6d %-20s %-8s\r\n".format(it.vmid, it.name, it.status) }
        "pct" -> guests.filter { it.type == "lxc" }.joinToString("") { "%6d %-8s %s\r\n".format(it.vmid, it.status, it.name) }
        "clear" -> "\u001b[2J\u001b[H"
        "apt-full-upgrade" -> "Starting system upgrade: apt-get dist-upgrade\r\nThe following packages will be upgraded:\r\n  openssl pve-manager proxmox-kernel-6.17 qemu-server\r\n4 upgraded, 0 newly installed, 0 to remove.\r\n\u001b[33m(mode démo : rien n'est réellement installé)\u001b[0m\r\nYour System is up-to-date\r\n\r\n"
        else -> "${cmd.trim().split(" ").first()}: commande non simulée en mode démo\r\n"
    }
}
