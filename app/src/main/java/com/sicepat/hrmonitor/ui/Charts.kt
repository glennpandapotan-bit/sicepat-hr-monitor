package com.sicepat.hrmonitor.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sicepat.hrmonitor.data.fmt

data class Slice(val label: String, val value: Int, val color: Color)

/** Donat dengan angka total di tengah + legenda. */
@Composable
fun DonutChart(slices: List<Slice>, centerLabel: String, modifier: Modifier = Modifier) {
    val total = slices.sumOf { it.value }.coerceAtLeast(1)
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(120.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(120.dp)) {
                val stroke = 20.dp.toPx()
                var start = -90f
                val inset = stroke / 2
                if (slices.all { it.value == 0 }) {
                    drawArc(Color(0xFFE5E7EB), 0f, 360f, false, Offset(inset, inset),
                        Size(size.width - stroke, size.height - stroke), style = Stroke(stroke))
                }
                slices.filter { it.value > 0 }.forEach { s ->
                    val sweep = 360f * s.value / total
                    drawArc(s.color, start, sweep - 1.5f, false, Offset(inset, inset),
                        Size(size.width - stroke, size.height - stroke), style = Stroke(stroke))
                    start += sweep
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(slices.sumOf { it.value }.fmt(), fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Text(centerLabel, fontSize = 11.sp, color = Muted)
            }
        }
        Spacer(Modifier.width(16.dp))
        Legend(slices, Modifier.weight(1f))
    }
}

@Composable
fun Legend(slices: List<Slice>, modifier: Modifier = Modifier, onClick: ((Slice) -> Unit)? = null) {
    val total = slices.sumOf { it.value }.coerceAtLeast(1)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        slices.forEach { s ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Dot(s.color, 10)
                Spacer(Modifier.width(8.dp))
                Text(s.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1)
                Text(s.value.fmt(), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                Text(" ${s.value * 100 / total}%", color = Muted, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.width(40.dp))
            }
        }
    }
}

/** Batang bertumpuk per hari (mis. status kehadiran per tanggal). */
@Composable
fun StackedBars(
    labels: List<String>,
    stacks: List<List<Slice>>,
    modifier: Modifier = Modifier,
    selected: Int = -1,
    height: Int = 160,
) {
    val max = stacks.maxOfOrNull { s -> s.sumOf { it.value } }?.coerceAtLeast(1) ?: 1
    Column(modifier.fillMaxWidth()) {
        Canvas(Modifier.fillMaxWidth().height(height.dp)) {
            val n = stacks.size.coerceAtLeast(1)
            val slot = size.width / n
            val barW = (slot * 0.62f).coerceAtMost(36.dp.toPx())
            // garis bantu
            for (i in 1..3) {
                val y = size.height * i / 4f
                drawLine(Color(0xFFE5E7EB), Offset(0f, y), Offset(size.width, y), 1f)
            }
            stacks.forEachIndexed { i, stack ->
                var top = size.height
                val x = slot * i + (slot - barW) / 2
                val alpha = if (selected >= 0 && selected != i) 0.35f else 1f
                stack.forEach { s ->
                    val h = size.height * s.value / max
                    if (h > 0f) {
                        drawRoundRect(s.color.copy(alpha = alpha), Offset(x, top - h), Size(barW, h), CornerRadius(3f, 3f))
                        top -= h
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            labels.forEach {
                Text(it, fontSize = 10.sp, color = Muted, modifier = Modifier.weight(1f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 1)
            }
        }
    }
}

/** Batang horizontal (peringkat). */
@Composable
fun HBar(label: String, value: Int, max: Int, color: Color, suffix: String = "") {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row {
            Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 1)
            Text(value.fmt() + suffix, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(3.dp))
        Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp))) {
            Canvas(Modifier.fillMaxWidth().height(8.dp)) {
                drawRect(Color(0xFFEEF0F3))
                drawRect(color, size = Size(size.width * value / max.coerceAtLeast(1), size.height))
            }
        }
    }
}

/** Bar progres kecil, mis. input karyawan 2/3. */
@Composable
fun ProgressBar(done: Int, total: Int, color: Color, modifier: Modifier = Modifier) {
    Box(modifier.height(6.dp).clip(RoundedCornerShape(3.dp))) {
        Canvas(Modifier.fillMaxWidth().height(6.dp)) {
            drawRect(Color(0xFFE5E7EB))
            val f = if (total <= 0) 0f else (done.toFloat() / total).coerceIn(0f, 1f)
            drawRect(color, size = Size(size.width * f, size.height))
        }
    }
}
