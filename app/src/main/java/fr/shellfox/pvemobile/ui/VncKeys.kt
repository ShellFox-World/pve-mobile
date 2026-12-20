package fr.shellfox.pvemobile.ui

import android.webkit.WebView
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import fr.shellfox.pvemobile.tr

/**
 * Touches envoyées à noVNC : on déclenche des KeyboardEvent sur son canvas, que noVNC traduit en keysyms.
 * Un caractère sans « code » part en appui + relâchement immédiats (comme un clavier virtuel).
 */
object VncKeys {
    private fun q(s: String) = "'" + s.replace("\\", "\\\\").replace("'", "\\'") + "'"

    /** Séquence d'événements (type, key, code) jouée dans l'ordre. */
    fun js(events: List<Triple<String, String, String>>): String =
        "(function(){var c=document.querySelector('canvas');if(!c)return 0;" +
            "function e(t,k,d){c.dispatchEvent(new KeyboardEvent(t,{key:k,code:d,bubbles:true,cancelable:true}));}" +
            events.joinToString("") { (t, k, d) -> "e(${q(t)},${q(k)},${q(d)});" } + "return 1;})()"

    fun tap(key: String, code: String, ctrl: Boolean = false, alt: Boolean = false, shift: Boolean = false): List<Triple<String, String, String>> {
        val mods = buildList {
            if (ctrl) add("Control" to "ControlLeft"); if (alt) add("Alt" to "AltLeft"); if (shift) add("Shift" to "ShiftLeft")
        }
        return mods.map { Triple("keydown", it.first, it.second) } +
            Triple("keydown", key, code) + Triple("keyup", key, code) +
            mods.reversed().map { Triple("keyup", it.first, it.second) }
    }

    fun text(s: String, ctrl: Boolean = false, alt: Boolean = false): List<Triple<String, String, String>> =
        s.flatMap { ch ->
            if (ch == '\n') tap("Enter", "Enter", ctrl, alt) else tap(ch.toString(), "", ctrl, alt)
        }

    val ctrlAltDel = listOf(
        Triple("keydown", "Control", "ControlLeft"), Triple("keydown", "Alt", "AltLeft"), Triple("keydown", "Delete", "Delete"),
        Triple("keyup", "Delete", "Delete"), Triple("keyup", "Alt", "AltLeft"), Triple("keyup", "Control", "ControlLeft"),
    )
}

/** Barre de touches + champ de saisie pour la console VNC. */
@Composable
fun VncKeyBar(webView: WebView?) {
    var ctrl by remember { mutableStateOf(false) }
    var alt by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }
    fun send(ev: List<Triple<String, String, String>>) { webView?.evaluateJavascript(VncKeys.js(ev), null) }
    fun key(k: String, c: String) { send(VncKeys.tap(k, c, ctrl, alt)); ctrl = false; alt = false }
    fun sendText(withEnter: Boolean) {
        if (input.isNotEmpty()) send(VncKeys.text(input, ctrl, alt))
        if (withEnter) send(VncKeys.tap("Enter", "Enter"))
        input = ""; ctrl = false; alt = false
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    input, { input = it },
                    placeholder = { Text(tr("Texte à taper, puis Entrée")) },
                    singleLine = true, modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { sendText(true) }),
                )
                IconButton(onClick = { sendText(false) }) { Icon(Icons.AutoMirrored.Filled.Send, tr("Taper sans Entrée")) }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = ctrl, onClick = { ctrl = !ctrl }, label = { Text("Ctrl") })
                FilterChip(selected = alt, onClick = { alt = !alt }, label = { Text("Alt") })
                listOf(
                    "⏎" to ("Enter" to "Enter"), tr("Échap") to ("Escape" to "Escape"), "Tab" to ("Tab" to "Tab"),
                    "⌫" to ("Backspace" to "Backspace"), tr("Suppr") to ("Delete" to "Delete"),
                    "↑" to ("ArrowUp" to "ArrowUp"), "↓" to ("ArrowDown" to "ArrowDown"), "←" to ("ArrowLeft" to "ArrowLeft"), "→" to ("ArrowRight" to "ArrowRight"),
                    "Home" to ("Home" to "Home"), "End" to ("End" to "End"), "PgUp" to ("PageUp" to "PageUp"), "PgDn" to ("PageDown" to "PageDown"),
                ).forEach { (l, kc) -> FilterChip(selected = false, onClick = { key(kc.first, kc.second) }, label = { Text(l) }) }
                FilterChip(selected = false, onClick = { send(VncKeys.ctrlAltDel); ctrl = false; alt = false }, label = { Text("Ctrl+Alt+Suppr") })
                (1..12).forEach { n -> FilterChip(selected = false, onClick = { key("F$n", "F$n") }, label = { Text("F$n") }) }
            }
        }
    }
}
