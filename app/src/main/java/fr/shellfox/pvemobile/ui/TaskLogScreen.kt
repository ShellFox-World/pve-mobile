package fr.shellfox.pvemobile.ui

import fr.shellfox.pvemobile.tr
import fr.shellfox.pvemobile.I18n
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.shellfox.pvemobile.api.PveClient
import fr.shellfox.pvemobile.api.str
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskLogScreen(serverId: String, node: String, upid: String, onBack: () -> Unit) {
    val server = rememberServer(serverId) ?: return
    val client = remember(server) { PveClient(server) }
    val state = rememberLoader(server, upid) {
        coroutineScope {
            val st = async { client.taskStatus(node, upid) }
            val log = async { client.taskLog(node, upid) }
            st.await() to log.await()
        }
    }
    val running = state.data?.first?.str("status") == "running"
    LaunchedEffect(running) { while (running) { delay(2_000); state.refresh() } }
    val list = rememberLazyListState()
    val lines = state.data?.second.orEmpty()
    LaunchedEffect(lines.size) { if (lines.isNotEmpty()) list.scrollToItem(lines.lastIndex) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(tr("Journal de tâche"))
                        val st = state.data?.first
                        Text(
                            st?.let { "${it.str("type")} ${it.str("id") ?: ""} — ${it.str("exitstatus") ?: it.str("status")}" } ?: "",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Retour")) } },
            )
        },
    ) { pad ->
        val err = state.error
        Column(Modifier.fillMaxSize().padding(pad)) {
            if (running || (state.loading && state.data == null)) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (err != null && state.data == null) ErrorPanel(err, server) { state.refresh() }
            LazyColumn(
                state = list,
                modifier = Modifier.fillMaxSize().horizontalScroll(rememberScrollState()).padding(8.dp),
            ) {
                items(lines) { l -> Text(l, fontFamily = FontFamily.Monospace, fontSize = 11.sp, softWrap = false) }
            }
        }
    }
}
