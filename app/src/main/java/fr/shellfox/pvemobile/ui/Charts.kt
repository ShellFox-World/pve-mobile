package fr.shellfox.pvemobile.ui

import fr.shellfox.pvemobile.tr
import fr.shellfox.pvemobile.I18n
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import fr.shellfox.pvemobile.api.PveClient
import fr.shellfox.pvemobile.api.dbl
import kotlinx.serialization.json.JsonObject

private val frames = listOf("hour" to "1 h", "day" to "24 h", "week" to "7 j", "month" to "30 j")

/** Bloc « Historique » : CPU, RAM et réseau sur la période choisie (données RRD de Proxmox). */
@Composable
fun HistorySection(client: PveClient, path: String, isNode: Boolean) {
    var frame by rememberSaveable(path) { androidx.compose.runtime.mutableStateOf("hour") }
    val state = rememberLoader(client, path, frame) { client.rrd(path, frame) }
    SectionCard(tr("Historique")) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            frames.forEach { (k, l) -> FilterChip(selected = frame == k, onClick = { frame = k }, label = { Text(l) }) }
        }
        val pts = state.data?.filter { it["time"] != null }
        when {
            pts == null && state.error != null -> Text(tr("Historique indisponible : %s", state.error?.message?.take(80)), style = MaterialTheme.typography.bodySmall)
            pts == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            pts.isEmpty() -> Text(tr("Pas encore de données."), style = MaterialTheme.typography.bodySmall)
            else -> {
                val primary = MaterialTheme.colorScheme.primary
                val cpu = pts.map { it.dbl("cpu") }
                Chart("CPU", listOf(cpu to primary), max = 1.0, fmt = { pct(it) })
                val mem = if (isNode) pts.map { frac(it.dbl("memused").toLong(), it.dbl("memtotal").toLong()).toDouble() }
                          else pts.map { frac(it.dbl("mem").toLong(), it.dbl("maxmem").toLong()).toDouble() }
                Chart("RAM", listOf(mem to MaterialTheme.colorScheme.tertiary), max = 1.0, fmt = { pct(it) })
                val inn = pts.map { it.dbl("netin") }; val out = pts.map { it.dbl("netout") }
                Chart(
                    tr("Réseau ↓ entrant / ↑ sortant"), listOf(inn to Green, out to Orange),
                    max = (inn + out).maxOrNull()?.coerceAtLeast(1.0) ?: 1.0, fmt = { bytes(it.toLong()) + "/s" },
                )
            }
        }
    }
}

@Composable
private fun Chart(title: String, series: List<Pair<List<Double>, Color>>, max: Double, fmt: (Double) -> String) {
    val grid = MaterialTheme.colorScheme.outlineVariant
    Spacer(Modifier.height(6.dp))
    Row(Modifier.fillMaxWidth()) {
        Text(title, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
        Text(
            series.joinToString("  ") { fmt(it.first.lastOrNull() ?: 0.0) } + tr("  · " + tr("max") + " ") + fmt(series.maxOf { s -> s.first.maxOrNull() ?: 0.0 }),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    Canvas(Modifier.fillMaxWidth().height(86.dp).padding(top = 4.dp)) {
        val w = size.width; val h = size.height
        for (i in 0..2) drawLine(grid, Offset(0f, h * i / 2), Offset(w, h * i / 2), strokeWidth = 1f)
        series.forEach { (vals, color) ->
            if (vals.size < 2) return@forEach
            val dx = w / (vals.size - 1)
            fun y(v: Double) = (h - (v / max).coerceIn(0.0, 1.0) * h).toFloat()
            val line = Path().apply { vals.forEachIndexed { i, v -> if (i == 0) moveTo(0f, y(v)) else lineTo(i * dx, y(v)) } }
            val fill = Path().apply { addPath(line); lineTo(w, h); lineTo(0f, h); close() }
            drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = 0.28f), Color.Transparent)))
            drawPath(line, color, style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round))
        }
    }
}
