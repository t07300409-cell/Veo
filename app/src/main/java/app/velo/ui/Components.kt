package app.velo.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Power
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.velo.core.SpeedFormat

/** Логотип Velo: буква V со «скоростными» линиями. */
@Composable
fun VeloLogo(modifier: Modifier = Modifier.size(48.dp), tint: Color = MaterialTheme.colorScheme.primary) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.11f, cap = StrokeCap.Round)
        val accent = Color(0xFF2DD4BF)
        // V
        drawLine(
            brush = Brush.verticalGradient(listOf(tint, tint.copy(alpha = 0.85f))),
            start = Offset(w * 0.34f, h * 0.18f),
            end = Offset(w * 0.5f, h * 0.84f),
            stroke = stroke,
        )
        drawLine(
            brush = Brush.verticalGradient(listOf(tint.copy(alpha = 0.85f), accent)),
            start = Offset(w * 0.5f, h * 0.84f),
            end = Offset(w * 0.66f, h * 0.18f),
            stroke = stroke,
        )
        // Скоростные линии
        val dashStroke = Stroke(width = w * 0.07f, cap = StrokeCap.Round)
        drawLine(accent, Offset(w * 0.10f, h * 0.38f), Offset(w * 0.22f, h * 0.38f), dashStroke)
        drawLine(accent, Offset(w * 0.06f, h * 0.55f), Offset(w * 0.18f, h * 0.55f), dashStroke)
        drawLine(accent, Offset(w * 0.10f, h * 0.72f), Offset(w * 0.20f, h * 0.72f), dashStroke)
    }
}

/** Большая анимированная кнопка запуска/остановки. */
@Composable
fun PowerButton(
    active: Boolean,
    busy: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val infinite = rememberInfiniteTransition(label = "pulse")
    val pulse by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "pulse",
    )
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val surface = MaterialTheme.colorScheme.surface

    Box(
        modifier = modifier.size(190.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            Modifier
                .size(190.dp)
                .clickable(onClick = onClick),
        ) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val ringBrush = Brush.linearGradient(listOf(primary, tertiary))
            if (active && !busy) {
                // Пульсирующие волны при активной защите
                for (i in 0..1) {
                    val phase = ((pulse + i * 0.5f) % 1f)
                    drawCircle(
                        brush = ringBrush,
                        radius = size.minDimension / 2f * (1f + phase * 0.22f),
                        center = center,
                        alpha = (1f - phase) * 0.30f,
                        style = Stroke(width = 6.dp.toPx()),
                    )
                }
            }
            // Внешнее градиентное кольцо
            drawCircle(
                brush = ringBrush,
                radius = size.minDimension / 2f - 4.dp.toPx(),
                center = center,
                style = Stroke(width = 10.dp.toPx()),
            )
            // Внутренний диск
            drawCircle(color = surface, radius = size.minDimension / 2f - 22.dp.toPx(), center = center)
            drawCircle(
                brush = ringBrush,
                radius = size.minDimension / 2f - 22.dp.toPx(),
                center = center,
                alpha = if (active) 0.14f else 0.06f,
                style = Stroke(width = 2.dp.toPx()),
            )
        }
        Icon(
            imageVector = Icons.Rounded.Power,
            contentDescription = if (active) "Остановить" else "Запустить",
            tint = if (active) primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(64.dp),
        )
    }
}

/** Карточка статуса сервиса (YouTube / Нейросети) с индикатором пинга. */
@Composable
fun StatusCard(
    title: String,
    subtitle: String,
    ping: Long?,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(20.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(12.dp)
                    .background(
                        color = when {
                            ping != null && ping < 400 -> Color(0xFF22C55E)
                            ping != null -> Color(0xFFF59E0B)
                            else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                        },
                        shape = CircleShape,
                    ),
            )
            Spacer(Modifier.size(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = ping?.let { "$it мс" } ?: "—",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = accent,
            )
        }
    }
}

/** Живой индикатор скорости. */
@Composable
fun SpeedStat(direction: String, bytesPerSecond: Long, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = if (direction == "down") Icons.Rounded.ArrowDownward else Icons.Rounded.ArrowUpward,
            contentDescription = null,
            tint = if (direction == "down") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.size(8.dp))
        Column {
            Text(
                SpeedFormat.bitsPerSecond(bytesPerSecond),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp,
            )
            Text(
                if (direction == "down") "входящий трафик" else "исходящий трафик",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Маленький бейдж состояния. */
@Composable
fun StatusBadge(active: Boolean, text: String) {
    Surface(
        shape = RoundedCornerShape(50),
        color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(8.dp)
                    .background(
                        if (active) Color(0xFF22C55E) else MaterialTheme.colorScheme.outline,
                        CircleShape,
                    ),
            )
            Spacer(Modifier.size(8.dp))
            Text(
                text,
                style = MaterialTheme.typography.labelMedium,
                color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun SectionCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(16.dp), content = content)
    }
}
