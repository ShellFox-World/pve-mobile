package fr.shellfox.pvemobile.ui

import fr.shellfox.pvemobile.tr
import fr.shellfox.pvemobile.I18n
import android.annotation.SuppressLint
import android.util.Base64
import android.view.inputmethod.InputMethodManager
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import fr.shellfox.pvemobile.api.PveClient
import kotlinx.coroutines.launch
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString

/**
 * Terminal natif : l'appli ouvre elle-même le termproxy de Proxmox (websocket) et affiche
 * le flux dans un xterm.js embarqué. Pas de page web de Proxmox, pas de cookie : le token API suffit.
 * kind : "lxc" (console d'un conteneur), "shell" (shell du nœud) ou "upgrade" (mise à jour du nœud).
 */
@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TerminalScreen(serverId: String, node: String, kind: String, vmid: Int, onBack: () -> Unit, cmdOpts: String? = null, label: String? = null) {
    val server = rememberServer(serverId) ?: return
    val client = remember(server) { PveClient(server) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val path = when (kind) { "lxc" -> "/nodes/$node/lxc/$vmid"; "serial" -> "/nodes/$node/qemu/$vmid"; else -> "/nodes/$node" }
    val title = when (kind) {
        "lxc" -> tr("Console %s", vmid); "upgrade" -> tr("Mise à jour de %s", node); "serial" -> tr("Console série %s", vmid)
        "appstore" -> tr("Installation : %s", label ?: ""); else -> tr("Shell %s", node)
    }

    var status by remember { mutableStateOf(tr("Connexion…")) }
    var error by remember { mutableStateOf<String?>(null) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var socket by remember { mutableStateOf<WebSocket?>(null) }
    var size by remember { mutableStateOf(80 to 24) }
    var ctrl by remember { mutableStateOf(false) }
    var generation by remember { mutableIntStateOf(0) }

    fun js(code: String) { webView?.post { webView?.evaluateJavascript(code, null) } }
    fun writeBytes(b: ByteArray) { js("termWrite('${Base64.encodeToString(b, Base64.NO_WRAP)}')") }
    fun writeText(s: String) { writeBytes(s.toByteArray()) }

    val live = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    val cmdFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var sent by remember { mutableIntStateOf(0) }
    var received by remember { mutableIntStateOf(0) }
    var sendFailed by remember { mutableStateOf(false) }
    val demoLine = remember { StringBuilder() }
    val target = if (kind == "lxc") "ct$vmid" else node

    fun send(data: String) {
        if (server.demo) {
            if (data.startsWith("\u001b")) return // flèches, Échap : sans effet dans le shell simulé
            for (ch in data) when (ch) {
                '\r' -> {
                    val out = fr.shellfox.pvemobile.api.DemoBackend.shellRun(demoLine.toString(), target)
                    demoLine.clear()
                    writeText("\r\n" + out + fr.shellfox.pvemobile.api.DemoBackend.shellPrompt(target))
                }
                '\u007f' -> if (demoLine.isNotEmpty()) { demoLine.deleteCharAt(demoLine.length - 1); writeText("\b \b") }
                '\u0003' -> { demoLine.clear(); writeText("^C\r\n" + fr.shellfox.pvemobile.api.DemoBackend.shellPrompt(target)) }
                else -> if (ch >= ' ') { demoLine.append(ch); writeText(ch.toString()) }
            }
            return
        }
        val ws = socket
        if (ws == null || !live.get()) { sendFailed = true; return }
        val bytes = data.toByteArray(Charsets.UTF_8).size
        if (ws.send("0:$bytes:$data")) sent += bytes else sendFailed = true
    }

    fun connect() {
        if (server.demo) {
            status = tr("Mode démo"); live.set(true)
            writeText(
                fr.shellfox.pvemobile.api.DemoBackend.shellBanner(target) +
                    (if (kind == "upgrade") fr.shellfox.pvemobile.api.DemoBackend.shellRun("apt-full-upgrade", target) else "") +
                    (if (kind == "appstore") fr.shellfox.pvemobile.api.DemoBackend.fakeInstall(label ?: "") else "") +
                    fr.shellfox.pvemobile.api.DemoBackend.shellPrompt(target),
            )
            js("termFocus()")
            return
        }
        error = null; status = tr("Connexion…"); live.set(false)
        socket?.close(1000, null)
        scope.launch {
            try {
                val t = when (kind) {
                    "upgrade" -> client.termProxy(path, "upgrade")
                    "appstore" -> client.termProxy(path, "appstore", cmdOpts)
                    "serial" -> client.termProxy(path, extra = mapOf("serial" to "serial0"))
                    else -> client.termProxy(path)
                }
                socket = client.openTerminal(path, t, object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        webSocket.send("${t.user}:${t.ticket}\n")
                    }
                    override fun onMessage(webSocket: WebSocket, bytes: ByteString) = onData(webSocket, bytes.toByteArray())
                    override fun onMessage(webSocket: WebSocket, text: String) = onData(webSocket, text.toByteArray())
                    private fun onData(webSocket: WebSocket, b: ByteArray) {
                        if (!live.get()) {
                            if (b.size >= 2 && b[0] == 'O'.code.toByte() && b[1] == 'K'.code.toByte()) {
                                live.set(true)
                                status = tr("Connecté")
                                webSocket.send("1:${size.first}:${size.second}:")
                                if (b.size > 2) writeBytes(b.copyOfRange(2, b.size))
                                js("termFocus()")
                            } else {
                                error = tr("Refusé par Proxmox : %s", String(b).take(120))
                                webSocket.close(1000, null)
                            }
                            return
                        }
                        received += b.size
                        writeBytes(b)
                    }
                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        status = tr("Déconnecté"); live.set(false)
                        writeText("\r\n\u001b[33m[" + tr("session terminée") + "]\u001b[0m\r\n")
                    }
                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        live.set(false); status = tr("Déconnecté")
                        error = when (response?.code) {
                            401, 403 -> tr("Accès refusé (%d). Le shell du nœud exige root@pam ; la console d'un conteneur exige le droit VM.Console.", response.code)
                            else -> tr("Connexion perdue : %s", t.message ?: t.javaClass.simpleName)
                        }
                    }
                })
            } catch (e: Throwable) {
                status = tr("Erreur")
                error = e.message ?: e.javaClass.simpleName
            }
        }
    }

    DisposableEffect(Unit) { onDispose { socket?.close(1000, null); webView?.destroy() } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(title)
                        Text(
                            status + (if (sendFailed) tr(" · envoi impossible") else ""),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Retour")) } },
                actions = {
                    IconButton(onClick = { runCatching { cmdFocus.requestFocus() }; keyboard?.show() }) { Icon(Icons.Default.Keyboard, tr("Clavier")) }
                    IconButton(onClick = { js("term.reset()"); generation++; connect() }) { Icon(Icons.Default.Refresh, tr("Reconnecter")) }
                },
            )
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).imePadding()) {
            error?.let { Text(it, color = Red, modifier = Modifier.padding(12.dp)) }
            AndroidView(
                modifier = Modifier.weight(1f).fillMaxWidth()
                    .onSizeChanged { if (it.height > 0) js("termFit()") },
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.allowFileAccess = false
                        settings.textZoom = 100 // la taille de police système fausserait la largeur du terminal
                        setBackgroundColor(android.graphics.Color.rgb(13, 15, 20))
                        isFocusable = true
                        isFocusableInTouchMode = true
                        addJavascriptInterface(object {
                            @JavascriptInterface fun tap() { post { runCatching { cmdFocus.requestFocus() }; keyboard?.show() } }
                            @JavascriptInterface fun ready(cols: Int, rows: Int) { size = cols to rows; post { connect() } }
                            @JavascriptInterface fun input(data: String) {
                                val d = if (ctrl && data.length == 1 && data[0].isLetter()) {
                                    ctrl = false; (data[0].uppercaseChar().code - 64).toChar().toString()
                                } else data
                                send(d)
                            }
                            @JavascriptInterface fun resize(cols: Int, rows: Int) {
                                size = cols to rows
                                if (live.get()) socket?.send("1:$cols:$rows:")
                            }
                        }, "Android")
                        webViewClient = WebViewClient()
                        loadUrl("file:///android_asset/term/index.html")
                        webView = this
                    }
                },
            )
            // Champ de commande natif : fiable avec tous les claviers Android (Gboard, SwiftKey…)
            var cmd by remember { mutableStateOf("") }
            fun sendCmd() { send(cmd + "\r"); cmd = "" }
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp, top = 6.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                OutlinedTextField(
                    value = cmd,
                    onValueChange = { cmd = it },
                    modifier = Modifier.weight(1f).focusRequester(cmdFocus),
                    singleLine = true,
                    placeholder = { Text(tr("Commande, puis Entrée")) },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Send, autoCorrectEnabled = false),
                    keyboardActions = KeyboardActions(onSend = { sendCmd() }),
                )
                IconButton(onClick = { sendCmd() }) { Icon(Icons.AutoMirrored.Filled.Send, tr("Envoyer")) }
            }
            // Touches absentes du clavier Android
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FilterChip(selected = ctrl, onClick = { ctrl = !ctrl }, label = { Text("Ctrl") })
                listOf(
                    tr("⏎ Entrée") to "\r", tr("Échap") to "\u001b", "Tab" to "\t", "^C" to "\u0003", "^D" to "\u0004",
                    "↑" to "\u001b[A", "↓" to "\u001b[B", "←" to "\u001b[D", "→" to "\u001b[C",
                    "|" to "|", "/" to "/", "-" to "-", "~" to "~",
                ).forEach { (label, seq) ->
                    OutlinedButton(onClick = { send(seq); js("termFocus()") }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text(label) }
                }
            }
        }
    }
}
