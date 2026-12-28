package it.sveglialuoghi.ui

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import java.time.LocalTime
import java.time.ZonedDateTime
import kotlin.math.cos
import kotlin.math.sin

/** Degrees clockwise from twelve. The hour and minute hands move smoothly, the second hand by steps. */
data class HandAngles(val hour: Float, val minute: Float, val second: Float)

fun handAngles(time: LocalTime): HandAngles {
    val minutes = time.minute + time.second / 60f
    return HandAngles(hour = (time.hour % 12 + minutes / 60f) * 30f, minute = minutes * 6f, second = time.second * 6f)
}

/** A clock face with hands. TalkBack reads the time as text. */
@Composable
fun AnalogClock(
    now: ZonedDateTime,
    seconds: Boolean,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurface,
    accent: Color = MaterialTheme.colorScheme.primary,
) {
    val description = clockText(LocalContext.current, now, seconds)
    Canvas(modifier.semantics { contentDescription = description }) {
        val radius = size.minDimension / 2
        repeat(12) { hour ->
            val main = hour % 3 == 0
            hand(hour * 30f, from = if (main) 0.84f else 0.9f, to = 0.97f, width = radius * if (main) 0.035f else 0.018f, color)
        }
        val angles = handAngles(now.toLocalTime())
        hand(angles.hour, from = 0f, to = 0.5f, width = radius * 0.07f, color)
        hand(angles.minute, from = 0f, to = 0.76f, width = radius * 0.045f, color)
        if (seconds) hand(angles.second, from = -0.14f, to = 0.8f, width = radius * 0.018f, accent)
        drawCircle(accent, radius * 0.05f)
    }
}

/** A line along [degrees]; [from] and [to] are fractions of the radius. */
private fun DrawScope.hand(degrees: Float, from: Float, to: Float, width: Float, color: Color) {
    val radians = Math.toRadians(degrees.toDouble())
    val direction = Offset(sin(radians).toFloat(), -cos(radians).toFloat()) * (size.minDimension / 2)
    drawLine(color, center + direction * from, center + direction * to, strokeWidth = width, cap = StrokeCap.Round)
}
