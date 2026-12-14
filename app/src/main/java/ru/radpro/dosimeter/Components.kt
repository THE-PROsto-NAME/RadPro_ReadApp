package ru.radpro.dosimeter

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

fun fmtUsv(v: Double): String = String.format(
    Locale.getDefault(),
    if (v < 10) "%.3f" else if (v < 100) "%.2f" else "%.1f",
    v
)

fun fmtDose(usv: Double): String = if (usv >= 1000)
    String.format(Locale.getDefault(), "%.3f мЗв", usv / 1000)
else
    String.format(Locale.getDefault(), "%.2f мкЗв", usv)

private val timeFmt = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss")
    .withZone(ZoneId.systemDefault())

fun fmtTime(ts: Long): String = timeFmt.format(Instant.ofEpochSecond(ts))

fun downsample(values: List<Float>, maxPoints: Int): List<Float> {
    if (values.size <= maxPoints) return values
    val bucket = values.size.toDouble() / maxPoints
    return List(maxPoints) { i ->
        val from = (i * bucket).toInt()
        val to = ((i + 1) * bucket).toInt().coerceAtLeast(from + 1).coerceAtMost(values.size)
        values.subList(from, to).average().toFloat()
    }
}

@Composable
fun StatCard(title: String, value: String, modifier: Modifier = Modifier, sub: String? = null) {
    Card(
        modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            if (sub != null) {
                Text(sub, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun StatusRow(link: LinkState, onConnect: () -> Unit, onDisconnect: () -> Unit) {
    val (color, textRes) = when (link) {
        is LinkState.Connected -> Color(0xFF4CD97B) to R.string.status_connected
        is LinkState.Connecting -> Color(0xFFFFC857) to R.string.status_connecting
        is LinkState.WaitingPermission -> Color(0xFFFFC857) to R.string.status_waiting_permission
        is LinkState.Disconnected -> Color(0xFFFF6B6B) to R.string.status_disconnected
    }
    val text = when (link) {
        is LinkState.Connected -> stringResource(R.string.status_connected, link.name)
        else -> stringResource(textRes)
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(12.dp).background(color, CircleShape))
        Spacer(Modifier.width(10.dp))
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        when (link) {
            is LinkState.Connected -> TextButton(onClick = onDisconnect) { Text(stringResource(R.string.disconnect)) }
            is LinkState.Disconnected -> Button(onClick = onConnect) { Text(stringResource(R.string.connect)) }
            else -> {}
        }
    }
}

@Composable
fun LineChart(
    values: List<Float>,
    modifier: Modifier = Modifier,
    lineColor: Color = MaterialTheme.colorScheme.primary,
    unit: String = "",
) {
    val grid = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
    Box(modifier.fillMaxWidth().height(170.dp)) {
        if (values.size < 2) {
            Text(
                stringResource(R.string.no_data),
                Modifier.align(Alignment.Center),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            return@Box
        }
        val maxV = (values.max() * 1.1f).coerceAtLeast(1e-6f)
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            for (i in 0..3) {
                val y = h * i / 3f
                drawLine(grid, Offset(0f, y), Offset(w, y), strokeWidth = 1.dp.toPx())
            }
            val line = Path()
            values.forEachIndexed { i, v ->
                val x = w * i / (values.size - 1)
                val y = h - (v / maxV) * h
                if (i == 0) line.moveTo(x, y) else line.lineTo(x, y)
            }
            val fill = Path().apply {
                addPath(line)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(fill, lineColor.copy(alpha = 0.14f))
            drawPath(line, lineColor, style = Stroke(width = 2.dp.toPx(), join = StrokeJoin.Round))
        }
        Text(
            fmtUsv(maxV.toDouble()) + " " + unit,
            Modifier.align(Alignment.TopStart).padding(4.dp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            "0",
            Modifier.align(Alignment.BottomStart).padding(4.dp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}