package com.supernova.assistant.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Shapes
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.supernova.assistant.R

// SuperNova's look: graphite and warm white with one amber accent, like a motorbike's instrument lights at
// night. No gradients and no emoji: real icons (Material Symbols) and a road-sign typeface (Barlow).

private val Amber = Color(0xFFFFB547)
private val AmberOnLight = Color(0xFFB35C00) // the same amber, dark enough to read on white

private val NightColors = darkColorScheme(
    primary = Amber,
    onPrimary = Color(0xFF1F1405),
    primaryContainer = Color(0xFF33260F),
    onPrimaryContainer = Color(0xFFFFD9A3),
    secondary = Color(0xFFA6A39C),
    onSecondary = Color(0xFF0E0E10),
    secondaryContainer = Color(0xFF242427),
    onSecondaryContainer = Color(0xFFF3F1EC),
    tertiary = Color(0xFF63D08C),
    onTertiary = Color(0xFF06210F),
    background = Color(0xFF0E0E10),
    onBackground = Color(0xFFF3F1EC),
    surface = Color(0xFF0E0E10),
    onSurface = Color(0xFFF3F1EC),
    surfaceVariant = Color(0xFF1E1E21),
    onSurfaceVariant = Color(0xFFA6A39C),
    surfaceContainerLowest = Color(0xFF0A0A0B),
    surfaceContainerLow = Color(0xFF131315),
    surfaceContainer = Color(0xFF17171A),
    surfaceContainerHigh = Color(0xFF1F1F22),
    surfaceContainerHighest = Color(0xFF29292D),
    outline = Color(0xFF45454B),
    outlineVariant = Color(0xFF26262A),
    error = Color(0xFFFF7A6B),
    onError = Color(0xFF2A0703),
    errorContainer = Color(0xFF3A1511),
    onErrorContainer = Color(0xFFFFD2CC),
    inverseSurface = Color(0xFFF3F1EC),
    inverseOnSurface = Color(0xFF17171A),
)

private val DayColors = lightColorScheme(
    primary = AmberOnLight,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFCEBD2),
    onPrimaryContainer = Color(0xFF4A2600),
    secondary = Color(0xFF66635D),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEDEBE6),
    onSecondaryContainer = Color(0xFF171614),
    tertiary = Color(0xFF1E8E4F),
    onTertiary = Color.White,
    background = Color(0xFFF4F3EF),
    onBackground = Color(0xFF171614),
    surface = Color(0xFFF4F3EF),
    onSurface = Color(0xFF171614),
    surfaceVariant = Color(0xFFEDEBE6),
    onSurfaceVariant = Color(0xFF67645E),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFAF9F6),
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color(0xFFEFEDE8),
    surfaceContainerHighest = Color(0xFFE8E5DF),
    outline = Color(0xFFC9C5BD),
    outlineVariant = Color(0xFFEAE7E1),
    error = Color(0xFFCC3A2D),
    onError = Color.White,
    errorContainer = Color(0xFFFBE3E0),
    onErrorContainer = Color(0xFF4A0F09),
    inverseSurface = Color(0xFF242320),
    inverseOnSurface = Color(0xFFF4F3EF),
)

/** "All good" (a connected headset, a saved key). */
val ColorScheme.good: Color get() = tertiary

/** Labels and the quietest text. */
val ColorScheme.faint: Color get() = onSurfaceVariant.copy(alpha = 0.78f)

/** Barlow: drawn from the US highway signs, so it reads at a glance. Free (SIL Open Font License). */
val Barlow = FontFamily(
    Font(R.font.barlow_regular, FontWeight.Normal),
    Font(R.font.barlow_medium, FontWeight.Medium),
    Font(R.font.barlow_semibold, FontWeight.SemiBold),
    Font(R.font.barlow_bold, FontWeight.Bold),
)

private fun style(size: Float, line: Float, weight: FontWeight, spacing: Float = 0f) =
    TextStyle(fontFamily = Barlow, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp, letterSpacing = spacing.sp)

private val NovaType = Typography(
    displayLarge = style(56f, 60f, FontWeight.SemiBold, -1f),
    displayMedium = style(46f, 50f, FontWeight.SemiBold, -0.8f),
    displaySmall = style(40f, 44f, FontWeight.SemiBold, -0.6f),
    headlineLarge = style(34f, 38f, FontWeight.SemiBold, -0.5f),
    headlineMedium = style(30f, 34f, FontWeight.SemiBold, -0.4f),
    headlineSmall = style(26f, 30f, FontWeight.SemiBold, -0.3f),
    titleLarge = style(22f, 28f, FontWeight.SemiBold, -0.2f),
    titleMedium = style(17.5f, 22f, FontWeight.Medium),
    titleSmall = style(15f, 20f, FontWeight.SemiBold, 0.1f),
    bodyLarge = style(17f, 24f, FontWeight.Normal, 0.1f),
    bodyMedium = style(15.5f, 21f, FontWeight.Normal, 0.1f),
    bodySmall = style(14f, 19f, FontWeight.Normal, 0.15f),
    labelLarge = style(16.5f, 20f, FontWeight.SemiBold, 0.2f),
    labelMedium = style(12.5f, 16f, FontWeight.SemiBold, 1.4f), // small headings, in capitals
    labelSmall = style(12.5f, 16f, FontWeight.Medium, 0.3f),
)

private val NovaShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun NovaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) NightColors else DayColors,
        typography = NovaType,
        shapes = NovaShapes,
        content = content,
    )
}

/** A Material Symbols icon from res/drawable (ic_…). */
@Composable
fun NovaIcon(
    @DrawableRes id: Int,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    tint: Color = LocalContentColor.current,
    size: Dp = 22.dp,
) {
    Icon(painterResource(id), contentDescription, modifier.size(size), tint = tint)
}

/** The top of a screen: a back arrow when there's somewhere to go back to, the title, and actions. */
@Composable
fun TopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .heightIn(min = 64.dp)
            .padding(start = if (onBack != null) 6.dp else 20.dp, end = 8.dp),
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) { NovaIcon(R.drawable.ic_arrow_back, contentDescription = "Back") }
            Spacer(Modifier.width(4.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
        actions()
    }
}

/** A small heading in capitals above a group of rows ("WHILE RIDING"), with an optional action on the right. */
@Composable
fun SectionLabel(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.faint,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth().heightIn(min = 40.dp).padding(start = 4.dp, top = 18.dp, bottom = 6.dp),
    ) {
        Text(text.uppercase(), style = MaterialTheme.typography.labelMedium, color = color, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

/** Rows on one rounded panel. Put [GroupDivider]s between them. */
@Composable
fun Group(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainer),
        content = content,
    )
}

/** The hairline between two rows; [inset] lines it up with the text when rows have icons. */
@Composable
fun GroupDivider(inset: Dp = ICON_INSET) {
    HorizontalDivider(Modifier.padding(start = inset), thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
}

/** Where a row's text starts when it has an icon: 16 (edge) + 32 (icon) + 14 (gap). */
val ICON_INSET = 62.dp

/** One line in a group: an icon, a title, a short line under it, and something at the end (a switch, a chevron…). */
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    iconTint: Color = MaterialTheme.colorScheme.onSurface,
    summary: String? = null,
    summaryColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
    onClick: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = 60.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        if (icon != null) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            ) { NovaIcon(icon, tint = iconTint, size = 19.dp) }
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = titleColor)
            if (summary != null) {
                Text(summary, style = MaterialTheme.typography.bodySmall, color = summaryColor, modifier = Modifier.padding(top = 2.dp))
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        }
    }
}

/** The arrow at the end of a row that opens something. */
@Composable
fun Chevron() = NovaIcon(R.drawable.ic_chevron_right, tint = MaterialTheme.colorScheme.faint, size = 20.dp)

@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    summary: String? = null,
    @DrawableRes icon: Int? = null,
) {
    ListRow(title, icon = icon, summary = summary, onClick = { onChange(!checked) }) {
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                uncheckedBorderColor = MaterialTheme.colorScheme.outline,
            ),
        )
    }
}

/** One choice of several (a voice, a style): the chosen one has a check mark. */
@Composable
fun ChoiceRow(title: String, selected: Boolean, onClick: () -> Unit, summary: String? = null) {
    ListRow(title, summary = summary, onClick = onClick, titleColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) {
        if (selected) NovaIcon(R.drawable.ic_check, tint = MaterialTheme.colorScheme.primary, size = 20.dp)
    }
}

/** A tappable line of text in a group, like "Forget everything" ([danger] makes it red). */
@Composable
fun ActionRow(title: String, onClick: () -> Unit, danger: Boolean = false, @DrawableRes icon: Int? = null) {
    val color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 16.dp),
    ) {
        if (icon != null) {
            NovaIcon(icon, tint = color, size = 20.dp)
            Spacer(Modifier.width(12.dp))
        }
        Text(title, style = MaterialTheme.typography.titleMedium, color = color)
    }
}

/** The main action on a screen: an amber pill. */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    @DrawableRes icon: Int? = null,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        contentPadding = PaddingValues(horizontal = 24.dp),
        modifier = modifier.height(BUTTON_HEIGHT),
    ) {
        if (icon != null) {
            NovaIcon(icon, size = 20.dp)
            Spacer(Modifier.width(10.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

/** A quieter action: a grey pill. [compact] for one at the end of a row ("Allow"). */
@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    compact: Boolean = false,
    danger: Boolean = false,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            contentColor = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        ),
        contentPadding = PaddingValues(horizontal = if (compact) 16.dp else 22.dp),
        modifier = modifier.height(if (compact) 38.dp else BUTTON_HEIGHT),
    ) {
        Text(text, style = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.labelLarge)
    }
}

/** Every full-size button is this tall, so buttons side by side line up. */
private val BUTTON_HEIGHT = 52.dp

/** The small × at the end of a row that removes it (a fact, a contact). */
@Composable
fun RemoveButton(contentDescription: String, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(36.dp).clip(CircleShape).clickable(onClick = onClick),
    ) { NovaIcon(R.drawable.ic_close, contentDescription = contentDescription, tint = MaterialTheme.colorScheme.faint, size = 20.dp) }
}

/** A round icon button with a thin ring (turning Nova off, sending a message). */
@Composable
fun RingIconButton(
    @DrawableRes icon: Int,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 54.dp,
    filled: Boolean = false,
    enabled: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .then(
                if (filled) {
                    Modifier.background(if (enabled) scheme.primary else scheme.surfaceContainerHighest)
                } else {
                    Modifier.border(1.dp, scheme.outline, CircleShape)
                },
            )
            .clickable(enabled = enabled, onClick = onClick),
    ) {
        NovaIcon(
            icon,
            contentDescription = contentDescription,
            tint = when {
                !enabled -> scheme.faint
                filled -> scheme.onPrimary
                else -> scheme.onSurface
            },
            size = 22.dp,
        )
    }
}

/** Explanations under a group: short, quiet text. */
@Composable
fun Footnote(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(horizontal = 4.dp, vertical = 8.dp),
    )
}

/** A suggestion in quotes, as an outlined pill ("Call Ammu"). */
@Composable
fun QuotePill(text: String, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    Text(
        "“$text”",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = modifier
            .clip(CircleShape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    )
}

enum class NovaState { OFF, ON, LISTENING }

/**
 * Nova's mark: a gauge ring, open at the bottom like a rev counter, with a hub in the middle. Amber when
 * she's on; while she's listening a light sweeps along the ring. It holds still in previews and screenshots.
 */
@Composable
fun NovaMark(state: NovaState, size: Dp, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val sweep = if (state == NovaState.LISTENING && !LocalInspectionMode.current) {
        rememberInfiniteTransition(label = "mark").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "sweep",
        ).value
    } else {
        0.5f
    }
    // Small marks need a bolder ring to read; big ones look finer with a thinner one and a smaller hub.
    val large = size >= 40.dp
    Canvas(modifier.size(size)) {
        val stroke = this.size.minDimension * if (large) 0.075f else 0.14f
        val radius = (this.size.minDimension - stroke) / 2f
        val hub = radius * if (large) 0.2f else 0.3f
        val topLeft = Offset(center.x - radius, center.y - radius)
        val ring = Size(radius * 2, radius * 2)
        val on = state != NovaState.OFF
        drawArc(
            color = if (on) scheme.primary else scheme.outline,
            startAngle = 135f,
            sweepAngle = 270f,
            useCenter = false,
            topLeft = topLeft,
            size = ring,
            style = Stroke(stroke, cap = StrokeCap.Round),
        )
        if (state == NovaState.LISTENING) {
            drawArc(
                color = scheme.onSurface,
                startAngle = 135f + sweep * 210f,
                sweepAngle = 60f,
                useCenter = false,
                topLeft = topLeft,
                size = ring,
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
        }
        drawCircle(if (on) scheme.onSurface else scheme.outline, radius = hub, center = center)
    }
}

/** A small round light: green for good, amber for on, red for something wrong. */
@Composable
fun Dot(color: Color, size: Dp = 8.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(color))
}

@Composable
fun novaTextFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    unfocusedBorderColor = Color.Transparent,
    focusedBorderColor = MaterialTheme.colorScheme.primary,
)

/** Space between blocks of a screen. */
@Composable
fun Gap(height: Dp) = Spacer(Modifier.height(height))

/** Rows side by side with a gap, for a pair of buttons. */
@Composable
fun ButtonRow(content: @Composable RowScope.() -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically, content = content)
}
