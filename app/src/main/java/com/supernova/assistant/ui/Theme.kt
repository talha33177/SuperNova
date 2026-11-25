package com.supernova.assistant.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// SuperNova's colours: a night sky with a violet, pink and cyan nova.
private val Violet = Color(0xFF8B7CFF)
private val Pink = Color(0xFFFF7AC6)
private val Cyan = Color(0xFF4FD1FF)

private val NightColors = darkColorScheme(
    primary = Violet,
    onPrimary = Color(0xFF0B0E1A),
    primaryContainer = Color(0xFF2A2363),
    onPrimaryContainer = Color(0xFFE6E1FF),
    secondary = Pink,
    onSecondary = Color(0xFF2A0A1E),
    secondaryContainer = Color(0xFF3A1F3A),
    onSecondaryContainer = Color(0xFFFFD8EE),
    tertiary = Cyan,
    tertiaryContainer = Color(0xFF12324A),
    onTertiaryContainer = Color(0xFFD7F2FF),
    background = Color(0xFF0B0E1A),
    onBackground = Color(0xFFE8EAF6),
    surface = Color(0xFF0B0E1A),
    onSurface = Color(0xFFE8EAF6),
    surfaceVariant = Color(0xFF1C2440),
    onSurfaceVariant = Color(0xFFA3A9C9),
    surfaceContainerLow = Color(0xFF121729),
    surfaceContainer = Color(0xFF151B30),
    surfaceContainerHigh = Color(0xFF1B2238),
    outline = Color(0xFF3A4366),
    outlineVariant = Color(0xFF262E4A),
)

private val DayColors = lightColorScheme(
    primary = Color(0xFF5B4BDB),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE6E1FF),
    onPrimaryContainer = Color(0xFF1E1460),
    secondary = Color(0xFFD6409F),
    secondaryContainer = Color(0xFFFFE0F1),
    onSecondaryContainer = Color(0xFF3E0A2B),
    tertiary = Color(0xFF0091C2),
    tertiaryContainer = Color(0xFFD7F2FF),
    onTertiaryContainer = Color(0xFF00334A),
    background = Color(0xFFF6F5FF),
    onBackground = Color(0xFF161A2E),
    surface = Color(0xFFF6F5FF),
    onSurface = Color(0xFF161A2E),
    surfaceVariant = Color(0xFFECEBFA),
    onSurfaceVariant = Color(0xFF5A6080),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFF1F0FC),
    outline = Color(0xFFC9C7E6),
    outlineVariant = Color(0xFFE2E0F5),
)

@Composable
fun NovaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) NightColors else DayColors,
        shapes = Shapes(
            small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(20.dp),
            large = RoundedCornerShape(28.dp),
        ),
        content = content,
    )
}

/** The nova's colours, for the orb and the title. */
val novaBrush: Brush get() = Brush.linearGradient(listOf(Cyan, Violet, Pink))

/** "SuperNova" in the nova's colours. */
@Composable
fun GradientTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.headlineMedium.merge(TextStyle(brush = novaBrush)),
        fontWeight = FontWeight.Bold,
    )
}

enum class OrbState { OFF, ON, LISTENING }

/**
 * Nova's orb: grey when she's off, slowly breathing when she's on, pulsing quickly with
 * spinning rings while she's listening.
 */
@Composable
fun NovaOrb(state: OrbState, size: Dp = 168.dp, onClick: () -> Unit) {
    val transition = rememberInfiniteTransition(label = "orb")
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(if (state == OrbState.LISTENING) 900 else 2800, easing = FastOutSlowInEasing),
            RepeatMode.Reverse,
        ),
        label = "pulse",
    )
    val spin by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(if (state == OrbState.LISTENING) 2500 else 9000, easing = LinearEasing)),
        label = "spin",
    )
    val core = if (state == OrbState.OFF) listOf(Color(0xFF5A6080), Color(0xFF2E3550)) else listOf(Color.White, Cyan, Violet, Pink)
    val glow = if (state == OrbState.OFF) Color(0xFF5A6080) else Violet
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
    ) {
        Canvas(Modifier.size(size)) {
            val r = this.size.minDimension / 2
            val strength = if (state == OrbState.OFF) 0f else pulse
            // Soft glow
            drawCircle(
                Brush.radialGradient(listOf(glow.copy(alpha = 0.45f), Color.Transparent), radius = r),
                radius = r * (0.82f + 0.18f * strength),
            )
            // Core
            drawCircle(Brush.radialGradient(core, center = Offset(r * 0.8f, r * 0.75f), radius = r * 0.62f), radius = r * 0.5f)
        }
        if (state != OrbState.OFF) {
            Canvas(Modifier.size(size).rotate(spin)) {
                val r = this.size.minDimension / 2
                drawArc(
                    Brush.sweepGradient(listOf(Color.Transparent, Cyan, Pink, Color.Transparent)),
                    startAngle = 0f, sweepAngle = 220f, useCenter = false,
                    topLeft = Offset(r * 0.32f, r * 0.32f),
                    size = androidx.compose.ui.geometry.Size(r * 1.36f, r * 1.36f),
                    style = Stroke(width = r * 0.035f),
                )
            }
        }
        // A four-pointed star in the middle
        Canvas(Modifier.size(size * 0.22f)) {
            val w = this.size.width
            val star = Path().apply {
                moveTo(w / 2, 0f)
                quadraticTo(w * 0.56f, w * 0.44f, w, w / 2)
                quadraticTo(w * 0.56f, w * 0.56f, w / 2, w)
                quadraticTo(w * 0.44f, w * 0.56f, 0f, w / 2)
                quadraticTo(w * 0.44f, w * 0.44f, w / 2, 0f)
                close()
            }
            drawPath(star, Color.White.copy(alpha = if (state == OrbState.OFF) 0.5f else 0.95f))
        }
    }
}

/**
 * A card with a title. With [collapsible], the title row opens and closes it (closed by
 * default unless [startOpen]), so long screens stay tidy.
 */
@Composable
fun Section(
    title: String,
    icon: String? = null,
    collapsible: Boolean = false,
    startOpen: Boolean = false,
    summary: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    var open by rememberSaveable(title) { mutableStateOf(!collapsible || startOpen) }
    Card(
        modifier = Modifier.fillMaxWidth().animateContentSize(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().let { if (collapsible) it.clickable { open = !open } else it },
            ) {
                if (icon != null) {
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(36.dp)) {
                        Box(contentAlignment = Alignment.Center) { Text(icon) }
                    }
                    Box(Modifier.size(12.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (summary != null && !open) Hint(summary)
                }
                if (collapsible) {
                    Text(if (open) "▴" else "▾", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (open) content()
        }
    }
}

@Composable
fun StatusLine(ok: Boolean, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(
            shape = CircleShape,
            color = if (ok) Color(0xFF2E7D5B) else MaterialTheme.colorScheme.secondary,
            modifier = Modifier.size(10.dp),
        ) {}
        Box(Modifier.size(10.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
fun WideButton(
    label: String,
    enabled: Boolean = true,
    primary: Boolean = false,
    onClick: () -> Unit,
) {
    val modifier = Modifier.fillMaxWidth().height(48.dp)
    if (primary) {
        Button(onClick = onClick, enabled = enabled, modifier = modifier, shape = CircleShape) {
            Text(label, fontWeight = FontWeight.SemiBold)
        }
    } else {
        OutlinedButton(onClick = onClick, enabled = enabled, modifier = modifier, shape = CircleShape) { Text(label) }
    }
}

/** A small rounded label: "🎙 Hey Nova on". [good] tints it. */
@Composable
fun StatusChip(text: String, good: Boolean) {
    Surface(
        shape = CircleShape,
        color = if (good) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = if (good) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(PaddingValues(horizontal = 12.dp, vertical = 7.dp)),
        )
    }
}

/** A gradient pill button for the main action. */
@Composable
fun GlowButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, disabledContainerColor = Color.Transparent),
        contentPadding = PaddingValues(),
        modifier = Modifier.fillMaxWidth().height(54.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .clip(CircleShape)
                .background(if (enabled) novaBrush else SolidColor(Color(0xFF3A4366))),
        ) {
            Text(label, color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
        }
    }
}
