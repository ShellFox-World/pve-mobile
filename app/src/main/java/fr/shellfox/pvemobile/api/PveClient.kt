package fr.shellfox.pvemobile.api

import fr.shellfox.pvemobile.tr
import fr.shellfox.pvemobile.I18n
import fr.shellfox.pvemobile.data.AuthMode
import fr.shellfox.pvemobile.data.ServerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class PveApiException(val code: Int, message: String) : Exception(message)
class TfaRequiredException : Exception(tr("Code de double authentification requis"))
class PasswordRequiredException : Exception(tr("Mot de passe requis pour cette action"))

data class Session(val ticket: String, val csrf: String, val username: String, val createdAt: Long) {
    // Un ticket PVE vaut 2 h ; on le renouvelle avant.
    val valid get() = System.currentTimeMillis() - createdAt < 100 * 60 * 1000
}

private data class PendingTfa(val challenge: String, val username: String)

class PveClient(private val server: ServerConfig) {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val http: OkHttpClient = run {
        val tm = PinningTrustManager(server.pinnedSha256)
        OkHttpClient.Builder()
            .sslSocketFactory(tm.socketFactory(), tm)
            .apply {
                // Certificat épinglé : souvent auto-signé, CN = nom du nœud ≠ IP utilisée.
                if (server.pinnedSha256 != null) hostnameVerifier { _, _ -> true }
            }
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    private fun url(path: String, query: Map<String, String> = emptyMap()): HttpUrl {
        val b = "${server.baseUrl}/api2/json$path".toHttpUrl().newBuilder()
        query.forEach { (k, v) -> b.addQueryParameter(k, v) }
        return b.build()
    }

    // ---------- Authentification ----------

    private suspend fun ticketLogin(username: String, password: String): Session {
        val body = FormBody.Builder().add("username", username).add("password", password).build()
        val data = execRaw(Request.Builder().url(url("/access/ticket")).post(body).build(), auth = false).asObj()
        val ticket = data.str("ticket") ?: throw PveApiException(401, tr("Identifiants refusés"))
        if (data.int("NeedTFA") == 1) {
            pendingTfa[server.id] = PendingTfa(ticket, data.str("username") ?: username)
            throw TfaRequiredException()
        }
        return Session(ticket, data.str("CSRFPreventionToken") ?: "", data.str("username") ?: username, System.currentTimeMillis())
            .also { sessions[server.id] = it }
    }

    /** Termine un login 2FA avec un code TOTP (ou "recovery:xxxx"). */
    suspend fun completeTfa(code: String): Session {
        val p = pendingTfa[server.id] ?: throw PveApiException(400, tr("Aucune connexion 2FA en attente"))
        val answer = if (code.contains(":")) code.trim() else "totp:${code.trim()}"
        val body = FormBody.Builder()
            .add("username", p.username)
            .add("tfa-challenge", p.challenge)
            .add("password", answer)
            .build()
        val data = execRaw(Request.Builder().url(url("/access/ticket")).post(body).build(), auth = false).asObj()
        pendingTfa.remove(server.id)
        return Session(
            data.str("ticket") ?: throw PveApiException(401, tr("Code 2FA refusé")),
            data.str("CSRFPreventionToken") ?: "",
            data.str("username") ?: p.username,
            System.currentTimeMillis(),
        ).also { sessions[server.id] = it }
    }

    private suspend fun session(): Session {
        sessions[server.id]?.takeIf { it.valid }?.let { return it }
        if (server.password.isBlank()) throw PasswordRequiredException()
        return ticketLogin(server.username, server.password)
    }

    /**
     * Ticket pour la console web (noVNC / xterm.js) : la console PVE exige un cookie
     * de session, même si l'API est utilisée avec un token.
     */
    suspend fun consoleSession(passwordOverride: String? = null): Session {
        if (server.demo) throw PveApiException(0, tr("Mode démo : la console graphique des VM n'est pas simulée. Le terminal des conteneurs et du nœud, lui, l'est."))
        sessions[server.id]?.takeIf { it.valid }?.let { return it }
        val pwd = passwordOverride?.takeIf { it.isNotBlank() } ?: server.password
        if (pwd.isBlank()) throw PasswordRequiredException()
        return ticketLogin(server.username, pwd)
    }

    private suspend fun authorize(b: Request.Builder, write: Boolean) {
        if (server.authMode == AuthMode.TOKEN) {
            b.header(
                "Authorization",
                if (server.isPbs) "PBSAPIToken=${server.username}!${server.tokenId}:${server.tokenSecret}"
                else "PVEAPIToken=${server.username}!${server.tokenId}=${server.tokenSecret}",
            )
        } else {
            val s = session()
            b.header("Cookie", "${if (server.isPbs) "PBSAuthCookie" else "PVEAuthCookie"}=${URLEncoder.encode(s.ticket, "UTF-8")}")
            if (write) b.header("CSRFPreventionToken", s.csrf)
        }
    }

    // ---------- Requêtes ----------

    private suspend fun execRaw(req: Request, auth: Boolean = true, write: Boolean = false, retry: Boolean = true): JsonElement =
        withContext(Dispatchers.IO) {
            val r = if (auth) req.newBuilder().also { authorize(it, write) }.build() else req
            http.newCall(r).execute().use { resp ->
                if (resp.code == 401 && auth && retry && server.authMode == AuthMode.PASSWORD) {
                    sessions.remove(server.id)
                    return@withContext execRaw(req, auth, write, retry = false)
                }
                parse(resp)
            }
        }

    private fun parse(resp: Response): JsonElement {
        val text = resp.body?.string().orEmpty()
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject
        if (!resp.isSuccessful) {
            val errors = (root?.get("errors") as? JsonObject)
                ?.entries?.joinToString("; ") { (k, v) -> "$k : ${(v as? JsonPrimitive)?.content ?: v}" }
            val msg = listOfNotNull(resp.message.takeIf { it.isNotBlank() }, errors).joinToString(" — ")
            throw PveApiException(resp.code, "HTTP ${resp.code} ${msg.ifBlank { text.take(200) }}")
        }
        return root?.get("data") ?: JsonNull
    }

    suspend fun get(path: String, query: Map<String, String> = emptyMap()): JsonElement =
        if (server.demo) demo("GET", path, query) else execRaw(Request.Builder().url(url(path, query)).get().build())

    suspend fun post(path: String, form: Map<String, String> = emptyMap()): JsonElement {
        if (server.demo) return demo("POST", path, form)
        val body = FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build()
        return execRaw(Request.Builder().url(url(path)).post(body).build(), write = true)
    }

    suspend fun put(path: String, form: Map<String, String> = emptyMap()): JsonElement {
        if (server.demo) return demo("PUT", path, form)
        val body = FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build()
        return execRaw(Request.Builder().url(url(path)).put(body).build(), write = true)
    }

    suspend fun delete(path: String, query: Map<String, String> = emptyMap()): JsonElement =
        if (server.demo) demo("DELETE", path, query) else execRaw(Request.Builder().url(url(path, query)).delete().build(), write = true)

    private suspend fun demo(method: String, path: String, params: Map<String, String>): JsonElement {
        kotlinx.coroutines.delay(if (method == "GET") 150 else 600) // un peu de latence pour que ça ressemble au vrai
        return synchronized(DemoBackend) { DemoBackend.handle(method, path, params) }
    }

    // ---------- Raccourcis métier ----------

    suspend fun version(): String = get("/version").asObj().let { "${if (server.isPbs) "PBS " else ""}${it.str("version")} (${it.str("release")})" }

    // ---------- Proxmox Backup Server ----------

    /** Utilisation des datastores (+ état du dernier GC). */
    suspend fun pbsDatastores(): List<JsonObject> = get("/status/datastore-usage").objects()

    suspend fun pbsGroups(store: String): List<JsonObject> = get("/admin/datastore/$store/groups").objects()

    suspend fun pbsNodeStatus(): JsonObject = get("/nodes/localhost/status").asObj()

    suspend fun pbsTasks(limit: Int = 50): List<PveTask> =
        get("/nodes/localhost/tasks", mapOf("limit" to "$limit")).objects().map { o ->
            PveTask(
                upid = o.str("upid") ?: "", node = "localhost",
                type = o.str("worker_type") ?: "", id = o.str("worker_id") ?: "",
                user = o.str("user") ?: "", status = o.str("status"),
                starttime = o.lng("starttime"), endtime = o.lng("endtime"),
            )
        }

    suspend fun pbsGc(store: String): String = (post("/admin/datastore/$store/gc") as? JsonPrimitive)?.content ?: ""
    suspend fun pbsVerify(store: String): String = (post("/admin/datastore/$store/verify") as? JsonPrimitive)?.content ?: ""

    suspend fun resources(type: String? = null): List<Resource> =
        get("/cluster/resources", type?.let { mapOf("type" to it) } ?: emptyMap()).objects().map(Resource::from)

    suspend fun nodeStatus(node: String): JsonObject = get("/nodes/$node/status").asObj()

    suspend fun nodeCommand(node: String, command: String) = post("/nodes/$node/status", mapOf("command" to command))

    suspend fun guestStatus(node: String, type: GuestType, vmid: Int): JsonObject =
        get("/nodes/$node/${type.api}/$vmid/status/current").asObj()

    suspend fun guestConfig(node: String, type: GuestType, vmid: Int): JsonObject =
        get("/nodes/$node/${type.api}/$vmid/config").asObj()

    /** action : start | stop | shutdown | reboot | suspend | resume */
    suspend fun guestAction(node: String, type: GuestType, vmid: Int, action: String): String =
        (post("/nodes/$node/${type.api}/$vmid/status/$action") as? JsonPrimitive)?.content ?: ""

    suspend fun snapshots(node: String, type: GuestType, vmid: Int): List<Snapshot> =
        get("/nodes/$node/${type.api}/$vmid/snapshot").objects().map(Snapshot::from).filter { it.name != "current" }
            .sortedByDescending { it.snaptime }

    suspend fun createSnapshot(node: String, type: GuestType, vmid: Int, name: String, description: String, vmstate: Boolean) =
        post(
            "/nodes/$node/${type.api}/$vmid/snapshot",
            buildMap {
                put("snapname", name)
                if (description.isNotBlank()) put("description", description)
                if (vmstate && type == GuestType.QEMU) put("vmstate", "1")
            },
        )

    suspend fun rollbackSnapshot(node: String, type: GuestType, vmid: Int, name: String) =
        post("/nodes/$node/${type.api}/$vmid/snapshot/$name/rollback")

    suspend fun deleteSnapshot(node: String, type: GuestType, vmid: Int, name: String) =
        delete("/nodes/$node/${type.api}/$vmid/snapshot/$name")

    suspend fun storages(node: String, content: String? = null): List<StorageInfo> =
        get("/nodes/$node/storage", content?.let { mapOf("content" to it) } ?: emptyMap()).objects().map(StorageInfo::from)

    suspend fun backups(node: String, vmid: Int): List<BackupFile> =
        storages(node, "backup").filter { it.active }.flatMap { st ->
            runCatching {
                get("/nodes/$node/storage/${st.storage}/content", mapOf("content" to "backup", "vmid" to vmid.toString()))
                    .objects().map { BackupFile.from(it, st.storage) }
            }.getOrDefault(emptyList())
        }.sortedByDescending { it.ctime }

    suspend fun backupNow(node: String, vmid: Int, storage: String, mode: String, notes: String): String =
        (post(
            "/nodes/$node/vzdump",
            buildMap {
                put("vmid", vmid.toString())
                put("storage", storage)
                put("mode", mode)
                put("compress", "zstd")
                if (notes.isNotBlank()) put("notes-template", notes)
            },
        ) as? JsonPrimitive)?.content ?: ""

    /** Historique (RRD). path : "/nodes/{n}" ou "/nodes/{n}/{qemu|lxc}/{vmid}" ; timeframe : hour | day | week | month */
    suspend fun rrd(path: String, timeframe: String): List<JsonObject> =
        get("$path/rrddata", mapOf("timeframe" to timeframe, "cf" to "AVERAGE")).objects()

    // ---------- Création, clonage, migration ----------

    suspend fun nextId(): Int = (get("/cluster/nextid") as JsonPrimitive).content.toInt()

    /** Clone une VM ou un conteneur (souvent un modèle). Renvoie l'UPID. */
    suspend fun clone(node: String, type: GuestType, vmid: Int, newId: Int, name: String, full: Boolean, target: String?): String =
        (post("/nodes/$node/${type.api}/$vmid/clone", buildMap {
            put("newid", newId.toString())
            if (name.isNotBlank()) put(if (type == GuestType.LXC) "hostname" else "name", name)
            put("full", if (full) "1" else "0")
            if (target != null && target != node) put("target", target)
        }) as? JsonPrimitive)?.content ?: ""

    /** Migre vers un autre nœud. online : à chaud (VM) / redémarrage auto (CT) si l'invité tourne. */
    suspend fun migrate(node: String, type: GuestType, vmid: Int, target: String, running: Boolean): String =
        (post("/nodes/$node/${type.api}/$vmid/migrate", buildMap {
            put("target", target)
            if (running) { if (type == GuestType.QEMU) put("online", "1") else put("restart", "1") }
        }) as? JsonPrimitive)?.content ?: ""

    /** Modèles de conteneurs (vztmpl) disponibles sur un nœud : volid → libellé. */
    suspend fun ctTemplates(node: String): List<String> =
        storages(node, "vztmpl").filter { it.active }.flatMap { st ->
            runCatching { get("/nodes/$node/storage/${st.storage}/content", mapOf("content" to "vztmpl")).objects().mapNotNull { it.str("volid") } }
                .getOrDefault(emptyList())
        }.sorted()

    suspend fun createLxc(node: String, params: Map<String, String>): String =
        (post("/nodes/$node/lxc", params) as? JsonPrimitive)?.content ?: ""

    /** Catalogue de l'addon App Store (fichier statique servi par pveproxy). null si l'addon n'est pas installé. */
    suspend fun appStoreCatalog(): JsonObject? {
        if (server.demo) return synchronized(DemoBackend) { DemoBackend.catalog() }
        return withContext(Dispatchers.IO) {
            val req = Request.Builder().url(server.baseUrl + "/pve2/js/pve-appstore-catalog.json").get().build()
            http.newCall(req).execute().use { r ->
                when {
                    r.code == 404 -> null
                    !r.isSuccessful -> throw PveApiException(r.code, "HTTP ${r.code}")
                    else -> json.parseToJsonElement(r.body!!.string()) as? JsonObject
                }
            }
        }
    }

    // ---------- Alertes instantanées (notifications Proxmox → ntfy) ----------

    /** Cible webhook créée par l'appli, ou null. Demande PVE 8.3+ (cibles webhook). */
    suspend fun ntfyTarget(): JsonObject? = runCatching { get("/cluster/notifications/endpoints/webhook/$NTFY_TARGET").asObj() }
        .getOrElse { e -> if (e is PveApiException && (e.code == 500 || e.code == 404)) null else throw e }

    suspend fun ntfyMatcher(): JsonObject? = runCatching { get("/cluster/notifications/matchers/$NTFY_TARGET").asObj() }.getOrNull()

    /**
     * Crée ou met à jour la cible webhook (JSON publié à la racine du serveur ntfy) et la règle
     * qui lui envoie les notifications de la sévérité voulue.
     */
    suspend fun setupNtfy(ntfyServer: String, topic: String, severities: List<String>) {
        val body = """{"topic":"$topic","title":"{{ escape title }}","message":"{{ escape message }}","tags":["{{ severity }}"]}"""
        val b64 = java.util.Base64.getEncoder().encodeToString(body.toByteArray())
        val target = mapOf(
            "url" to ntfyServer.trimEnd('/') + "/", "method" to "post", "body" to b64,
            "comment" to "PVE Mobile — alertes instantanées",
        )
        if (ntfyTarget() == null) post("/cluster/notifications/endpoints/webhook", target + ("name" to NTFY_TARGET))
        else put("/cluster/notifications/endpoints/webhook/$NTFY_TARGET", target)
        val matcher = mapOf(
            "target" to NTFY_TARGET, "match-severity" to severities.joinToString(","), "mode" to "all",
            "comment" to "PVE Mobile — alertes instantanées",
        )
        if (ntfyMatcher() == null) post("/cluster/notifications/matchers", matcher + ("name" to NTFY_TARGET))
        else put("/cluster/notifications/matchers/$NTFY_TARGET", matcher)
    }

    suspend fun testNtfy() { post("/cluster/notifications/targets/$NTFY_TARGET/test") }

    suspend fun removeNtfy() {
        runCatching { delete("/cluster/notifications/matchers/$NTFY_TARGET") }
        delete("/cluster/notifications/endpoints/webhook/$NTFY_TARGET")
    }

    /** Paquets en attente de mise à jour sur un nœud (cache apt de Proxmox). */
    suspend fun aptUpdates(node: String): List<JsonObject> = get("/nodes/$node/apt/update").objects()

    /** Rafraîchit la liste des paquets (apt update), renvoie l'UPID de la tâche. */
    suspend fun aptRefresh(node: String): String = (post("/nodes/$node/apt/update") as? JsonPrimitive)?.content ?: ""

    suspend fun clusterTasks(): List<PveTask> =
        get("/cluster/tasks").objects().map(PveTask::from).sortedByDescending { it.starttime }

    suspend fun nodeTasks(node: String, vmid: Int? = null, limit: Int = 50): List<PveTask> =
        get("/nodes/$node/tasks", buildMap {
            put("limit", limit.toString())
            vmid?.let { put("vmid", it.toString()) }
        }).objects().map(PveTask::from)

    suspend fun taskStatus(node: String, upid: String): JsonObject =
        get("/nodes/$node/tasks/${enc(upid)}/status").asObj()

    suspend fun taskLog(node: String, upid: String): List<String> =
        get("/nodes/$node/tasks/${enc(upid)}/log", mapOf("limit" to "5000")).objects().map { it.str("t") ?: "" }



    // ---------- Terminal (termproxy + websocket) ----------

    data class TermTicket(val port: Int, val ticket: String, val user: String)

    /** path : "/nodes/{node}" (shell du nœud) ou "/nodes/{node}/lxc/{vmid}" */
    suspend fun termProxy(path: String, cmd: String? = null, cmdOpts: String? = null, extra: Map<String, String> = emptyMap()): TermTicket {
        val form = buildMap { cmd?.let { put("cmd", it) }; cmdOpts?.let { put("cmd-opts", it) }; putAll(extra) }
        val d = post("$path/termproxy", form).asObj()
        return TermTicket(d.str("port")!!.toInt(), d.str("ticket")!!, d.str("user") ?: server.username)
    }

    /**
     * WebSocket ouvert par l'appli pour le compte de la console noVNC (WebView) : passe par notre
     * client OkHttp, donc par le certificat épinglé, ce que la WebView ne sait pas faire pour un wss.
     */
    fun openConsoleSocket(wsUrl: String, ticket: String, protocol: String?, listener: okhttp3.WebSocketListener): okhttp3.WebSocket {
        val b = Request.Builder().url(wsUrl.replaceFirst("wss://", "https://"))
            .header("Cookie", "${if (server.isPbs) "PBSAuthCookie" else "PVEAuthCookie"}=${URLEncoder.encode(ticket, "UTF-8")}")
        if (!protocol.isNullOrBlank()) b.header("Sec-WebSocket-Protocol", protocol)
        val ws = http.newBuilder().readTimeout(0, TimeUnit.MILLISECONDS).pingInterval(25, TimeUnit.SECONDS).build()
        return ws.newWebSocket(b.build(), listener)
    }

    suspend fun openTerminal(path: String, t: TermTicket, listener: okhttp3.WebSocketListener): okhttp3.WebSocket {
        val u = url("$path/vncwebsocket", mapOf("port" to t.port.toString(), "vncticket" to t.ticket))
        val wsUrl = u.toString().replaceFirst("https://", "wss://")
        val b = Request.Builder().url(wsUrl)
        authorize(b, write = false)
        val ws = http.newBuilder().readTimeout(0, TimeUnit.MILLISECONDS).pingInterval(25, TimeUnit.SECONDS).build()
        return withContext(Dispatchers.IO) { ws.newWebSocket(b.build(), listener) }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    companion object {
        private val sessions = ConcurrentHashMap<String, Session>()
        private val pendingTfa = ConcurrentHashMap<String, PendingTfa>()
        const val NTFY_TARGET = "pvemobile-ntfy"
        fun forget(serverId: String) { sessions.remove(serverId); pendingTfa.remove(serverId) }
        fun cachedSession(serverId: String): Session? = sessions[serverId]?.takeIf { it.valid }
    }
}
