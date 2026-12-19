package fr.shellfox.pvemobile.ui

import android.util.Base64
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.shellfox.pvemobile.api.PveClient
import fr.shellfox.pvemobile.api.int
import fr.shellfox.pvemobile.api.obj
import fr.shellfox.pvemobile.api.objects
import fr.shellfox.pvemobile.api.str
import fr.shellfox.pvemobile.tr
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Une appli du catalogue de l'addon pve-appstore. */
data class StoreApp(
    val key: String,
    val name: String,
    val description: String,
    val type: String,
    val categories: List<String>,
    val local: Boolean,
    val hasFields: Boolean,
    val variants: Map<String, JsonObject>,
    val port: Int,
    val privileged: Boolean,
    val website: String?,
) {
    companion object {
        fun of(o: JsonObject): StoreApp? {
            val key = o.str("key") ?: return null
            return StoreApp(
                key = key,
                name = o.str("name") ?: key,
                description = o.str("description").orEmpty(),
                type = o.str("type") ?: "lxc",
                categories = (o["categories"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull },
                local = o.str("source") == "local",
                hasFields = ((o["fields"] as? JsonArray)?.size ?: 0) > 0,
                variants = o.obj("variants")?.mapNotNull { (k, v) -> (v as? JsonObject)?.let { k to it } }?.toMap().orEmpty(),
                port = o.int("port"),
                privileged = o["privileged"]?.let { (it as? JsonPrimitive)?.contentOrNull } == "true",
                website = o.str("website"),
            )
        }
    }
}

/** cmd-opts de termproxy : arguments séparés par \0, transportés en base64url dans la route. */
fun encodeOpts(opts: List<String>): String =
    Base64.encodeToString(opts.joinToString("\u0000").toByteArray(), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

fun decodeOpts(b64: String): String = String(Base64.decode(b64, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING))

private fun b64url(s: String) = Base64.encodeToString(s.toByteArray(), Base64.URL_SAFE or Base64.NO_WRAP)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AppStoreScreen(serverId: String, node: String, onBack: () -> Unit, onInstall: (opts: String, label: String) -> Unit) {
    val server = rememberServer(serverId) ?: return
    val client = remember(server) { PveClient(server) }
    val state = rememberLoader(server) {
        val cat = client.appStoreCatalog()
        cat?.let { c -> (c["apps"] as? JsonArray).objects().mapNotNull(StoreApp::of).sortedBy { it.name.lowercase() } }
    }
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<StoreApp?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(tr("App Store · %s", node)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Retour")) } },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.error?.let { ErrorPanel(it, server) { state.refresh() }; return@Column }
            if (!state.loading && state.data == null && state.error == null) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(tr("L'addon App Store n'est pas installé sur ce serveur."), style = MaterialTheme.typography.titleMedium)
                    Text(tr("Il ajoute à Proxmox un catalogue de plus de 800 applis prêtes à installer (scripts community-scripts et scripts maison). Pour l'installer, lance dans le shell du nœud :"))
                    Text(
                        "curl -fsSL https://github.com/ShellFox-World/pve-appstore/archive/refs/heads/main.tar.gz | tar xz\nbash pve-appstore-main/install.sh",
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(10.dp),
                    )
                }
                return@Column
            }
            val apps = state.data.orEmpty()
            val cats = remember(apps) {
                apps.flatMap { it.categories }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
            }
            OutlinedTextField(
                query, { query = it },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                placeholder = { Text(tr("Rechercher parmi %d applis", apps.size)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            )
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = category == null, onClick = { category = null }, label = { Text(tr("Toutes")) })
                cats.forEach { c -> FilterChip(selected = category == c, onClick = { category = if (category == c) null else c }, label = { Text(c) }) }
            }
            val q = query.trim().lowercase()
            val shown = apps.filter { a ->
                (category == null || category in a.categories) &&
                    (q.isEmpty() || a.name.lowercase().contains(q) || a.description.lowercase().contains(q))
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(shown, key = { it.key }) { a ->
                    Row(
                        Modifier.fillMaxWidth().clickable { selected = a }.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) { Text(a.name.take(1).uppercase(), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer) }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(a.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                Spacer(Modifier.width(6.dp))
                                Text(if (a.local) tr("maison") else a.type.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                            Text(a.description, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    HorizontalDivider()
                }
                if (shown.isEmpty() && apps.isNotEmpty()) item { Text(tr("Aucune appli ne correspond."), Modifier.padding(20.dp)) }
            }
        }
    }

    selected?.let { app ->
        InstallDialog(client, node, app, onDismiss = { selected = null }) { opts ->
            selected = null
            onInstall(encodeOpts(opts), app.name)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InstallDialog(client: PveClient, node: String, app: StoreApp, onDismiss: () -> Unit, onConfirm: (List<String>) -> Unit) {
    val info = rememberLoader(node, app.key) {
        val st = runCatching { client.storages(node, "rootdir").filter { it.active }.map { it.storage } }.getOrDefault(emptyList())
        val br = runCatching {
            client.get("/nodes/$node/network", mapOf("type" to "any_bridge")).objects().mapNotNull { it.str("iface") }.sorted()
        }.getOrDefault(emptyList())
        val id = runCatching { client.nextId() }.getOrNull()
        Triple(st, br.ifEmpty { listOf("vmbr0") }, id)
    }
    val variantNames = app.variants.keys.toList()
    var variant by remember { mutableStateOf(variantNames.firstOrNull() ?: "default") }
    val res = app.variants[variant]?.obj("resources")
    var hostname by remember(app.key) { mutableStateOf(app.key.substringAfter(':').replace(Regex("[^a-zA-Z0-9-]"), "-").take(40)) }
    var cpu by remember(variant) { mutableStateOf(res?.int("cpu")?.takeIf { it > 0 }?.toString() ?: "1") }
    var ram by remember(variant) { mutableStateOf(res?.int("ram")?.takeIf { it > 0 }?.toString() ?: "1024") }
    var disk by remember(variant) { mutableStateOf(res?.int("hdd")?.takeIf { it > 0 }?.toString() ?: "4") }
    var ctid by remember { mutableStateOf("") }
    var storage by remember { mutableStateOf("") }
    var bridge by remember { mutableStateOf("") }
    var dhcp by remember { mutableStateOf(true) }
    var ip by remember { mutableStateOf("") }
    var gw by remember { mutableStateOf("") }
    var vlan by remember { mutableStateOf("") }
    var unpriv by remember { mutableStateOf(!app.privileged) }
    var pw by remember { mutableStateOf("") }
    info.data?.let { (st, br, id) ->
        if (storage.isEmpty()) storage = st.firstOrNull { it == "local-lvm" } ?: st.firstOrNull().orEmpty()
        if (bridge.isEmpty()) bridge = br.first()
        if (ctid.isEmpty() && id != null) ctid = id.toString()
    }
    // Scripts maison avec formulaire : on passe par le mode terminal (questions interactives).
    val quick = !app.hasFields
    val hostOk = Regex("[a-zA-Z0-9]([a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?").matches(hostname)
    val numOk = listOf(cpu, ram, disk).all { it.toIntOrNull()?.let { n -> n > 0 } == true }
    val netOk = dhcp || (Regex("""\d{1,3}(\.\d{1,3}){3}/\d{1,2}""").matches(ip) && (gw.isBlank() || Regex("""\d{1,3}(\.\d{1,3}){3}""").matches(gw)))
    val valid = !quick || (hostOk && numOk && netOk && (vlan.isBlank() || vlan.toIntOrNull() != null) && (ctid.isBlank() || ctid.toIntOrNull()?.let { it >= 100 } == true))

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(app.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(app.description, style = MaterialTheme.typography.bodySmall)
                if (app.categories.isNotEmpty()) Text(app.categories.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                if (app.port > 0) Text(tr("Port web : %d", app.port), style = MaterialTheme.typography.labelSmall)
                if (!quick) {
                    Text(tr("Ce script maison pose ses questions dans le terminal : l'installation s'ouvre en mode interactif."), style = MaterialTheme.typography.bodySmall)
                    return@Column
                }
                if (app.type != "lxc") Text(tr("Cette appli crée une VM : les réglages ci-dessous servent de valeurs par défaut au script."), style = MaterialTheme.typography.bodySmall)
                if (variantNames.size > 1) {
                    Text(tr("Variante"), style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        variantNames.forEach { v -> FilterChip(selected = variant == v, onClick = { variant = v }, label = { Text(v) }) }
                    }
                }
                OutlinedTextField(hostname, { hostname = it.trim() }, label = { Text(tr("Nom d'hôte")) }, isError = !hostOk, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NumField(ctid, { ctid = it }, "ID", Modifier.weight(1f))
                    NumField(cpu, { cpu = it }, "CPU", Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NumField(ram, { ram = it }, tr("RAM (Mo)"), Modifier.weight(1f))
                    NumField(disk, { disk = it }, tr("Disque (Go)"), Modifier.weight(1f))
                }
                info.data?.let { (st, br, _) ->
                    if (st.isNotEmpty()) {
                        Text(tr("Stockage"), style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            st.forEach { s -> FilterChip(selected = storage == s, onClick = { storage = s }, label = { Text(s) }) }
                        }
                    }
                    Text(tr("Pont réseau"), style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        br.forEach { b -> FilterChip(selected = bridge == b, onClick = { bridge = b }, label = { Text(b) }) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = dhcp, onClick = { dhcp = true }, label = { Text("DHCP") })
                    FilterChip(selected = !dhcp, onClick = { dhcp = false }, label = { Text(tr("IP fixe")) })
                }
                if (!dhcp) {
                    OutlinedTextField(ip, { ip = it.trim() }, label = { Text(tr("IP/CIDR (ex. 192.168.1.50/24)")) }, isError = !netOk, singleLine = true)
                    OutlinedTextField(gw, { gw = it.trim() }, label = { Text(tr("Passerelle")) }, singleLine = true)
                }
                NumField(vlan, { vlan = it }, tr("VLAN (facultatif)"), Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(unpriv, { unpriv = it }); Text(tr("Conteneur non privilégié"))
                }
                PasswordField(pw, { pw = it }, tr("Mot de passe root (facultatif)"))
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                if (!quick) { onConfirm(listOf("install", app.key, "terminal")); return@TextButton }
                val o = mutableListOf("install", app.key, "quick", "variant=$variant")
                fun add(k: String, v: String) { if (v.isNotBlank()) o += "$k=$v" }
                add("hostname", hostname); add("ctid", ctid); add("cpu", cpu); add("ram", ram); add("disk", disk)
                add("storage", storage); add("brg", bridge)
                if (dhcp) add("net", "dhcp") else { add("net", ip); add("gw", gw) }
                add("vlan", vlan); add("unpriv", if (unpriv) "1" else "0")
                if (pw.isNotEmpty()) add("pw", b64url(pw))
                onConfirm(o)
            }) { Text(tr("Installer")) }
        },
        dismissButton = {
            Row {
                if (quick) TextButton(onClick = { onConfirm(listOf("install", app.key, "terminal")) }) { Text(tr("Mode avancé")) }
                TextButton(onClick = onDismiss) { Text(tr("Annuler")) }
            }
        },
    )
}

@Composable
fun NumField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value, { v -> onChange(v.filter(Char::isDigit).take(9)) },
        label = { Text(label) }, singleLine = true, modifier = modifier,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    )
}
