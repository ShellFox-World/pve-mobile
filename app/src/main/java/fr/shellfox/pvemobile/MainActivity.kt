package fr.shellfox.pvemobile

import android.Manifest
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import fr.shellfox.pvemobile.ui.PveTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import fr.shellfox.pvemobile.ui.AppStoreScreen
import fr.shellfox.pvemobile.ui.decodeOpts
import fr.shellfox.pvemobile.ui.LockGate
import fr.shellfox.pvemobile.ui.SettingsScreen
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import fr.shellfox.pvemobile.api.GuestType
import fr.shellfox.pvemobile.ui.ConsoleScreen
import fr.shellfox.pvemobile.ui.TerminalScreen
import fr.shellfox.pvemobile.ui.DashboardScreen
import fr.shellfox.pvemobile.ui.GuestScreen
import fr.shellfox.pvemobile.ui.NodeScreen
import fr.shellfox.pvemobile.ui.ServerEditScreen
import fr.shellfox.pvemobile.ui.ServerListScreen
import fr.shellfox.pvemobile.ui.TaskLogScreen

class MainActivity : FragmentActivity() {
    override fun onNewIntent(intent: android.content.Intent) { super.onNewIntent(intent); handleLink(intent) }

    private fun handleLink(intent: android.content.Intent?) {
        intent?.data?.toString()?.takeIf { it.startsWith("pvemobile://add") }?.let { fr.shellfox.pvemobile.data.QrLink.pending.value = it }
        intent?.data?.takeIf { it.scheme == "pvemobile" && it.host == "open" }?.let { Shortcuts.pendingOpen.value = it }
    }

    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 33) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        handleLink(intent)
        setContent { PveTheme { LockGate { AppNav() } } }
    }
}


private fun enc(s: String) = Uri.encode(s)

@Composable
fun AppNav() {
    val nav = rememberNavController()
    val back: () -> Unit = { nav.popBackStack() }

    val ctx = androidx.compose.ui.platform.LocalContext.current
    val open by Shortcuts.pendingOpen.collectAsState()
    androidx.compose.runtime.LaunchedEffect(Unit) {
        Shortcuts.publishServers(ctx, fr.shellfox.pvemobile.data.ServerStore.get(ctx).servers.value)
    }
    androidx.compose.runtime.LaunchedEffect(open) {
        val u = open ?: return@LaunchedEffect
        Shortcuts.pendingOpen.value = null
        val sid = u.getQueryParameter("sid") ?: return@LaunchedEffect
        if (fr.shellfox.pvemobile.data.ServerStore.get(ctx).get(sid) == null) return@LaunchedEffect
        nav.popBackStack("servers", inclusive = false)
        nav.navigate("server/$sid")
        val vmid = u.getQueryParameter("vmid"); val node = u.getQueryParameter("node"); val type = u.getQueryParameter("type")
        val task = u.getQueryParameter("task")
        if (task != null && node != null) nav.navigate("task/$sid/${enc(node)}/${enc(task)}")
        else if (vmid != null && node != null && type != null) nav.navigate("guest/$sid/${enc(node)}/$type/$vmid")
    }

    NavHost(nav, startDestination = "servers") {
        composable("servers") {
            ServerListScreen(
                onOpen = { nav.navigate("server/$it") },
                onEdit = { id -> nav.navigate(if (id == null) "edit" else "edit?id=$id") },
                onSettings = { nav.navigate("settings") },
                onSearch = { nav.navigate("search") },
                onHealth = { nav.navigate("health") },
                onQr = { link -> fr.shellfox.pvemobile.data.QrLink.pending.value = null; nav.navigate("edit?qr=${enc(link)}") },
            )
        }
        composable("settings") { SettingsScreen(onBack = back) }
        composable("health") {
            fr.shellfox.pvemobile.ui.HealthScreen(
                onBack = back,
                onNode = { sid, n -> nav.navigate("node/$sid/${enc(n)}") },
                onTask = { sid, n, upid -> nav.navigate("task/$sid/${enc(n)}/${enc(upid)}") },
            )
        }
        composable("search") {
            fr.shellfox.pvemobile.ui.SearchScreen(
                onBack = back,
                onGuest = { sid, g -> nav.navigate("guest/$sid/${enc(g.node)}/${g.type}/${g.vmid}") },
                onNode = { sid, n -> nav.navigate("node/$sid/${enc(n)}") },
            )
        }
        composable(
            "edit?id={id}&qr={qr}",
            arguments = listOf(
                navArgument("id") { type = NavType.StringType; nullable = true; defaultValue = null },
                navArgument("qr") { type = NavType.StringType; nullable = true; defaultValue = null },
            ),
        ) {
            ServerEditScreen(it.arguments?.getString("id"), onBack = back, qr = it.arguments?.getString("qr"))
        }
        composable("alerts/{sid}") { e -> fr.shellfox.pvemobile.ui.AlertsScreen(e.arguments!!.getString("sid")!!, onBack = back) }
        composable("server/{sid}") { e ->
            val sid = e.arguments!!.getString("sid")!!
            val ctx = LocalContext.current
            val isPbs = androidx.compose.runtime.remember(sid) { fr.shellfox.pvemobile.data.ServerStore.get(ctx).get(sid)?.isPbs == true }
            if (isPbs) fr.shellfox.pvemobile.ui.PbsScreen(sid, onBack = back, onTask = { t -> nav.navigate("task/$sid/localhost/${enc(t.upid)}") },
                onGroup = { store, type, id -> nav.navigate("pbsgroup/$sid/${enc(store)}/${enc(type)}/${enc(id)}") })
            else DashboardScreen(
                serverId = sid,
                onBack = back,
                onNode = { node -> nav.navigate("node/$sid/${enc(node)}") },
                onGuest = { g -> nav.navigate("guest/$sid/${enc(g.node)}/${g.type}/${g.vmid}") },
                onTask = { t -> nav.navigate("task/$sid/${enc(t.node)}/${enc(t.upid)}") },
                onAlerts = { nav.navigate("alerts/$sid") },
                onAppStore = { node -> nav.navigate("appstore/$sid/${enc(node)}") },
                onCluster = { nav.navigate("cluster/$sid") },
                onScheduler = { nav.navigate("scheduler/$sid") },
                onUsers = { nav.navigate("users/$sid") },
                guestPane = { g, close -> GuestRoute(nav, sid, g.node, g.guestType, g.vmid, close) },
                nodePane = { n, close -> NodeRoute(nav, sid, n, close) },
            )
        }
        composable("node/{sid}/{node}") { e ->
            val sid = e.arguments!!.getString("sid")!!
            val node = e.arguments!!.getString("node")!!
            NodeRoute(nav, sid, node, back)
        }
        composable("storage/{sid}/{node}") { e ->
            val sid = e.arguments!!.getString("sid")!!
            val node = e.arguments!!.getString("node")!!
            fr.shellfox.pvemobile.ui.StorageScreen(sid, node, onBack = back) { upid -> nav.navigate("task/$sid/${enc(node)}/${enc(upid)}") }
        }
        composable(
            "firewall/{sid}?base={base}&label={label}",
            arguments = listOf(navArgument("base") { type = NavType.StringType }, navArgument("label") { type = NavType.StringType }),
        ) { e ->
            val a = e.arguments!!
            fr.shellfox.pvemobile.ui.FirewallScreen(a.getString("sid")!!, a.getString("base")!!, a.getString("label")!!, onBack = back)
        }
        composable("disks/{sid}/{node}") { e -> fr.shellfox.pvemobile.ui.DisksScreen(e.arguments!!.getString("sid")!!, e.arguments!!.getString("node")!!, onBack = back) }
        composable("log/{sid}/{node}") { e -> fr.shellfox.pvemobile.ui.LogScreen(e.arguments!!.getString("sid")!!, e.arguments!!.getString("node")!!, onBack = back) }
        composable("pbsgroup/{sid}/{store}/{type}/{id}") { e ->
            val a = e.arguments!!
            fr.shellfox.pvemobile.ui.PbsGroupScreen(a.getString("sid")!!, a.getString("store")!!, a.getString("type")!!, a.getString("id")!!, onBack = back)
        }
        composable("users/{sid}") { e -> fr.shellfox.pvemobile.ui.UsersScreen(e.arguments!!.getString("sid")!!, onBack = back) }
        composable("cluster/{sid}") { e -> fr.shellfox.pvemobile.ui.ClusterScreen(e.arguments!!.getString("sid")!!, onBack = back) }
        composable("scheduler/{sid}") { e -> fr.shellfox.pvemobile.ui.SchedulerScreen(e.arguments!!.getString("sid")!!, onBack = back) }
        composable("appstore/{sid}/{node}") { e ->
            val sid = e.arguments!!.getString("sid")!!
            val node = e.arguments!!.getString("node")!!
            AppStoreScreen(sid, node, onBack = back) { opts, label ->
                nav.navigate("console/$sid/${enc(node)}/appstore/0?opts=$opts&label=${enc(label)}")
            }
        }
        composable(
            "guest/{sid}/{node}/{type}/{vmid}",
            arguments = listOf(navArgument("vmid") { type = NavType.IntType }),
        ) { e ->
            val a = e.arguments!!
            val sid = a.getString("sid")!!
            val node = a.getString("node")!!
            val type = GuestType.of(a.getString("type"))
            val vmid = a.getInt("vmid")
            GuestRoute(nav, sid, node, type, vmid, back)
        }
        composable("task/{sid}/{node}/{upid}") { e ->
            val a = e.arguments!!
            TaskLogScreen(a.getString("sid")!!, a.getString("node")!!, a.getString("upid")!!, onBack = back)
        }
        composable(
            "console/{sid}/{node}/{kind}/{vmid}?opts={opts}&label={label}",
            arguments = listOf(
                navArgument("vmid") { type = NavType.IntType },
                navArgument("opts") { type = NavType.StringType; nullable = true; defaultValue = null },
                navArgument("label") { type = NavType.StringType; nullable = true; defaultValue = null },
            ),
        ) { e ->
            val a = e.arguments!!
            val kind = a.getString("kind")!!
            if (kind == "kvm") ConsoleScreen(a.getString("sid")!!, a.getString("node")!!, kind, a.getInt("vmid"), onBack = back)
            else TerminalScreen(a.getString("sid")!!, a.getString("node")!!, kind, a.getInt("vmid"), onBack = back,
                cmdOpts = a.getString("opts")?.let(::decodeOpts), label = a.getString("label"))
        }
    }
}


/** Écran d'un nœud avec ses liens de navigation (plein écran ou panneau de droite sur tablette). */
@Composable
private fun NodeRoute(nav: androidx.navigation.NavHostController, sid: String, node: String, back: () -> Unit) {
    NodeScreen(
        serverId = sid, node = node, onBack = back,
        onGuest = { g -> nav.navigate("guest/$sid/${enc(g.node)}/${g.type}/${g.vmid}") },
        onTask = { t -> nav.navigate("task/$sid/${enc(t.node)}/${enc(t.upid)}") },
        onShell = { nav.navigate("console/$sid/${enc(node)}/shell/0") },
        onUpgrade = { nav.navigate("console/$sid/${enc(node)}/upgrade/0") },
        onAppStore = { nav.navigate("appstore/$sid/${enc(node)}") },
        onDisks = { nav.navigate("disks/$sid/${enc(node)}") },
        onLog = { nav.navigate("log/$sid/${enc(node)}") },
        onStorage = { nav.navigate("storage/$sid/${enc(node)}") },
        onFirewall = { nav.navigate("firewall/$sid?base=${enc("/nodes/$node")}&label=${enc(node)}") },
    )
}

/** Écran d'un invité avec ses liens de navigation. */
@Composable
private fun GuestRoute(nav: androidx.navigation.NavHostController, sid: String, node: String, type: GuestType, vmid: Int, back: () -> Unit) {
    GuestScreen(
        serverId = sid, node = node, type = type, vmid = vmid, onBack = back,
        onConsole = { nav.navigate("console/$sid/${enc(node)}/${if (type == GuestType.LXC) "lxc" else "kvm"}/$vmid") },
        onTask = { t -> nav.navigate("task/$sid/${enc(t.node)}/${enc(t.upid)}") },
        onFirewall = { nav.navigate("firewall/$sid?base=${enc("/nodes/$node/${type.api}/$vmid")}&label=${enc("$vmid")}") },
        onSerial = { nav.navigate("console/$sid/${enc(node)}/serial/$vmid") },
    )
}
