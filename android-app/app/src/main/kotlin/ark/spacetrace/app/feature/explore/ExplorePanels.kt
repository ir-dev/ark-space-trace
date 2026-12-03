package ark.spacetrace.app.feature.explore

import ark.spacetrace.app.data.EarthStyle
import ark.spacetrace.app.data.RealEarthPicture
import ark.spacetrace.app.ui.pictures.ObjectPicture
import ark.spacetrace.app.ui.pictures.ObjectPictureCard
import ark.spacetrace.app.ui.pictures.ObjectPictureThumb
import ark.spacetrace.app.ui.pictures.ObjectPictures
import androidx.compose.material3.TextButton
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ark.spacetrace.app.feature.sky.SkyWords
import ark.spacetrace.app.speech.Narrator
import ark.spacetrace.app.ui.components.ArkIcons
import ark.spacetrace.app.ui.components.ChildTarget
import ark.spacetrace.app.ui.components.ChoiceButton
import ark.spacetrace.app.ui.components.DetailSwitch
import ark.spacetrace.app.ui.components.NarrationText
import ark.spacetrace.app.ui.components.Pip
import ark.spacetrace.app.ui.components.PrimaryButton
import ark.spacetrace.app.ui.components.ReadToMeButton
import ark.spacetrace.app.ui.components.SecondaryButton
import ark.spacetrace.app.ui.components.SegmentedChoice
import ark.spacetrace.app.ui.components.StepDots
import ark.spacetrace.app.ui.components.Tag
import ark.spacetrace.app.ui.theme.LocalSpace
import ark.spacetrace.app.ui.theme.SpacePalette
import ark.spacetrace.catalog.CatalogObject
import ark.spacetrace.catalog.ObjectType
import ark.spacetrace.sky.scene.SceneScale
import java.time.Duration
import java.time.ZoneId
import kotlin.math.roundToInt

// ------------------------------------------------------------------------------ sheet frame

/**
 * A panel over the bottom of the screen, or over the controls at the side when the screen is wide
 * (a phone on its side, a tablet). Tapping outside or "Close" closes it. The scene stays visible
 * above or beside it, so a child sees what a control does.
 */
@Composable
internal fun ExploreSheet(
    title: String,
    onClose: () -> Unit,
    /** Share of the screen's height the sheet may cover. Controls that change the picture stay low, so the picture can be watched. */
    maxFraction: Float = 0.72f,
    scrim: Float = 0.3f,
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = LocalSpace.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val maxH = maxHeight * maxFraction
        val wide = maxWidth >= 640.dp && maxWidth > maxHeight // the same rule as the screen's layout
        val roomy = maxWidth >= 900.dp
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = scrim))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClickLabel = "Close", onClick = onClose),
        )
        Surface(
            if (wide) Modifier.align(Alignment.CenterEnd).windowInsetsPadding(WindowInsets.safeDrawing).width(if (roomy) 400.dp else 340.dp).fillMaxHeight()
            else Modifier.align(Alignment.BottomCenter).widthIn(max = 720.dp).fillMaxWidth().heightIn(max = maxH),
            shape = if (wide) RoundedCornerShape(24.dp) else RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            color = p.surface,
            border = BorderStroke(1.dp, p.outline),
        ) {
            // The title and "Close" stay put; only what is below them scrolls.
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = MaterialTheme.typography.headlineSmall, color = p.text, modifier = Modifier.weight(1f).semantics { heading() })
                    SecondaryButton("Close", onClick = onClose)
                }
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    content = content,
                )
            }
        }
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, color = LocalSpace.current.text, modifier = Modifier.padding(top = 6.dp).semantics { heading() })
}

@Composable
private fun Body(text: String, muted: Boolean = true) {
    val p = LocalSpace.current
    Text(text, style = MaterialTheme.typography.bodyLarge, color = if (muted) p.textMuted else p.text)
}

// ------------------------------------------------------------------------------ shapes

internal fun typeColour(t: ObjectType, p: SpacePalette): Color = when (t) {
    ObjectType.PAYLOAD -> p.accent2
    ObjectType.ROCKET_BODY -> p.accent3
    ObjectType.DEBRIS -> p.accent4
    ObjectType.UNKNOWN, ObjectType.NOT_PROVIDED -> p.textMuted
}

/** The same four shapes the scene draws, for legends, filters and lists: never colour alone. */
internal fun DrawScope.objectShape(t: ObjectType, p: SpacePalette, filled: Boolean = true) {
    val c = Offset(size.width / 2, size.height / 2)
    val r = size.minDimension * 0.24f
    val colour = typeColour(t, p)
    val path = Path().apply {
        when (t) {
            ObjectType.PAYLOAD -> addRect(Rect(c.x - r * 0.85f, c.y - r * 0.85f, c.x + r * 0.85f, c.y + r * 0.85f))
            ObjectType.ROCKET_BODY -> { moveTo(c.x, c.y - r * 1.15f); lineTo(c.x + r, c.y + r * 0.8f); lineTo(c.x - r, c.y + r * 0.8f); close() }
            ObjectType.DEBRIS -> { moveTo(c.x, c.y - r * 1.1f); lineTo(c.x + r, c.y); lineTo(c.x, c.y + r * 1.1f); lineTo(c.x - r, c.y); close() }
            else -> addOval(Rect(c.x - r, c.y - r, c.x + r, c.y + r))
        }
    }
    val stroke = size.minDimension * 0.07f
    if (filled) drawPath(path, colour) else drawPath(path, colour, style = Stroke(stroke))
    if (t == ObjectType.PAYLOAD) {
        drawLine(colour, Offset(c.x - r * 1.9f, c.y), Offset(c.x - r * 1.1f, c.y), stroke * 2.2f)
        drawLine(colour, Offset(c.x + r * 1.1f, c.y), Offset(c.x + r * 1.9f, c.y), stroke * 2.2f)
    }
}

private val TYPE_OF_KEY = mapOf(
    "payload" to ObjectType.PAYLOAD,
    "rocket_body" to ObjectType.ROCKET_BODY,
    "debris" to ObjectType.DEBRIS,
    "unknown" to ObjectType.UNKNOWN,
)

private val SHAPE_WORDS = mapOf(
    "payload" to "Square with panels",
    "rocket_body" to "Triangle",
    "debris" to "Diamond",
    "unknown" to "Circle",
)

// ------------------------------------------------------------------------------ bar and pad

internal object ExploreIcons {
    val list: DrawScope.(Color) -> Unit = { c ->
        val w = size.width; val h = size.height
        for (i in 0..2) {
            drawCircle(c, w * 0.07f, Offset(w * 0.15f, h * (0.25f + i * 0.25f)))
            drawLine(c, Offset(w * 0.32f, h * (0.25f + i * 0.25f)), Offset(w * 0.92f, h * (0.25f + i * 0.25f)), w * 0.08f)
        }
    }
    val sliders: DrawScope.(Color) -> Unit = { c ->
        val w = size.width; val h = size.height
        val knobs = floatArrayOf(0.68f, 0.34f, 0.56f)
        for (i in 0..2) {
            val y = h * (0.24f + i * 0.26f)
            drawLine(c, Offset(w * 0.1f, y), Offset(w * 0.9f, y), w * 0.07f)
            drawCircle(c, w * 0.12f, Offset(w * knobs[i], y))
        }
    }
}

/** A big icon-and-words button for the bar under the scene. [selected] is said in words too. */
@Composable
internal fun ExploreBarButton(label: String, icon: DrawScope.(Color) -> Unit, modifier: Modifier = Modifier, selected: Boolean? = null, onClick: () -> Unit) {
    val p = LocalSpace.current
    val on = selected == true
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (on) p.surfaceHigh else p.surface.copy(alpha = 0.92f),
        border = BorderStroke(if (on) 3.dp else 1.dp, if (on) p.accent else p.outline),
        modifier = modifier.heightIn(min = 64.dp).semantics {
            role = Role.Button
            if (selected != null) stateDescription = if (on) "On" else "Off"
        },
    ) {
        Column(Modifier.padding(horizontal = 6.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            val tint = if (on) p.accent else p.text
            Canvas(Modifier.size(24.dp)) { icon(tint) }
            Text(label, style = MaterialTheme.typography.labelMedium, color = tint, maxLines = 2, textAlign = TextAlign.Center)
        }
    }
}

/**
 * Buttons that do everything a finger can do on the scene (brief §6: no interaction is
 * gesture-only): turn four ways, zoom in and out. Each has a symbol and a word.
 */
@Composable
internal fun CameraPad(onTurn: (Double, Double) -> Unit, onZoom: (Double) -> Unit, modifier: Modifier = Modifier) {
    val p = LocalSpace.current
    Surface(shape = RoundedCornerShape(16.dp), color = p.surface.copy(alpha = 0.86f), border = BorderStroke(1.dp, p.outline), modifier = modifier) {
        Column(Modifier.padding(3.dp)) {
            Row {
                // "Left" slides the ground to the left, as a finger dragging left does.
                PadButton("◀", "Left", "Turn left") { onTurn(TURN_STEP_DEG, 0.0) }
                PadButton("▲", "Up", "Turn up") { onTurn(0.0, -TILT_STEP_DEG) }
                PadButton("▶", "Right", "Turn right") { onTurn(-TURN_STEP_DEG, 0.0) }
            }
            Row {
                PadButton("−", "Out", "Zoom out") { onZoom(1.0 / ZOOM_STEP) }
                PadButton("▼", "Down", "Turn down") { onTurn(0.0, TILT_STEP_DEG) }
                PadButton("+", "In", "Zoom in") { onZoom(ZOOM_STEP) }
            }
        }
    }
}

private const val TURN_STEP_DEG = 15.0
private const val TILT_STEP_DEG = 10.0
private const val ZOOM_STEP = 1.25

@Composable
private fun PadButton(symbol: String, word: String, description: String, onClick: () -> Unit) {
    val p = LocalSpace.current
    Column(
        Modifier.size(ChildTarget).clip(RoundedCornerShape(12.dp))
            .clickable(onClickLabel = description, role = Role.Button, onClick = onClick)
            .clearAndSetSemantics { contentDescription = description; role = Role.Button },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(symbol, style = MaterialTheme.typography.titleMedium, color = p.text)
        Text(word, style = MaterialTheme.typography.labelSmall, color = p.textMuted, maxLines = 1)
    }
}

/** A flat, word-first button for the corners of the scene ("Reset view", "Back to Earth"). */
@Composable
internal fun SceneButton(label: String, modifier: Modifier = Modifier, selected: Boolean = false, onClick: () -> Unit) {
    val p = LocalSpace.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = p.surface.copy(alpha = 0.86f),
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) p.accent else p.outline),
        modifier = modifier.heightIn(min = ChildTarget).semantics { role = Role.Button },
    ) {
        Box(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = p.text, textAlign = TextAlign.Center)
        }
    }
}

/** A wide, quiet button at the top of the open panel that folds it away ([down]) or opens it. Words and an arrow. */
@Composable
internal fun FoldButton(label: String, down: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = LocalSpace.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = p.surfaceHigh,
        border = BorderStroke(1.dp, p.outline),
        modifier = modifier.fillMaxWidth().heightIn(min = ChildTarget).semantics { role = Role.Button },
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            Text(if (down) "▼" else "▲", style = MaterialTheme.typography.labelLarge, color = p.accent, modifier = Modifier.clearAndSetSemantics { })
            Spacer(Modifier.width(8.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, color = p.text)
        }
    }
}

/**
 * The folded panel: a short strip that leaves the screen to the picture. It names what is chosen
 * (with its picture or its shape), and opens the whole panel when tapped; [onClose] lets go of the
 * chosen object without opening anything.
 */
@Composable
internal fun PanelStrip(
    title: String,
    line: String,
    picture: ObjectPicture?,
    shape: ObjectType?,
    onOpen: () -> Unit,
    onClose: (() -> Unit)?,
    modifier: Modifier = Modifier,
    openLabel: String = "More",
) {
    val p = LocalSpace.current
    Surface(shape = RoundedCornerShape(20.dp), color = p.surface.copy(alpha = 0.94f), border = BorderStroke(1.dp, p.outline), modifier = modifier) {
        Row(Modifier.padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).heightIn(min = ChildTarget).clip(RoundedCornerShape(14.dp))
                    .clickable(onClickLabel = "Show more about it", role = Role.Button, onClick = onOpen),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when {
                    picture != null -> ObjectPictureThumb(picture, 48.dp)
                    shape != null -> Canvas(Modifier.size(32.dp)) { objectShape(shape, p) }
                }
                if (picture != null || shape != null) Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(line, style = MaterialTheme.typography.bodyMedium, color = p.textMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Text("▲ $openLabel", style = MaterialTheme.typography.labelLarge, color = p.accent, modifier = Modifier.padding(horizontal = 8.dp).clearAndSetSemantics { })
            }
            if (onClose != null) {
                TextButton(onClick = onClose, modifier = Modifier.size(ChildTarget).semantics { contentDescription = "Close" }) {
                    Text("✕", style = MaterialTheme.typography.titleMedium, color = p.text)
                }
            }
        }
    }
}

/** The choice between the real picture of one day and the cloud-free map, with what each one is. */
@Composable
internal fun EarthControls(style: EarthStyle, picture: RealEarthPicture, newerAllowed: Boolean, onStyle: (EarthStyle) -> Unit) {
    Heading("Earth")
    SegmentedChoice(listOf("Real picture", "Map"), if (style == EarthStyle.REAL_DAY) 0 else 1, { onStyle(if (it == 0) EarthStyle.REAL_DAY else EarthStyle.MAP) })
    Body(ExploreWords.earthExplain(style, picture), muted = false)
    if (style == EarthStyle.REAL_DAY) Body(if (newerAllowed) ExploreWords.EARTH_NEWER_ON else ExploreWords.EARTH_NEWER_OFF)
    Body(ExploreWords.EARTH_NIGHT_EXPLAIN)
}

// ------------------------------------------------------------------------------ time

/** The time label above the scene. Anything but the real time gets the caution colour and the words "Simulated time". */
@Composable
internal fun TimeBadge(text: String, simulated: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = LocalSpace.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (simulated) p.caution else p.surface.copy(alpha = 0.92f),
        border = BorderStroke(2.dp, if (simulated) p.caution else p.good),
        modifier = modifier.heightIn(min = ChildTarget).semantics { role = Role.Button },
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            val ink = if (simulated) p.onAccent else p.text
            Canvas(Modifier.size(22.dp)) { ArkIcons.clock(this, ink) }
            Spacer(Modifier.width(8.dp))
            Text(
                text,
                style = MaterialTheme.typography.labelLarge,
                color = ink,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite; contentDescription = "$text. Opens the time controls." },
            )
        }
    }
}

@Composable
internal fun TimeControls(now: ExploreNow, zone: ZoneId, note: String?, onNow: () -> Unit, onOffset: (Long) -> Unit, onSpeed: (Double) -> Unit) {
    val p = LocalSpace.current
    val clock = now.clock
    val replay = clock.replayOf != null
    Text(
        ExploreTimeText.badge(now.kind, now.at, now.wall, zone, clock.speed, clock.following),
        style = MaterialTheme.typography.titleMedium,
        color = if (clock.simulated) p.caution else p.good,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
    Heading("Speed")
    val speed = if (clock.following) 1.0 else clock.speed
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ChoiceButton("Pause", speed == 0.0) { onSpeed(0.0) }
        ChoiceButton("Real speed ×1", speed == 1.0) { onSpeed(1.0) }
        ChoiceButton("Fast ×60", speed == 60.0) { onSpeed(60.0) }
        ChoiceButton("Very fast ×600", speed == 600.0) { onSpeed(600.0) }
    }
    Body(
        when (speed) {
            0.0 -> "Time is standing still."
            1.0 -> "One second in the scene takes one real second. Things move very slowly on the screen."
            60.0 -> "One minute passes every second. The space station goes around Earth in about a minute and a half."
            else -> "Ten minutes pass every second. Earth's day and night sweep around in under three minutes."
        },
    )

    Heading("Move through time")
    val base = clock.base(now.wall)
    val fromHours = Duration.between(base, clock.from).toMinutes() / 60f
    val toHours = Duration.between(base, clock.to).toMinutes() / 60f
    val hours = (Duration.between(base, now.at).toMinutes() / 60f).coerceIn(fromHours, toHours)
    val where = when {
        hours > 0.05f -> "${ExploreWords.oneDecimal(hours.toDouble())} hours ${if (replay) "after the start" else "from now"}"
        hours < -0.05f -> "${ExploreWords.oneDecimal(-hours.toDouble())} hours ${if (replay) "before the start" else "ago"}"
        else -> if (replay) "the start of the replay" else "now"
    }
    Body("Time in the scene: $where", muted = false)
    if (toHours - fromHours > 0.1f) {
        Slider(
            value = hours,
            onValueChange = { onOffset((it * 60f).roundToInt().toLong()) },
            valueRange = fromHours..toHours,
            modifier = Modifier.semantics {
                contentDescription = "Move through time, from ${ExploreWords.oneDecimal(-fromHours.toDouble())} hours back to ${ExploreWords.oneDecimal(toHours.toDouble())} hours ahead"
            },
        )
        val minutes = Duration.between(base, now.at).toMinutes()
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryButton("− 1 hour") { onOffset(minutes - 60) }
            SecondaryButton("+ 1 hour") { onOffset(minutes + 60) }
            PrimaryButton(if (replay) "Back to the start" else "Now", onClick = onNow)
        }
        Body(
            "The slider goes from ${ExploreTimeText.dateTime(clock.from, zone)} to ${ExploreTimeText.dateTime(clock.to, zone)}: " +
                "at most one day back and two days ahead, and less where the orbit data stop being good enough.",
        )
    } else {
        Body("The orbit data are too old to move through time.")
    }
    Heading("The time in the scene")
    Body("Your clock: ${ExploreTimeText.dateTime(now.at, zone)}", muted = false)
    Body("World clock: ${ExploreTimeText.utc(now.at)}", muted = false)
    Body(
        when {
            replay -> "The orbit data in this app are from an earlier day. They are too old to work out where things are today, so you see a replay of their own day."
            clock.following -> "The scene shows where things are predicted to be right now. Speed time up to watch them go around."
            else -> "The scene is not showing the real time now. It is a prediction for the time above."
        },
    )
    if (note != null) Text(note, style = MaterialTheme.typography.bodyLarge, color = p.caution, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
}

// ------------------------------------------------------------------------------ filters and legend

/** A filter that shows its shape, its words and how many there are. Read out as a switch. */
@Composable
private fun FilterToggle(
    label: String,
    supporting: String?,
    on: Boolean,
    shape: (DrawScope.() -> Unit)?,
    onWord: String = "Shown",
    offWord: String = "Hidden",
    onToggle: () -> Unit,
) {
    val p = LocalSpace.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (on) p.surfaceHigh else p.surface,
        border = BorderStroke(if (on) 2.dp else 1.dp, if (on) p.accent else p.outline),
        modifier = Modifier.fillMaxWidth().heightIn(min = ChildTarget).clip(RoundedCornerShape(16.dp))
            .toggleable(value = on, role = Role.Switch, onValueChange = { onToggle() }),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (shape != null) {
                Canvas(Modifier.size(32.dp)) { shape() }
                Spacer(Modifier.width(10.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.titleMedium, color = p.text)
                if (supporting != null) Text(supporting, style = MaterialTheme.typography.bodyMedium, color = p.textMuted)
            }
            Spacer(Modifier.width(10.dp))
            Text(if (on) onWord else offWord, style = MaterialTheme.typography.labelLarge, color = if (on) p.accent else p.textMuted)
        }
    }
}

@Composable
internal fun ShowControls(
    options: ExploreOptions,
    summary: SceneSummary,
    onType: (String) -> Unit,
    onRegion: (OrbitRegion) -> Unit,
    onEverything: () -> Unit,
    onScale: (SceneScale) -> Unit,
    onSeeThrough: (Boolean) -> Unit,
) {
    val p = LocalSpace.current
    Heading("Kinds of things")
    for (key in listOf("payload", "rocket_body", "debris", "unknown")) {
        val type = TYPE_OF_KEY.getValue(key)
        FilterToggle(
            label = SkyWords.filterName(key),
            supporting = "${SHAPE_WORDS.getValue(key)} · ${summary.placedByType[key] ?: 0} now",
            on = key in options.types,
            shape = { objectShape(type, p) },
            onToggle = { onType(key) },
        )
    }
    Heading("How high they fly")
    for (r in OrbitRegion.entries) {
        FilterToggle(
            label = ExploreWords.regionName(r),
            supporting = "${ExploreWords.regionExplain(r)} · ${summary.placedByRegion[r] ?: 0} now",
            on = r in options.regions,
            shape = null,
            onToggle = { onRegion(r) },
        )
    }
    SecondaryButton("Show everything", onClick = onEverything)

    Heading("Distances")
    SegmentedChoice(listOf("Overview", "True scale"), if (options.scale == SceneScale.OVERVIEW) 0 else 1, { onScale(if (it == 0) SceneScale.OVERVIEW else SceneScale.TRUE_SCALE) })
    Body(ExploreWords.scaleExplain(options.scale))

    Heading("Behind Earth")
    FilterToggle(
        label = "See through Earth",
        supporting = "Also draws what Earth is hiding, as empty shapes",
        on = options.seeThrough,
        shape = { objectShape(ObjectType.PAYLOAD, p, filled = false) },
        onWord = "On",
        offWord = "Off",
        onToggle = { onSeeThrough(!options.seeThrough) },
    )
    Body(ExploreWords.SEE_THROUGH_EXPLAIN)
}

/** Legend: shape AND colour AND words (brief §4, §5: distinct non-colour-only symbols and a legend). */
@Composable
internal fun ExploreLegend(attribution: String?, demo: Boolean) {
    val p = LocalSpace.current
    Heading("What the shapes mean")
    val rows = listOf(
        ObjectType.PAYLOAD to "Square with panels: a satellite",
        ObjectType.ROCKET_BODY to "Triangle: a rocket part",
        ObjectType.DEBRIS to "Diamond: space debris",
        ObjectType.UNKNOWN to "Circle: unknown type",
    )
    for ((t, words) in rows) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(32.dp)) { objectShape(t, p) }
            Spacer(Modifier.width(10.dp))
            Text(words, style = MaterialTheme.typography.bodyLarge, color = p.text)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(32.dp)) { objectShape(ObjectType.DEBRIS, p, filled = false) }
        Spacer(Modifier.width(10.dp))
        Text("Empty shape: behind Earth (only drawn with See through Earth)", style = MaterialTheme.typography.bodyLarge, color = p.text)
    }
    val lines = listOfNotNull(
        "Yellow ring: the one you chose.",
        "Faded shapes (only during a tour): not what the tour stop is about.",
        "Yellow line: the path it is flying around Earth. It is one lap, drawn where the orbit is now.",
        "Line on the ground: the places it flies over. Bright is where it goes next, faint is where it has been.",
        "Thin line straight down: the place on the ground right below it.",
        "The dark side of Earth is where it is night at the time shown.",
        ExploreWords.MARKERS_ENLARGED_WHY,
        "The map of Earth is a drawing made from Natural Earth map data, not a photo. The stars behind are decoration, not a star map.",
        ExploreWords.PREDICTION_NOT_PICTURE,
        "Only the catalogued objects in this app's data are shown. There is much more debris too small to track.",
        if (demo) "This app is using demo data from a fixed day." else null,
        attribution,
    )
    for (l in lines) Text("• $l", style = MaterialTheme.typography.bodyMedium, color = p.textMuted)
}

// ------------------------------------------------------------------------------ rows and lists

/** One row of "What's around Earth" or of the overlap chooser. */
@Composable
internal fun ExploreObjectRow(obj: CatalogObject, line: String, onClick: () -> Unit) {
    val p = LocalSpace.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = p.surfaceHigh,
        border = BorderStroke(1.dp, p.outline),
        modifier = Modifier.fillMaxWidth().heightIn(min = ChildTarget).semantics { role = Role.Button },
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(30.dp)) { objectShape(obj.type, p) }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(obj.name, style = MaterialTheme.typography.titleMedium, color = p.text)
                Text(line, style = MaterialTheme.typography.bodyMedium, color = p.textMuted)
            }
        }
    }
}

/** The accessible list of everything drawn, nearest to the ground first, grouped by how high it flies. */
@Composable
internal fun AroundEarthList(rows: List<ExploreRow>?, summary: SceneSummary, onPick: (Long) -> Unit) {
    if (rows == null || !summary.counted) {
        Body("Making the list…")
        return
    }
    val notPlaced = summary.usable - summary.placed
    Body(
        if (rows.isEmpty()) "Nothing is drawn with the filters in use. Open \"Show\" to bring things back."
        else "${ExploreWords.things(rows.size)} from the app's catalogue are around Earth at the time shown, with the filters in use. The lowest come first.",
    )
    if (notPlaced > 0) Body("$notPlaced more ${if (notPlaced == 1) "is" else "are"} left out, because the orbit data do not reach the time shown.")
    for (region in OrbitRegion.entries) {
        val group = rows.filter { it.region == region }
        if (group.isEmpty()) continue
        Heading("${ExploreWords.regionName(region)}: ${group.size}")
        for (row in group.take(LIST_ROWS_PER_REGION)) {
            ExploreObjectRow(row.obj, "${SkyWords.typeName(row.obj.type)} · ${ExploreWords.km(row.heightKm)} above the ground") { onPick(row.obj.id) }
        }
        if (group.size > LIST_ROWS_PER_REGION) Body("…and ${group.size - LIST_ROWS_PER_REGION} more in ${ExploreWords.regionName(region).lowercase()}. Use \"Show\" to see fewer kinds at once.")
    }
}

private const val LIST_ROWS_PER_REGION = 30

// ------------------------------------------------------------------------------ the chosen object

@Composable
internal fun ObjectCard(
    card: ExploreCard,
    zone: ZoneId,
    demo: Boolean,
    following: Boolean,
    seeThrough: Boolean,
    moreDetail: Boolean,
    onMoreDetail: (Boolean) -> Unit,
    onClose: () -> Unit,
    onFollow: (Boolean) -> Unit,
    onOpenDetails: () -> Unit,
    onShowInSky: () -> Unit,
    onLesson: (String) -> Unit,
) {
    val p = LocalSpace.current
    val o = card.obj
    val st = card.state
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(36.dp)) { objectShape(o.type, p) }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(o.name, style = MaterialTheme.typography.titleLarge, color = p.text, modifier = Modifier.semantics { heading() })
                Text("Catalogue number ${o.id}", style = MaterialTheme.typography.bodyMedium, color = p.textMuted)
            }
            SecondaryButton("Close", onClick = onClose)
        }
        ObjectPictures.of(o)?.let { ObjectPictureCard(it) }
        // Type and status are two separate facts, each with its own label (brief §5).
        FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Type: ${SkyWords.typeName(o.type)}", style = MaterialTheme.typography.bodyLarge, color = p.text)
            Text("Status: ${SkyWords.statusName(o.opsStatus)}", style = MaterialTheme.typography.bodyLarge, color = p.text)
        }
        when {
            !card.hasElements -> Body(ExploreWords.NO_ELEMENTS, muted = false)
            st == null -> Body(ExploreWords.NO_POSITION, muted = false)
            else -> {
                Body("Height above the ground: ${ExploreWords.km(st.subPoint.heightKm)}", muted = false)
                Body("Speed: ${ExploreWords.speed(st.inertialSpeedKmS)}", muted = false)
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (st != null) {
                if (following) SecondaryButton("Stop following") { onFollow(false) } else PrimaryButton("Follow") { onFollow(true) }
            }
            SecondaryButton("Open details", onClick = onOpenDetails)
            SecondaryButton("Show in sky", onClick = onShowInSky)
            val (lesson, _) = SkyWords.lessonFor(o)
            SecondaryButton("Learn how this kind works") { onLesson(lesson) }
        }
        if (st != null) {
            card.family?.let { Body("Orbit: ${ExploreWords.familyName(it)}" + if (card.sunSynchronous) ", keeping step with the Sun" else "", muted = false) }
            Body(ExploreWords.light(st.illumination) + " at the time shown.")
            if (card.behindEarth && !seeThrough) Body("It is behind Earth from here. Turn the view, or press Follow, to find it.")
        }
        card.epoch?.let { epoch ->
            Body(ExploreWords.elementAge(epoch, card.at) + (st?.let { " " + ExploreWords.span(it.span) } ?: ""))
        }
        if (demo) Tag("Demo data with a fixed date", color = p.caution)
        DetailSwitch(moreDetail, onMoreDetail)
        if (moreDetail) {
            val rows = buildList {
                o.intlDes?.let { add("International designator" to it) }
                add("Type (catalogue)" to SkyWords.typeFormal(o.type))
                add("Status (catalogue)" to (o.providerOpsStatus ?: "not given"))
                if (st != null) {
                    add("Above this place on the ground" to ExploreWords.place(st.subPoint.latitudeDeg, st.subPoint.longitudeDeg))
                    add("Distance from Earth's centre" to "${ExploreWords.km(st.geocentricRadiusKm)} (${ExploreWords.twoDecimals(st.geocentricRadiusKm / 6378.137)} Earth-radii)")
                    add("Speed" to "${ExploreWords.twoDecimals(st.inertialSpeedKmS)} km/s, measured against the stars, not the turning ground")
                }
                card.summary?.let { s ->
                    add("One lap takes" to "${ExploreWords.oneDecimal(s.periodMinutes)} minutes")
                    add("Lowest / highest point" to "${ExploreWords.km(s.perigeeAltitudeKm)} / ${ExploreWords.km(s.apogeeAltitudeKm)} (mean orbit)")
                }
                o.elements?.let { add("Tilt of the orbit (inclination)" to "${ExploreWords.oneDecimal(it.inclination)}°") }
                card.epoch?.let { add("Orbit data measured" to ExploreTimeText.utc(it)) }
                add("Time shown" to "${ExploreTimeText.dateTime(card.at, zone)} · ${ExploreTimeText.utc(card.at)}")
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for ((k, v) in rows) Text("$k: $v", style = MaterialTheme.typography.bodyMedium, color = p.textMuted)
            }
        }
        Text(ExploreWords.PREDICTION_NOT_PICTURE, style = MaterialTheme.typography.bodySmall, color = p.textMuted)
    }
}

// ------------------------------------------------------------------------------ tours

/** The list of tours. A tour with nothing to show says why, instead of being hidden. */
@Composable
internal fun TourList(tours: List<Tour>, onStart: (Tour) -> Unit) {
    val p = LocalSpace.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Pip(Modifier.size(64.dp), state = "wave", description = "Pip the explorer, waving")
        Spacer(Modifier.width(10.dp))
        Text("Pick a tour and I will show you around! Each one has a few short stops.", style = MaterialTheme.typography.bodyLarge, color = p.text, modifier = Modifier.weight(1f))
    }
    if (tours.isEmpty()) Body("Getting the tours ready…")
    for (tour in tours) {
        Surface(shape = RoundedCornerShape(18.dp), color = p.surfaceHigh, border = BorderStroke(1.dp, p.outline), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(tour.title, style = MaterialTheme.typography.titleLarge, color = p.text, modifier = Modifier.semantics { heading() })
                Text(tour.blurb, style = MaterialTheme.typography.bodyLarge, color = p.textMuted)
                for (s in tour.skipped) Text(s, style = MaterialTheme.typography.bodyMedium, color = p.caution)
                if (tour.stops.isNotEmpty()) {
                    PrimaryButton("Start this tour (${tour.stops.size} stops)", Modifier.fillMaxWidth().semantics { contentDescription = "Start the tour ${tour.title}, ${tour.stops.size} stops" }) { onStart(tour) }
                }
            }
        }
    }
}

/** One stop of a tour: Pip, the words (simple, or with more detail), reading aloud, and the way on. */
@Composable
internal fun TourPanel(
    progress: TourProgress,
    moreDetail: Boolean,
    voice: Narrator.State,
    nextTour: Tour?,
    onMoreDetail: (Boolean) -> Unit,
    onRead: (String, String) -> Unit,
    onStopReading: () -> Unit,
    onStep: (Int) -> Unit,
    onNextTour: (Tour) -> Unit,
    onEnd: () -> Unit,
    onLesson: (String) -> Unit,
) {
    val p = LocalSpace.current
    val tour = progress.tour
    val stop = progress.stop
    val words = if (moreDetail) stop.simple + " " + stop.detail else stop.simple
    val speakId = "explore-${tour.key}-${progress.step}-${if (moreDetail) "d" else "s"}"
    val speaking = voice.speakingId == speakId
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Pip(Modifier.size(48.dp), state = "wave", description = null)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("Tour: ${tour.title} · stop ${progress.step + 1} of ${tour.stops.size}", style = MaterialTheme.typography.labelMedium, color = p.textMuted)
                Text(stop.title, style = MaterialTheme.typography.titleLarge, color = p.text, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite })
            }
        }
        // Reading aloud comes before the words: the youngest explorers cannot read them yet.
        ReadToMeButton(speaking, voice.available) { if (speaking) onStopReading() else onRead(speakId, stop.title + ". " + words) }
        NarrationText(words, if (speaking) voice.range else null)
        if (progress.step == 0) for (s in tour.skipped) Text(s, style = MaterialTheme.typography.bodyMedium, color = p.caution)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (progress.step > 0) SecondaryButton("Back", icon = ArkIcons.chevronLeft) { onStep(-1) }
            when {
                !progress.isLast -> PrimaryButton("Next", Modifier.weight(1f)) { onStep(1) }
                nextTour != null -> PrimaryButton("Next tour: ${nextTour.title}", Modifier.weight(1f)) { onNextTour(nextTour) }
                else -> PrimaryButton("Finish", Modifier.weight(1f), onClick = onEnd)
            }
        }
        StepDots(tour.stops.size, progress.step)
        DetailSwitch(moreDetail, onMoreDetail)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (progress.isLast) SecondaryButton(tour.lessonLabel) { onLesson(tour.lessonId) }
            SecondaryButton("End tour", onClick = onEnd)
        }
    }
}
