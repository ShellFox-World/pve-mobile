package fr.shellfox.pvemobile.ui

import fr.shellfox.pvemobile.tr
import fr.shellfox.pvemobile.I18n
import android.annotation.SuppressLint
import android.net.Uri
import android.net.http.SslError
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.JsResult
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceResponse
import android.webkit.SslErrorHandler
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import fr.shellfox.pvemobile.api.PasswordRequiredException
import fr.shellfox.pvemobile.api.PveClient
import fr.shellfox.pvemobile.api.Session
import fr.shellfox.pvemobile.api.sha256Fingerprint
import kotlinx.coroutines.launch

/** kind : kvm (noVNC) | lxc (xterm.js) | shell (shell du nœud, xterm.js) */
@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConsoleScreen(serverId: String, node: String, kind: String, vmid: Int, onBack: () -> Unit) {
    val server = rememberServer(serverId) ?: return
    val client = remember(server) { PveClient(server) }
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var askPassword by remember { mutableStateOf(false) }
    var session by remember { mutableStateOf<Session?>(null) }
    var webError by remember { mutableStateOf<String?>(null) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var bridge by remember { mutableStateOf<ConsoleBridge?>(null) }

    val loader = rememberLoader(server) {
        try { client.consoleSession().also { session = it } }
        catch (e: PasswordRequiredException) { askPassword = true; throw e }
    }

    val title = when (kind) { "shell" -> tr("Shell %s", node); else -> tr("Console %s", vmid) }
    val url = remember(server, node, kind, vmid) {
        val b = Uri.parse(server.baseUrl).buildUpon().appendPath("")
        when (kind) {
            "kvm" -> b.appendQueryParameter("console", "kvm").appendQueryParameter("novnc", "1")
                .appendQueryParameter("vmid", vmid.toString()).appendQueryParameter("node", node)
                .appendQueryParameter("resize", "scale")
            "lxc" -> b.appendQueryParameter("console", "lxc").appendQueryParameter("xtermjs", "1")
                .appendQueryParameter("vmid", vmid.toString()).appendQueryParameter("node", node)
            else -> b.appendQueryParameter("console", "shell").appendQueryParameter("xtermjs", "1")
                .appendQueryParameter("node", node)
        }
        b.appendQueryParameter("cmd", "").build().toString()
    }

    var showKeys by remember { mutableStateOf(false) }
    var fullscreen by remember { mutableStateOf(false) }
    val activity = LocalContext.current.let { c ->
        var x = c; while (x is android.content.ContextWrapper && x !is android.app.Activity) x = x.baseContext; x as? android.app.Activity
    }
    DisposableEffect(fullscreen) {
        activity?.requestedOrientation = if (fullscreen) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        onDispose { activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
    androidx.activity.compose.BackHandler(enabled = fullscreen) { fullscreen = false }

    Scaffold(
        topBar = {
            if (!fullscreen) TopAppBar(
                title = {
                    Column {
                        Text(title)
                        var diag by remember { mutableStateOf("") }
                        androidx.compose.runtime.LaunchedEffect(bridge, webView) {
                            while (true) {
                                val br = bridge; val wv = webView
                                if (br != null && wv != null) {
                                    wv.evaluateJavascript(DIAG_JS) { r ->
                                        // Le script rétablit l'écran au besoin ; on n'affiche une ligne que si ça coince.
                                        val info = r.trim('"')
                                        diag = if (br.state == "connecté" && !info.contains("masqué")) ""
                                        else "${br.state} · ↓ ${br.bytesIn.get() / 1024} Ko · " + info.substringBefore(" @")
                                    }
                                }
                                kotlinx.coroutines.delay(1000)
                            }
                        }
                        if (diag.isNotEmpty()) Text(diag, style = MaterialTheme.typography.labelSmall, maxLines = 2)
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Retour")) } },
                actions = {
                    if (kind == "kvm") {
                        IconButton(onClick = { showKeys = !showKeys }) { Icon(Icons.Default.Keyboard, tr("Clavier")) }
                        IconButton(onClick = { fullscreen = true }) { Icon(Icons.Default.Fullscreen, tr("Plein écran paysage")) }
                    }
                    IconButton(onClick = { webView?.reload() }) { Icon(Icons.Default.Refresh, tr("Recharger")) }
                },
            )
        },
    ) { pad ->
        val s = session
        val err = loader.error
        when {
            s != null -> {
                val context = LocalContext.current
                DisposableEffect(Unit) { onDispose { bridge?.closeAll(); webView?.destroy() } }
                Column(Modifier.fillMaxSize().padding(pad).imePadding()) {
                    webError?.let { Text(it, color = Red, modifier = Modifier.padding(12.dp)) }
                    AndroidView(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        factory = {
                            CookieManager.getInstance().apply {
                                setAcceptCookie(true)
                                setCookie(server.baseUrl, "PVEAuthCookie=${Uri.encode(s.ticket)}; Path=/; Secure")
                                flush()
                            }
                            WebView(context).apply {
                                // Sans ça, la WebView se mesure en wrap_content : hauteur de page nulle,
                                // et noVNC (tout en height:100%) dessine dans un conteneur de 0 px.
                                layoutParams = android.view.ViewGroup.LayoutParams(
                                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                                )
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                setBackgroundColor(android.graphics.Color.BLACK)
                                settings.mediaPlaybackRequiresUserGesture = true
                                webViewClient = object : WebViewClient() {
                                    override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                                        val cert = error.certificate.x509Certificate
                                        val pin = server.pinnedSha256
                                        if (cert != null && pin != null && sha256Fingerprint(cert).equals(pin, true)) handler.proceed()
                                        else { handler.cancel(); webError = tr("Certificat refusé : teste d'abord la connexion dans la fiche du serveur pour l'approuver.") }
                                    }
                                    override fun onPageStarted(view: WebView, u: String?, favicon: android.graphics.Bitmap?) {
                                        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) view.evaluateJavascript(NO_WEBGL_JS + ConsoleBridge.JS, null)
                                    }
                                    override fun onPageFinished(view: WebView, u: String?) {
                                        // recalcule la taille du terminal une fois la page affichée
                                        view.evaluateJavascript("setTimeout(function(){window.dispatchEvent(new Event('resize'))},600)", null)
                                    }
                                    override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, resp: WebResourceResponse) {
                                        if (request.isForMainFrame || request.url.path?.contains("termproxy") == true || request.url.path?.contains("vncproxy") == true)
                                            webError = "Erreur ${resp.statusCode} ${resp.reasonPhrase ?: ""} sur ${request.url.path}" +
                                                if (resp.statusCode == 401 || resp.statusCode == 403) tr(" : droits insuffisants (le shell du nœud est réservé à root@pam).") else ""
                                    }
                                    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                                        if (request.isForMainFrame) webError = tr("Connexion impossible : %s", error.description)
                                    }
                                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                                        request.url.host != Uri.parse(server.baseUrl).host
                                }
                                // Le terminal de Proxmox active WebGL dès que le navigateur l'annonce ; dans la WebView
                                // Android le rendu WebGL reste noir. On masque WebGL pour forcer le rendu DOM classique.
                                val origin = Uri.parse(server.baseUrl).let { u -> "${u.scheme}://${u.host}" + if (u.port > 0) ":${u.port}" else "" }
                                // Les WebSocket de noVNC passent par l'appli (certificat épinglé + cookie de session).
                                val br = ConsoleBridge(this, client, s.ticket, Uri.parse(server.baseUrl).host ?: "")
                                addJavascriptInterface(br, "PveWs")
                                bridge = br
                                if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                                    WebViewCompat.addDocumentStartJavaScript(this, NO_WEBGL_JS + ConsoleBridge.JS, setOf(origin))
                                }
                                webChromeClient = object : WebChromeClient() {
                                    // Le terminal de Proxmox signale ses erreurs par alert() : on les affiche au lieu de les perdre.
                                    override fun onJsAlert(view: WebView, url: String, message: String, result: JsResult): Boolean {
                                        webError = message; result.confirm(); return true
                                    }
                                    override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                                        if (m.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                                            android.util.Log.w("PveConsole", m.message())
                                            if (m.message().contains("PVE Mobile websocket")) webError = tr("Connexion à la console impossible : %s", m.message().substringAfter(": "))
                                        }
                                        return true
                                    }
                                }
                                loadUrl(url)
                                webView = this
                            }
                        },
                    )
                    if (kind == "kvm" && showKeys) VncKeyBar(webView)
                }
            }
            askPassword -> Column(
                Modifier.fillMaxSize().padding(pad).padding(24.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(tr("Mot de passe de %s", server.username), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(tr("La console web de Proxmox demande une session ; un token API ne suffit pas."), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(12.dp))
                PasswordField(password, { password = it }, tr("Mot de passe"), Modifier.fillMaxWidth())
                loader.error?.takeIf { it !is PasswordRequiredException }?.let { Text(it.message ?: tr("Erreur"), color = Red) }
                Spacer(Modifier.height(12.dp))
                Button(onClick = {
                    scope.launch {
                        try { session = client.consoleSession(password); askPassword = false }
                        catch (e: Throwable) { loader.error = e; if (e !is PasswordRequiredException) askPassword = e !is fr.shellfox.pvemobile.api.TfaRequiredException }
                    }
                }) { Text(tr("Ouvrir la console")) }
            }
            err != null -> Column(Modifier.padding(pad)) {
                ErrorPanel(err, server) {
                    PveClient.cachedSession(server.id)?.let { session = it } ?: loader.refresh()
                }
            }
            else -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(pad))
        }
    }
}


/** Taille de l'écran VNC et message d'état de noVNC, pour le diagnostic. */
private const val DIAG_JS = """(function(){
var c=document.querySelector('canvas');var st=document.getElementById('noVNC_status');
if(!c)return 'pas d\'écran';
var r='écran '+c.width+'x'+c.height;
if(!c.offsetWidth&&c.width){
  // L'écran VNC existe mais un parent l'escamote (taille nulle ou display:none) : on le rétablit.
  var why=[];
  for(var e=c;e&&e!==document.documentElement;e=e.parentElement){
    var cs=getComputedStyle(e);
    if(cs.display==='none'){why.push((e.id||e.tagName)+':none');e.style.setProperty('display','block','important');}
    if(cs.visibility==='hidden'){why.push((e.id||e.tagName)+':hidden');e.style.setProperty('visibility','visible','important');}
    if(e!==c&&e.offsetHeight===0){why.push((e.id||e.tagName)+':h0');e.style.setProperty('height','100%','important');}
  }
  var H=(innerHeight||screen.height)+'px';
  document.documentElement.style.setProperty('height',H,'important');document.body.style.setProperty('height',H,'important');
  if(!c.style.width||c.style.width==='0px'){c.style.width='100%';c.style.height='auto';}
  window.dispatchEvent(new Event('resize'));
  r+=' (masqué → '+(why.join(',')||'?')+')';
}
var b=c.getBoundingClientRect();r+=' @'+Math.round(b.left)+','+Math.round(b.top)+' '+Math.round(b.width)+'x'+Math.round(b.height);
var px='?';try{var d=c.getContext('2d').getImageData(Math.floor(c.width/2),Math.floor(c.height/4),1,1).data;px=d[0]+','+d[1]+','+d[2]+','+d[3];}catch(x){px='err';}
r+=' px '+px;
var top=document.elementFromPoint(Math.max(1,b.left+b.width/2),Math.max(1,b.top+Math.min(b.height,200)/2));
r+=' dessus '+(top?(top.id||top.tagName):'-');
if(b.bottom<0||b.top>innerHeight||b.right<0||b.left>innerWidth)c.scrollIntoView();
if(st&&st.textContent)r+=' · '+st.textContent.trim().slice(0,60);return r;})()"""

private const val NO_WEBGL_JS = """(function(){var g=HTMLCanvasElement.prototype.getContext;HTMLCanvasElement.prototype.getContext=function(t,o){if(/webgl/i.test(String(t)))return null;return g.apply(this,arguments);};})();"""
