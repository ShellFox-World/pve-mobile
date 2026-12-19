package fr.shellfox.pvemobile.ui

import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebView
import fr.shellfox.pvemobile.api.PveClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.util.concurrent.ConcurrentHashMap

/**
 * Pont WebSocket pour noVNC : le JS de la page remplace window.WebSocket (pour les URL vncwebsocket)
 * par un objet qui délègue ici. Les trames passent en base64. Côté réseau, c'est OkHttp avec
 * le certificat épinglé et le cookie de session : plus de wss refusé en silence par la WebView.
 */
class ConsoleBridge(private val web: WebView, private val client: PveClient, private val ticket: String, private val host: String) {
    private val main = Handler(Looper.getMainLooper())
    private val socks = ConcurrentHashMap<Int, WebSocket>()
    /** Diagnostic affiché sous le titre : état de la liaison et octets échangés. */
    @Volatile var state: String = "en attente"
    val bytesIn = java.util.concurrent.atomic.AtomicLong()
    val bytesOut = java.util.concurrent.atomic.AtomicLong()

    private fun js(code: String) { main.post { runCatching { web.evaluateJavascript(code, null) } } }
    private fun q(s: String) = "'" + s.replace("\\", "\\\\").replace("'", "\\'").replace("\n", " ") + "'"

    @JavascriptInterface
    fun open(id: Int, url: String, protocol: String?) {
        val u = runCatching { android.net.Uri.parse(url) }.getOrNull()
        if (u?.host != host || u.path?.contains("vncwebsocket") != true) { state = "refusé ($url)"; js("__pvews.close($id,1006,'refusé')"); return }
        state = "connexion…"
        socks[id] = client.openConsoleSocket(url, ticket, protocol, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) = run { state = "connecté" }.let {
                js("__pvews.open($id,${q(response.header("Sec-WebSocket-Protocol") ?: "")})") }
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) = bytesIn.addAndGet(bytes.size.toLong()).let {
                js("__pvews.msg($id,'${bytes.base64()}',true)") }
            override fun onMessage(webSocket: WebSocket, text: String) =
                js("__pvews.msg($id,'${Base64.encodeToString(text.toByteArray(), Base64.NO_WRAP)}',false)")
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(code, null) }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { socks.remove(id); state = "fermé ($code)"; js("__pvews.close($id,$code,${q(reason)})") }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                socks.remove(id)
                val why = response?.let { "HTTP ${it.code}" } ?: (t.message ?: t.javaClass.simpleName)
                state = "échec : $why"
                js("__pvews.error($id,${q(why)});__pvews.close($id,1006,${q(why)})")
            }
        })
    }

    @JavascriptInterface
    fun send(id: Int, b64: String) {
        val b = Base64.decode(b64, Base64.NO_WRAP); bytesOut.addAndGet(b.size.toLong()); socks[id]?.send(b.toByteString())
    }

    @JavascriptInterface
    fun sendText(id: Int, text: String) { socks[id]?.send(text) }

    @JavascriptInterface
    fun close(id: Int, code: Int, reason: String?) { socks.remove(id)?.close(if (code in 1000..4999) code else 1000, reason) }

    fun closeAll() { socks.values.forEach { runCatching { it.cancel() } }; socks.clear() }

    companion object {
        const val JS = """(function(){
if(!window.PveWs||window.__pvews)return;
var socks={},next=1,Native=window.WebSocket;
function b2u(b){var s=atob(b),n=s.length,u=new Uint8Array(n);for(var i=0;i<n;i++)u[i]=s.charCodeAt(i);return u;}
function u2b(u){var s='',C=0x8000;for(var i=0;i<u.length;i+=C)s+=String.fromCharCode.apply(null,u.subarray(i,i+C));return btoa(s);}
function W(url,protocols){
 if(!/vncwebsocket/.test(String(url)))return protocols===undefined?new Native(url):new Native(url,protocols);
 var self=this;this.url=String(url);this.readyState=0;this.onopen=null;this.onmessage=null;this.onerror=null;this.onclose=null;this.binaryType='blob';this.bufferedAmount=0;this.extensions='';
 this.protocol=Array.isArray(protocols)?(protocols[0]||''):(protocols||'');this._l={};this._id=next++;socks[this._id]=this;
 var abs=new URL(this.url,location.href).href.replace(/^http/,'ws');
 setTimeout(function(){PveWs.open(self._id,abs,self.protocol);},0);
}
W.CONNECTING=0;W.OPEN=1;W.CLOSING=2;W.CLOSED=3;
W.prototype.CONNECTING=0;W.prototype.OPEN=1;W.prototype.CLOSING=2;W.prototype.CLOSED=3;
W.prototype.addEventListener=function(t,f){(this._l[t]=this._l[t]||[]).push(f);};
W.prototype.removeEventListener=function(t,f){var a=this._l[t];if(a){var i=a.indexOf(f);if(i>=0)a.splice(i,1);}};
W.prototype._fire=function(t,e){e.type=t;e.target=this;e.currentTarget=this;var h=this['on'+t];if(h)h.call(this,e);(this._l[t]||[]).slice().forEach(function(f){f.call(this,e);},this);};
W.prototype.send=function(d){if(this.readyState!==1)return;if(typeof d==='string'){PveWs.sendText(this._id,d);return;}
 var u=d instanceof ArrayBuffer?new Uint8Array(d):new Uint8Array(d.buffer,d.byteOffset,d.byteLength);PveWs.send(this._id,u2b(u));};
W.prototype.close=function(c,r){if(this.readyState>=2)return;this.readyState=2;PveWs.close(this._id,c||1000,r||'');};
window.__pvews={
 open:function(id,p){var s=socks[id];if(!s)return;s.readyState=1;if(p)s.protocol=p;s._fire('open',{});},
 msg:function(id,b,bin){var s=socks[id];if(!s||s.readyState!==1)return;var d;
  if(bin){var u=b2u(b);d=s.binaryType==='arraybuffer'?u.buffer:new Blob([u]);}else{d=new TextDecoder().decode(b2u(b));}
  s._fire('message',{data:d});},
 close:function(id,c,r){var s=socks[id];if(!s)return;s.readyState=3;delete socks[id];s._fire('close',{code:c,reason:r,wasClean:c===1000});},
 error:function(id,m){var s=socks[id];if(!s)return;console.error('PVE Mobile websocket: '+m);s._fire('error',{message:m});}
};
window.WebSocket=W;
})();"""
    }
}
