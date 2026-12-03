package ark.spacetrace.app.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ark.spacetrace.app.ui.LocalReducedMotion
import ark.spacetrace.app.ui.theme.LocalSpace

/** Minimum size for primary child actions (brief: ≥ 56 dp). */
val ChildTarget = 56.dp

private val ButtonShape = RoundedCornerShape(20.dp)
private val ButtonDepth = 5.dp

// ------------------------------------------------------------------------------------ buttons

/**
 * A chunky button: a face on a darker lip that presses down when touched, so it clearly reads as
 * something to press. No ripple; with reduced motion the press is instant instead of springy.
 */
@Composable
private fun ChunkyButton(
    text: String,
    modifier: Modifier,
    enabled: Boolean,
    face: Color,
    faceTop: Color,
    lip: Color,
    content: Color,
    border: Color?,
    icon: (DrawScope.(Color) -> Unit)?,
    onClick: () -> Unit,
) {
    val p = LocalSpace.current
    val reduced = LocalReducedMotion.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val press by animateFloatAsState(
        if (pressed && enabled) 1f else 0f,
        if (reduced) snap() else spring(stiffness = Spring.StiffnessHigh),
        label = "press",
    )
    Box(
        modifier
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(bottom = ButtonDepth)
            .drawBehind {
                drawRoundRect(lip, topLeft = Offset(0f, ButtonDepth.toPx()), size = size, cornerRadius = CornerRadius(20.dp.toPx()))
            }
            .graphicsLayer { translationY = press * ButtonDepth.toPx() }
            .background(Brush.verticalGradient(listOf(faceTop, face)), ButtonShape)
            .then(if (border != null) Modifier.border(2.dp, border, ButtonShape) else Modifier)
            .then(if (focused) Modifier.border(3.dp, p.text, ButtonShape) else Modifier)
            .heightIn(min = ChildTarget)
            .padding(horizontal = 22.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            if (icon != null) {
                Canvas(Modifier.size(24.dp)) { icon(content) }
                Spacer(Modifier.width(10.dp))
            }
            Text(text, style = MaterialTheme.typography.labelLarge, color = content, textAlign = TextAlign.Center)
        }
    }
}

@Composable
fun PrimaryButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: (DrawScope.(Color) -> Unit)? = null,
    color: Color = LocalSpace.current.accent,
    onClick: () -> Unit,
) {
    val p = LocalSpace.current
    if (enabled) ChunkyButton(text, modifier, true, color, p.light(color), p.shade(color), p.onAccent, null, icon, onClick)
    else ChunkyButton(text, modifier, false, p.surfaceHigh, p.surfaceHigh, p.shade(p.surfaceHigh, 0.5f), p.textMuted, null, icon, onClick)
}

@Composable
fun SecondaryButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: (DrawScope.(Color) -> Unit)? = null,
    onClick: () -> Unit,
) {
    val p = LocalSpace.current
    ChunkyButton(
        text, modifier, enabled,
        face = p.surfaceHigh,
        faceTop = p.light(p.surfaceHigh, 0.06f),
        lip = p.shade(p.surfaceHigh, 0.5f),
        content = if (enabled) p.text else p.textMuted,
        border = p.outline.copy(alpha = if (enabled) 0.9f else 0.4f),
        icon = icon,
        onClick = onClick,
    )
}

/** "‹ Back" as a clear pill: an arrow and the word, never the arrow alone. */
@Composable
fun BackButton(onClick: () -> Unit, modifier: Modifier = Modifier, label: String = "Back") {
    PillButton(label, modifier, ArkIcons.chevronLeft, onClick)
}

/** A quiet pill for the top bar ("Back", "Skip"): lighter than a chunky button, same height. */
@Composable
fun PillButton(label: String, modifier: Modifier = Modifier, icon: (DrawScope.(Color) -> Unit)? = null, onClick: () -> Unit) {
    val p = LocalSpace.current
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = ChildTarget).semantics { role = Role.Button },
        shape = RoundedCornerShape(50),
        color = p.surface.copy(alpha = 0.78f),
        border = BorderStroke(1.5.dp, p.outline.copy(alpha = 0.8f)),
    ) {
        Row(Modifier.padding(start = if (icon != null) 10.dp else 20.dp, end = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Canvas(Modifier.size(24.dp)) { icon(p.text) }
                Spacer(Modifier.width(4.dp))
            }
            Text(label, style = MaterialTheme.typography.labelLarge, color = p.text)
        }
    }
}

// -------------------------------------------------------------------------------------- cards

/**
 * A card that shrinks a little while pressed (a spring, or nothing with reduced motion), with an
 * optional soft colour wash from the top-left corner.
 */
@Composable
fun PressableCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(26.dp),
    tint: Color? = null,
    border: BorderStroke? = null,
    color: Color = LocalSpace.current.surface,
    content: @Composable BoxScope.() -> Unit,
) {
    val reduced = LocalReducedMotion.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed && !reduced) 0.97f else 1f, spring(dampingRatio = 0.6f, stiffness = 600f), label = "scale")
    Surface(
        onClick = onClick,
        modifier = modifier.graphicsLayer { scaleX = scale; scaleY = scale }.semantics { role = Role.Button },
        shape = shape,
        color = color,
        border = border,
        interactionSource = interaction,
    ) {
        Box(
            if (tint == null) Modifier
            else Modifier.background(Brush.linearGradient(listOf(tint.copy(alpha = 0.2f), tint.copy(alpha = 0.04f), Color.Transparent))),
            content = content,
        )
    }
}

/** A rounded tile holding an icon, tinted with the activity's colour. */
@Composable
fun IconBadge(icon: DrawScope.(Color) -> Unit, color: Color, modifier: Modifier = Modifier, size: Dp = 60.dp) {
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.32f))
            .background(Brush.verticalGradient(listOf(color.copy(alpha = 0.3f), color.copy(alpha = 0.12f))))
            .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(size * 0.32f)),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(size * 0.62f)) { icon(color) }
    }
}

/** A small round "go" arrow at the end of a tappable row. Decorative: the row is the button. */
@Composable
fun GoArrow(color: Color, modifier: Modifier = Modifier) {
    Box(modifier.size(36.dp).clip(CircleShape).background(color.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(20.dp)) { ArkIcons.chevronRight(this, color) }
    }
}

/** A big, clearly labelled action with an icon drawn beside the words (never colour alone). */
@Composable
fun BigAction(
    label: String,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    color: Color = LocalSpace.current.accent,
    icon: (DrawScope.(Color) -> Unit)? = null,
    onClick: () -> Unit,
) {
    val p = LocalSpace.current
    PressableCard(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().heightIn(min = 92.dp),
        tint = color,
        border = BorderStroke(1.5.dp, color.copy(alpha = 0.55f)),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                IconBadge(icon, color, size = 62.dp)
                Spacer(Modifier.width(16.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(label, style = MaterialTheme.typography.titleLarge, color = p.text)
                if (supporting != null) Text(supporting, style = MaterialTheme.typography.bodyMedium, color = p.textMuted)
            }
            Spacer(Modifier.width(10.dp))
            GoArrow(color)
        }
    }
}

/** A tall activity tile for a two-column grid: icon on top, then the words. */
@Composable
fun ActivityTile(
    label: String,
    supporting: String,
    color: Color,
    icon: DrawScope.(Color) -> Unit,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val p = LocalSpace.current
    PressableCard(
        onClick = onClick,
        modifier = modifier.heightIn(min = 176.dp),
        tint = color,
        border = BorderStroke(1.5.dp, color.copy(alpha = 0.55f)),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                IconBadge(icon, color, size = 58.dp)
                Spacer(Modifier.weight(1f))
                GoArrow(color)
            }
            Text(label, style = MaterialTheme.typography.titleLarge, color = p.text)
            Text(supporting, style = MaterialTheme.typography.bodyMedium, color = p.textMuted)
        }
    }
}

@Composable
fun InfoCard(
    title: String?,
    body: String,
    modifier: Modifier = Modifier,
    accent: Color = LocalSpace.current.outline,
    icon: (DrawScope.(Color) -> Unit)? = null,
    content: @Composable () -> Unit = {},
) {
    val p = LocalSpace.current
    Surface(
        modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = p.surface.copy(alpha = 0.9f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.7f)),
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (title != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (icon != null) {
                        Canvas(Modifier.size(26.dp)) { icon(if (accent == p.outline) p.accent2 else accent) }
                        Spacer(Modifier.width(10.dp))
                    }
                    Text(title, style = MaterialTheme.typography.titleMedium, color = p.text, modifier = Modifier.semantics { heading() })
                }
            }
            Text(body, style = MaterialTheme.typography.bodyLarge, color = p.textMuted)
            content()
        }
    }
}

// ------------------------------------------------------------------------------------ choices

/** A choice that shows whether it is selected in words (state description) and with a mark and border, not by colour alone. */
@Composable
fun ChoiceButton(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = LocalSpace.current
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = ChildTarget).semantics {
            role = Role.RadioButton
            stateDescription = if (selected) "Selected" else "Not selected"
        },
        shape = RoundedCornerShape(18.dp),
        color = if (selected) p.surfaceHigh else p.surface.copy(alpha = 0.9f),
        border = BorderStroke(if (selected) 2.5.dp else 1.5.dp, if (selected) p.accent else p.outline),
    ) {
        Box(if (selected) Modifier.background(p.accent.copy(alpha = 0.1f)) else Modifier) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Canvas(Modifier.size(26.dp)) {
                    val r = size.minDimension / 2
                    if (selected) {
                        drawCircle(p.accent, r)
                        ArkIcons.check(this, p.onAccent)
                    } else {
                        drawCircle(p.outline, r - 1.5.dp.toPx(), style = Stroke(2.dp.toPx()))
                    }
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    text,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                    color = p.text,
                )
            }
        }
    }
}

/** "Simple explanation" / "More detail" switch, inside the same screen: one pill, two halves. */
@Composable
fun DetailSwitch(showDetail: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    SegmentedChoice(listOf("Simple explanation", "More detail"), if (showDetail) 1 else 0, { onChange(it == 1) }, modifier)
}

/** A pill with two or three options; the chosen one is filled. Read out as radio buttons. */
@Composable
fun SegmentedChoice(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val p = LocalSpace.current
    val pill = RoundedCornerShape(50)
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(p.surface.copy(alpha = 0.9f))
            .border(1.5.dp, p.outline, RoundedCornerShape(28.dp)).padding(4.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for ((i, label) in options.withIndex()) {
            val on = i == selected
            Box(
                Modifier.weight(1f).heightIn(min = 48.dp).clip(pill)
                    .background(if (on) Brush.verticalGradient(listOf(p.light(p.accent), p.accent)) else Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent)))
                    .selectable(selected = on, role = Role.RadioButton, onClick = { onSelect(i) })
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = MaterialTheme.typography.titleSmall, color = if (on) p.onAccent else p.text, textAlign = TextAlign.Center)
            }
        }
    }
}

// ------------------------------------------------------------------------------- small parts

/** The app's name as live text: "Ark" in the accent colour, "Space Trace" in the text colour. */
@Composable
fun ArkWordmark(modifier: Modifier = Modifier, style: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.titleLarge) {
    val p = LocalSpace.current
    Text(
        androidx.compose.ui.text.buildAnnotatedString {
            pushStyle(androidx.compose.ui.text.SpanStyle(color = p.accent, fontWeight = FontWeight.Bold))
            append("Ark ")
            pop()
            pushStyle(androidx.compose.ui.text.SpanStyle(color = p.text, fontWeight = FontWeight.SemiBold))
            append("Space Trace")
            pop()
        },
        style = style,
        modifier = modifier,
    )
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.headlineSmall,
        color = LocalSpace.current.text,
        modifier = modifier.padding(top = 12.dp, bottom = 2.dp).semantics { heading() },
    )
}

/** A small rounded label, e.g. "Demo data · Replay" or "For London". Text always carries the meaning. */
@Composable
fun Tag(text: String, modifier: Modifier = Modifier, color: Color = LocalSpace.current.accent, icon: (DrawScope.(Color) -> Unit)? = null) {
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.16f))
            .border(1.dp, color.copy(alpha = 0.6f), RoundedCornerShape(50))
            .padding(start = if (icon != null) 8.dp else 12.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Canvas(Modifier.size(18.dp)) { icon(color) }
            Spacer(Modifier.width(6.dp))
        } else {
            Box(Modifier.size(8.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = MaterialTheme.typography.labelMedium, color = LocalSpace.current.text)
    }
}

/** A word from the word list, as a tappable chip with a book. Read out as "Word: …". */
@Composable
fun WordChip(term: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = LocalSpace.current
    PressableCard(
        onClick = onClick,
        modifier = modifier.heightIn(min = ChildTarget).semantics { contentDescription = "Word: $term" },
        shape = RoundedCornerShape(50),
        tint = p.accent4,
        border = BorderStroke(1.5.dp, p.accent4.copy(alpha = 0.6f)),
    ) {
        Row(Modifier.heightIn(min = ChildTarget).padding(start = 14.dp, end = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(24.dp)) { ArkIcons.book(this, p.accent4) }
            Spacer(Modifier.width(8.dp))
            Text(term, style = MaterialTheme.typography.labelLarge, color = p.text)
        }
    }
}

/** A rounded bar that fills from the left. Read out as a progress value. */
@Composable
fun ProgressBar(fraction: Float, modifier: Modifier = Modifier, color: Color = LocalSpace.current.accent, height: Dp = 12.dp) {
    val p = LocalSpace.current
    val f = fraction.coerceIn(0f, 1f)
    Box(
        modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(50)).background(p.surfaceHigh)
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(f, 0f..1f) },
    ) {
        if (f > 0f) Box(Modifier.fillMaxWidth(f).fillMaxHeight().clip(RoundedCornerShape(50)).background(Brush.horizontalGradient(listOf(p.shade(color, 0.12f), p.light(color, 0.1f)))))
    }
}

/** One short bar per part, filled up to and including [current]. Decorative: the words say "Part x of n". */
@Composable
fun StepDots(count: Int, current: Int, modifier: Modifier = Modifier, color: Color = LocalSpace.current.accent) {
    val p = LocalSpace.current
    if (count > 14) {
        ProgressBar((current + 1f) / count, modifier, color, 8.dp)
        return
    }
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (i in 0 until count) {
            Box(
                Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(50))
                    .background(if (i <= current) color else p.surfaceHigh),
            )
        }
    }
}

/** Pip with a speech bubble beside it. The words are ordinary text; Pip is decorative here. */
@Composable
fun PipSays(
    text: String,
    modifier: Modifier = Modifier,
    title: String? = null,
    state: String = "wave",
    pipSize: Dp = 76.dp,
    content: @Composable () -> Unit = {},
) {
    val p = LocalSpace.current
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Pip(Modifier.size(pipSize), state, description = null)
        Spacer(Modifier.width(6.dp))
        Surface(
            Modifier.weight(1f).padding(top = 10.dp),
            shape = RoundedCornerShape(topStart = 6.dp, topEnd = 24.dp, bottomEnd = 24.dp, bottomStart = 24.dp),
            color = p.surfaceHigh.copy(alpha = 0.95f),
            border = BorderStroke(1.dp, p.outline.copy(alpha = 0.8f)),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (title != null) Text(title, style = MaterialTheme.typography.titleMedium, color = p.accent, modifier = Modifier.semantics { heading() })
                Text(text, style = MaterialTheme.typography.bodyLarge, color = p.text)
                content()
            }
        }
    }
}

/** A soft callout for feedback after a choice: a coloured edge and the words. */
@Composable
fun Callout(text: String, modifier: Modifier = Modifier, color: Color = LocalSpace.current.accent2) {
    val p = LocalSpace.current
    Text(
        text,
        style = MaterialTheme.typography.bodyLarge,
        color = p.text,
        modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(color.copy(alpha = 0.12f))
            .drawBehind { drawRect(color, size = androidx.compose.ui.geometry.Size(6.dp.toPx(), size.height)) }
            .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
            .padding(start = 20.dp, end = 14.dp, top = 14.dp, bottom = 14.dp),
    )
}

/** A rounded text field with a leading icon (search by default). */
@Composable
fun ArkTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    icon: DrawScope.(Color) -> Unit = ArkIcons.search,
) {
    val p = LocalSpace.current
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        leadingIcon = { Canvas(Modifier.size(24.dp)) { icon(p.textMuted) } },
        shape = RoundedCornerShape(20.dp),
        textStyle = MaterialTheme.typography.bodyLarge,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = p.surface,
            unfocusedContainerColor = p.surface.copy(alpha = 0.85f),
            focusedBorderColor = p.accent,
            unfocusedBorderColor = p.outline,
            focusedLabelColor = p.accent,
            unfocusedLabelColor = p.textMuted,
            cursorColor = p.accent,
        ),
        modifier = modifier.fillMaxWidth().heightIn(min = 60.dp),
    )
}

// ------------------------------------------------------------------------------- reading aloud

@Composable
fun ReadToMeButton(speaking: Boolean, available: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = LocalSpace.current
    if (!available) {
        Text(
            "Reading aloud is not available on this device without the internet, so the words are shown here instead.",
            style = MaterialTheme.typography.bodySmall,
            color = p.textMuted,
            modifier = modifier,
        )
        return
    }
    PressableCard(
        onClick = onClick,
        modifier = modifier.heightIn(min = ChildTarget),
        shape = RoundedCornerShape(50),
        color = if (speaking) p.accent2.copy(alpha = 0.28f) else p.surface.copy(alpha = 0.9f),
        tint = p.accent2,
        border = BorderStroke(1.5.dp, p.accent2.copy(alpha = if (speaking) 1f else 0.6f)),
    ) {
        Row(Modifier.heightIn(min = ChildTarget).padding(start = 8.dp, end = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(p.accent2), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(24.dp)) { ArkIcons.speaker(speaking)(this, p.onAccent) }
            }
            Spacer(Modifier.width(12.dp))
            Text(if (speaking) "Stop reading" else "Read it to me", style = MaterialTheme.typography.labelLarge, color = p.text)
        }
    }
}

/** Shows the narration text with the word being spoken highlighted (transcript). */
@Composable
fun NarrationText(text: String, range: IntRange?, modifier: Modifier = Modifier) {
    val p = LocalSpace.current
    val annotated = androidx.compose.ui.text.buildAnnotatedString {
        if (range == null || range.first < 0 || range.last >= text.length) {
            append(text)
        } else {
            append(text.substring(0, range.first))
            pushStyle(androidx.compose.ui.text.SpanStyle(background = p.accent.copy(alpha = 0.35f), fontWeight = FontWeight.Bold))
            append(text.substring(range.first, range.last + 1))
            pop()
            append(text.substring(range.last + 1))
        }
    }
    Text(annotated, style = MaterialTheme.typography.bodyLarge, color = p.text, modifier = modifier)
}

fun DrawScope.drawStar(center: Offset, radius: Float, color: Color, points: Int = 5) {
    val path = Path()
    for (i in 0 until points * 2) {
        val rr = if (i % 2 == 0) radius else radius * 0.45f
        val a = Math.PI / points * i - Math.PI / 2
        val x = center.x + (rr * kotlin.math.cos(a)).toFloat()
        val y = center.y + (rr * kotlin.math.sin(a)).toFloat()
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    drawPath(path, color)
}
