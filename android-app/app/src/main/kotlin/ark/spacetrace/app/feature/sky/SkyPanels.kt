package ark.spacetrace.app.feature.sky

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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ark.spacetrace.app.data.City
import ark.spacetrace.app.ui.components.ArkIcons
import ark.spacetrace.app.ui.components.BackButton
import ark.spacetrace.app.ui.components.ChildTarget
import ark.spacetrace.app.ui.components.ReadToMeButton
import ark.spacetrace.app.ui.components.SpaceBackdrop
import ark.spacetrace.app.ui.components.ChoiceButton
import ark.spacetrace.app.ui.components.DetailSwitch
import ark.spacetrace.app.ui.components.Pip
import ark.spacetrace.app.ui.components.PrimaryButton
import ark.spacetrace.app.ui.components.SecondaryButton
import ark.spacetrace.app.ui.components.Tag
import ark.spacetrace.app.ui.pictures.ObjectPictureCard
import ark.spacetrace.app.ui.pictures.ObjectPictures
import ark.spacetrace.app.ui.theme.LocalSpace
import ark.spacetrace.app.ui.theme.SpacePalette
import ark.spacetrace.catalog.CatalogObject
import ark.spacetrace.catalog.ObjectType
import ark.spacetrace.orbit.OrbitFamily
import ark.spacetrace.orbit.OrbitSummary
import ark.spacetrace.orbit.Pass
import ark.spacetrace.sky.SkyObjectState
import ark.spacetrace.sky.SkyVisibility
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

// ------------------------------------------------------------------------------- first steps

/** Before the sky: which city. No location permission, no IP lookup (brief §3). */
@Composable
fun SkyCityFirst(demoCity: City?, onChoose: () -> Unit, onUseDemo: (City) -> Unit, onBack: () -> Unit) {
    val p = LocalSpace.current
    SkyFullCard(onBack) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Pip(Modifier.size(88.dp), "think", "Pip the explorer, thinking")
            Text("Where are you watching from?", style = MaterialTheme.typography.headlineMedium, color = p.text, modifier = Modifier.semantics { heading() })
        }
        Text(
            "Satellites are in different places in the sky for different towns. Pick your town or city, and the sky will be worked out for it.",
            style = MaterialTheme.typography.bodyLarge, color = p.text,
        )
        Text(
            "The app uses the middle of the town, so it is close, not exact. Your choice stays on this device.",
            style = MaterialTheme.typography.bodyLarge, color = p.textMuted,
        )
        PrimaryButton("Choose my town or city", Modifier.fillMaxWidth(), icon = ArkIcons.pin, onClick = onChoose)
        if (demoCity != null) SecondaryButton("Use the class demo city: ${demoCity.name}", Modifier.fillMaxWidth()) { onUseDemo(demoCity) }
    }
}

/** The AR safety message, shown every time the sky is opened (brief §3; Families policy, AR sections). */
@Composable
fun SkySafety(onReady: () -> Unit, onBack: () -> Unit, onRead: (String) -> Unit) {
    val p = LocalSpace.current
    val lines = listOf(
        "Look at the sky with a grown-up.",
        "Stand still when you look at the screen. Watch where you walk.",
        "Stay away from roads, water and edges.",
        "Never look at the Sun through this device or use it to find the Sun.",
    )
    SkyFullCard(onBack) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Pip(Modifier.size(88.dp), "wave", description = null)
            Text("Before you look up", style = MaterialTheme.typography.headlineMedium, color = p.text, modifier = Modifier.padding(start = 8.dp).semantics { heading() })
        }
        Surface(shape = RoundedCornerShape(24.dp), color = p.surface.copy(alpha = 0.92f), border = BorderStroke(1.dp, p.outline)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                for ((i, l) in lines.withIndex()) {
                    val sun = i == lines.lastIndex
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // Numbers, and the Sun line set apart in its own colour and in bold. The badges are
                        // only decoration for screen readers: the sentences carry the meaning, and "!"
                        // would be read out as punctuation.
                        Box(
                            Modifier.size(36.dp).clip(CircleShape).background(if (sun) p.caution else p.accent2.copy(alpha = 0.2f))
                                .clearAndSetSemantics {},
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(if (sun) "!" else "${i + 1}", style = MaterialTheme.typography.titleMedium, color = if (sun) p.onAccent else p.accent2)
                        }
                        Text(
                            l, style = MaterialTheme.typography.bodyLarge, color = p.text,
                            fontWeight = if (sun) FontWeight.ExtraBold else null,
                            modifier = Modifier.padding(start = 14.dp),
                        )
                    }
                }
            }
        }
        PrimaryButton("We're ready", Modifier.fillMaxWidth(), onClick = onReady)
        ReadToMeButton(speaking = false, available = true) { onRead("Before you look up. " + lines.joinToString(" ")) }
    }
}

@Composable
private fun SkyFullCard(onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalSpace.current
    SpaceBackdrop(contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.windowInsetsPadding(WindowInsets.safeDrawing).widthIn(max = 640.dp).fillMaxWidth()
                .verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            BackButton(onBack)
            content()
        }
    }
}

// ------------------------------------------------------------------------------ sheet frame

/** A panel over the bottom of the sky. Tapping outside or "Close" closes it. */
@Composable
fun SkySheet(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalSpace.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val maxH = maxHeight * 0.78f
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClickLabel = "Close", onClick = onClose),
        )
        Surface(
            Modifier.align(Alignment.BottomCenter).widthIn(max = 720.dp).fillMaxWidth().heightIn(max = maxH),
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            color = p.surface,
            border = BorderStroke(1.dp, p.outline),
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = MaterialTheme.typography.headlineSmall, color = p.text, modifier = Modifier.weight(1f).semantics { heading() })
                    SecondaryButton("Close", onClick = onClose)
                }
                content()
            }
        }
    }
}

// -------------------------------------------------------------------------- selection card

data class SelectedInfo(
    val obj: CatalogObject,
    val state: SkyObjectState?,
    val failure: String?,
    val pass: PassInfo,
    val summary: OrbitSummary?,
    val epoch: Instant?,
    val favourite: Boolean,
    val cityName: String,
    val zone: ZoneId,
    val skyNow: Instant,
    val attribution: String?,
    val demo: Boolean,
    /** False while the sky shows a prediction, an earlier sky or a replay: sentences say "at that time". */
    val live: Boolean = true,
)

@Composable
fun SelectedCard(
    info: SelectedInfo,
    moreDetail: Boolean,
    onMoreDetail: (Boolean) -> Unit,
    onClose: () -> Unit,
    onSave: () -> Unit,
    onSavePass: ((Pass) -> Unit),
    onFavourite: () -> Unit,
    onLesson: (String) -> Unit,
    onRead: (String) -> Unit,
    onDetails: () -> Unit = {},
    onFollow: (() -> Unit)? = null,
) {
    val p = LocalSpace.current
    val o = info.obj
    val st = info.state
    val where = when {
        info.failure != null -> info.failure
        st == null -> "Working out where it is…"
        st.elevationDeg > 0 -> (if (info.live) "In your sky now: " else "In your sky at that time: ") + SkyWords.whereInSky(st.azimuthDeg, st.elevationDeg) + "."
        else -> if (info.live) "Below the horizon right now." else "Below the horizon at that time."
    }
    val vis = st?.let { SkyWords.visibility(it.visibility, o.type, info.live) }
    val passLine = passSentence(info)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(36.dp).semantics { contentDescription = "" }) { legendShape(o.type, p, filled = st?.sunlit == true) }
            Spacer(Modifier.width(10.dp))
            Text(o.name, style = MaterialTheme.typography.titleLarge, color = p.text, modifier = Modifier.weight(1f).semantics { heading() })
            SecondaryButton("Close", onClick = onClose)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Tag("Type: ${SkyWords.typeName(o.type)}", color = p.accent2)
            Tag("Status: ${SkyWords.statusName(o.opsStatus)}", color = p.accent4)
            if (info.favourite) Tag("★ Favourite", color = p.accent)
        }
        ObjectPictures.of(o)?.let { ObjectPictureCard(it) }
        Text(where, style = MaterialTheme.typography.bodyLarge, color = p.text)
        if (vis != null) Text(vis, style = MaterialTheme.typography.bodyLarge, color = p.textMuted)
        if (st != null) Text("Distance from your observing city: ${km(st.rangeKm)}", style = MaterialTheme.typography.bodyLarge, color = p.textMuted)
        if (passLine != null) Text(passLine, style = MaterialTheme.typography.bodyLarge, color = p.text)
        DetailSwitch(moreDetail, onMoreDetail)
        if (moreDetail) MoreDetail(info)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryButton("All about it", onClick = onDetails)
            if (onFollow != null) SecondaryButton("See it around Earth", onClick = onFollow)
            SecondaryButton("Save to my journal", onClick = onSave)
            val next = (info.pass as? PassInfo.Ready)?.track?.pass
            if (next != null) SecondaryButton("Save the next pass") { onSavePass(next) }
            SecondaryButton(if (info.favourite) "★ Remove favourite" else "☆ Add to favourites", onClick = onFavourite)
            val (lesson, label) = SkyWords.lessonFor(o)
            SecondaryButton(label) { onLesson(lesson) }
            SecondaryButton("Read it to me") { onRead(listOfNotNull(o.name, where, vis, passLine).joinToString(" ")) }
        }
        Text(SkyWords.PREDICTION_NOT_SIGHTING, style = MaterialTheme.typography.bodySmall, color = p.textMuted)
    }
}

private fun passSentence(info: SelectedInfo): String? {
    val city = info.cityName
    return when (val pi = info.pass) {
        PassInfo.None -> null
        PassInfo.Searching -> "Looking for the next time it comes over $city…"
        is PassInfo.Ready -> {
            val t = pi.track?.pass
            when {
                t == null && pi.note != null && pi.upcoming.isEmpty() -> pi.note
                t == null -> "It does not come over $city in the next ${pi.windowHours} hours."
                t.rise == null || !t.rise!!.at.isAfter(info.skyNow) -> {
                    val set = t.set
                    if (set == null) "It is crossing the sky of $city ${if (info.live) "now" else "at that time"} and stays up for a while."
                    else "It is crossing the sky of $city ${if (info.live) "now" else "at that time"}. It goes down at ${SkyTimeText.time(set.at, info.zone)}${SkyTimeText.cityClock(set.at, info.zone, city)} in the ${SkyWords.direction(set.azimuthDeg)}."
                }
                else -> {
                    val rise = t.rise!!
                    "Next time over $city: ${SkyTimeText.dayAndTime(rise.at, info.skyNow, info.zone)}${SkyTimeText.cityClock(rise.at, info.zone, city)}, coming up in the ${SkyWords.direction(rise.azimuthDeg)}, " +
                        "highest ${t.culmination.elevationDeg.roundToInt()}° up. ${SkyWords.passVisibility(t.visibility)}"
                }
            }
        }
    }
}

@Composable
private fun MoreDetail(info: SelectedInfo) {
    val p = LocalSpace.current
    val o = info.obj
    val st = info.state
    val rows = buildList {
        add("Catalogue number" to o.id.toString())
        o.intlDes?.let { add("International designator" to it) }
        if (o.altNames.isNotEmpty()) add("Other names" to o.altNames.joinToString(", "))
        add("Type (catalogue)" to SkyWords.typeFormal(o.type))
        add("Status (catalogue)" to (o.providerOpsStatus ?: "not given") + " — " + SkyWords.statusName(o.opsStatus))
        add("Owner" to (o.owner ?: "We do not have that detail."))
        add("Launch" to listOfNotNull(o.launchDate, o.launchSite).joinToString(", ").ifBlank { "We do not have that detail." })
        if (st != null) {
            add("Azimuth / elevation" to "${st.azimuthDeg.fmt(1)}° / ${st.elevationDeg.fmt(1)}° (from true north, flat horizon)")
            add("Height above Earth" to km(st.altitudeKm))
            add("Distance from your observing city" to km(st.rangeKm))
            add("Speed" to "${st.inertialSpeedKmS.fmt(2)} km/s (about ${(st.inertialSpeedKmS * 3600).roundToInt().grouped()} km/h)")
            add(
                "Getting closer or further" to when {
                    st.rangeRateKmS < -0.05 -> "coming closer at ${abs(st.rangeRateKmS).fmt(2)} km/s"
                    st.rangeRateKmS > 0.05 -> "moving away at ${st.rangeRateKmS.fmt(2)} km/s"
                    else -> "about the same distance"
                },
            )
            add("Sunlight" to (when (st.sunlit) { true -> "in sunlight"; false -> "in Earth's shadow"; null -> "unknown" }))
        }
        info.summary?.let { s ->
            add("Orbit" to "${familyName(s.family)}, once around in ${s.periodMinutes.fmt(1)} minutes")
            add("Lowest / highest point" to "${km(s.perigeeAltitudeKm)} / ${km(s.apogeeAltitudeKm)} (mean orbit)")
        }
        o.elements?.let { add("Inclination" to "${it.inclination.fmt(1)}°") }
        info.epoch?.let { add("Orbit data from" to SkyTimeText.dateTime(it, ZoneId.of("UTC")) + " UTC") }
        st?.let { add("Freshness" to SkyWords.span(it.span)) }
        o.rcsM2?.let { add("Radar size (RCS)" to "${it.fmt(2)} m² — a radar measure, not its real size") }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for ((k, v) in rows) {
            Text("$k: $v", style = MaterialTheme.typography.bodyMedium, color = p.textMuted)
        }
        val upcoming = (info.pass as? PassInfo.Ready)?.upcoming.orEmpty()
        if (upcoming.isNotEmpty()) {
            Text("Passes over ${info.cityName} (${SkyTimeText.zoneName(info.zone, info.cityName)})", style = MaterialTheme.typography.titleMedium, color = p.text, modifier = Modifier.padding(top = 6.dp))
            for (ps in upcoming.take(6)) {
                val start = ps.rise?.at?.let { SkyTimeText.dayAndTime(it, info.skyNow, info.zone) } ?: "already up"
                val end = ps.set?.at?.let { SkyTimeText.time(it, info.zone) } ?: "still up"
                Text(
                    "$start → $end · highest ${ps.culmination.elevationDeg.roundToInt()}° in the ${SkyWords.direction(ps.culmination.azimuthDeg)} · ${SkyWords.passVisibility(ps.visibility)}",
                    style = MaterialTheme.typography.bodyMedium, color = p.textMuted,
                )
            }
        }
        (info.pass as? PassInfo.Ready)?.note?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = p.textMuted) }
        Text(
            "Predicted for the centre of ${info.cityName}, with a flat horizon (no hills or buildings) and no weather. " +
                "\"Might be seen\" means sunlit with a dark sky; brightness is not worked out.",
            style = MaterialTheme.typography.bodySmall, color = p.textMuted,
        )
        info.attribution?.let { Text(it + if (info.demo) " Demo data with a fixed date." else "", style = MaterialTheme.typography.bodySmall, color = p.textMuted) }
    }
}

private fun familyName(f: OrbitFamily) = when (f) {
    OrbitFamily.LEO -> "low Earth orbit"
    OrbitFamily.MEO -> "medium Earth orbit"
    OrbitFamily.GEO -> "geostationary orbit (stays over one place)"
    OrbitFamily.GSO_INCLINED -> "geosynchronous orbit (traces a daily loop)"
    OrbitFamily.HEO -> "long oval orbit"
    OrbitFamily.UNKNOWN -> "orbit of another kind"
}

fun km(v: Double): String = if (v >= 100) "${v.roundToInt().grouped()} km" else "${v.fmt(1)} km"

private fun Int.grouped(): String = String.format(Locale.getDefault(), "%,d", this)
private fun Double.fmt(d: Int): String = String.format(Locale.getDefault(), "%.${d}f", this)

// --------------------------------------------------------------------------------- list rows

/** One row of "What's up there?" or of the overlap chooser. */
@Composable
fun SkyObjectRow(obj: CatalogObject, st: SkyObjectState?, onClick: () -> Unit) {
    val p = LocalSpace.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = p.surfaceHigh,
        border = BorderStroke(1.dp, p.outline),
        modifier = Modifier.fillMaxWidth().heightIn(min = ChildTarget).semantics { role = Role.Button },
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(30.dp)) { legendShape(obj.type, p, filled = st?.sunlit == true) }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(obj.name, style = MaterialTheme.typography.titleMedium, color = p.text)
                val line = listOfNotNull(
                    SkyWords.typeName(obj.type),
                    st?.let { if (it.elevationDeg > 0) SkyWords.whereInSky(it.azimuthDeg, it.elevationDeg) else null },
                    st?.let { SkyWords.visibilityShort(it.visibility) },
                ).joinToString(" · ")
                Text(line, style = MaterialTheme.typography.bodyMedium, color = p.textMuted)
            }
        }
    }
}

// ------------------------------------------------------------------------------ more sheet

@Composable
fun TimeControls(
    badge: String,
    replay: Boolean,
    nowSupported: Boolean,
    offsetMinutes: Long,
    maxHours: Int,
    speed: Double,
    following: Boolean,
    onBackToNow: () -> Unit,
    onOffset: (Long) -> Unit,
    onSpeed: (Double) -> Unit,
) {
    val p = LocalSpace.current
    val locale = LocalConfiguration.current.locales[0]
    Text(badge, style = MaterialTheme.typography.titleMedium, color = p.text)
    Text(
        when {
            replay && !nowSupported -> "This app has only demo orbit data from an earlier day. They are too old to work out today's sky, so you see a replay of their own day."
            replay -> "You are watching a replay of the demo data's own day."
            else -> "Move time forward to see where things will be. The sky then shows a prediction, not now."
        },
        style = MaterialTheme.typography.bodyMedium, color = p.textMuted,
    )
    val hours = (offsetMinutes / 60.0).coerceIn(0.0, maxHours.toDouble())
    Text(if (hours < 0.05) "Time: the start" else "Time: ${"%.1f".format(locale, hours)} hours ${if (replay) "after the start" else "from now"}", style = MaterialTheme.typography.bodyLarge, color = p.text)
    Slider(
        value = hours.toFloat(),
        onValueChange = { onOffset((it * 60).roundToInt().toLong()) },
        valueRange = 0f..maxHours.toFloat(),
        steps = 0,
        modifier = Modifier.semantics { contentDescription = "Move time forward, up to $maxHours hours" },
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SecondaryButton("− 1 hour") { onOffset((offsetMinutes - 60).coerceAtLeast(0)) }
        SecondaryButton("+ 1 hour") { onOffset((offsetMinutes + 60).coerceAtMost(maxHours * 60L)) }
        PrimaryButton(if (replay) "Back to the start" else "Back to now", onClick = onBackToNow)
    }
    Text("Speed", style = MaterialTheme.typography.titleMedium, color = p.text)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ChoiceButton("Pause", !following && speed == 0.0) { onSpeed(0.0) }
        ChoiceButton("Normal", following || speed == 1.0) { onSpeed(1.0) }
        ChoiceButton("Fast ×10", !following && speed == 10.0) { onSpeed(10.0) }
        ChoiceButton("Very fast ×60", !following && speed == 60.0) { onSpeed(60.0) }
    }
}

/** Legend: shape AND colour AND words (brief §4, §5 3D: distinct non-colour-only symbols and a legend). */
@Composable
fun SkyLegend() {
    val p = LocalSpace.current
    val rows = listOf(
        ObjectType.PAYLOAD to "Square with panels: satellite",
        ObjectType.ROCKET_BODY to "Triangle: rocket part",
        ObjectType.DEBRIS to "Diamond: space debris",
        ObjectType.UNKNOWN to "Circle: unknown type",
    )
    for ((t, words) in rows) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(30.dp)) { legendShape(t, p, filled = true) }
            Spacer(Modifier.width(10.dp))
            Text(words, style = MaterialTheme.typography.bodyLarge, color = p.text)
        }
    }
    Text("Filled shape: in sunlight. Empty shape: in Earth's shadow, or unknown.", style = MaterialTheme.typography.bodyMedium, color = p.textMuted)
    Text("Yellow ring: might be seen with your eyes now (sunlit and a dark sky). Brightness is not worked out, so maybe not.", style = MaterialTheme.typography.bodyMedium, color = p.textMuted)
    Text("Dashed line: the path of the chosen object while it is over your city, with a dot for each minute.", style = MaterialTheme.typography.bodyMedium, color = p.textMuted)
    Text("Markers are much bigger than the real objects would look. Nothing here is to scale.", style = MaterialTheme.typography.bodyMedium, color = p.textMuted)
}

/** What the sky can and cannot tell (brief §2, said simply; details in the parent area). */
@Composable
fun AboutThisSky(cityName: String, demo: Boolean, attribution: String?) {
    val p = LocalSpace.current
    val lines = listOfNotNull(
        "The dots are predictions from orbit data, not live pictures or tracking.",
        "They are worked out for the centre of $cityName. If you are far from it, times and directions are a little different.",
        "The horizon is flat here. Real hills, trees and buildings hide the lowest part of the sky. The app does not know them and draws none.",
        "The sky's colours follow how high the Sun is in $cityName. The drawn sky is always clear: the app does not know about clouds or weather.",
        "The glow at dusk and dawn is drawn all the way round. It does not show where the Sun is. Never look at the Sun.",
        "The Moon's shape is right for the day. Its tilt is not worked out.",
        "Only catalogued objects in this app's data are shown. Most debris is far too small to see with your eyes or a phone.",
        "The camera picture is only a background. The app does not find or recognise anything in it, and nothing is saved.",
        "Phone compasses can be a few degrees off. \"Line up\" helps.",
        if (demo) "This app is using demo data from a fixed day." else null,
        attribution,
    )
    for (l in lines) Text("• $l", style = MaterialTheme.typography.bodyMedium, color = p.textMuted)
}

fun DrawScope.legendShape(t: ObjectType, p: SpacePalette, filled: Boolean) {
    val c = Offset(size.width / 2, size.height / 2)
    val r = size.minDimension * 0.24f
    val colour = when (t) {
        ObjectType.PAYLOAD -> p.accent2
        ObjectType.ROCKET_BODY -> p.accent3
        ObjectType.DEBRIS -> p.accent4
        else -> p.textMuted
    }
    val path = Path().apply {
        when (t) {
            ObjectType.PAYLOAD -> addRect(Rect(c.x - r * 0.85f, c.y - r * 0.85f, c.x + r * 0.85f, c.y + r * 0.85f))
            ObjectType.ROCKET_BODY -> { moveTo(c.x, c.y - r * 1.15f); lineTo(c.x + r, c.y + r * 0.8f); lineTo(c.x - r, c.y + r * 0.8f); close() }
            ObjectType.DEBRIS -> { moveTo(c.x, c.y - r * 1.1f); lineTo(c.x + r, c.y); lineTo(c.x, c.y + r * 1.1f); lineTo(c.x - r, c.y); close() }
            else -> addOval(Rect(c.x - r, c.y - r, c.x + r, c.y + r))
        }
    }
    if (filled) drawPath(path, colour) else drawPath(path, colour, style = Stroke(size.minDimension * 0.07f))
    if (t == ObjectType.PAYLOAD) {
        drawLine(colour, Offset(c.x - r * 1.9f, c.y), Offset(c.x - r * 1.1f, c.y), size.minDimension * 0.07f)
        drawLine(colour, Offset(c.x + r * 1.1f, c.y), Offset(c.x + r * 1.9f, c.y), size.minDimension * 0.07f)
    }
}

/** A big icon-and-words button for the bar under the sky. [selected] is said in words too. */
@Composable
fun SkyBarButton(label: String, icon: DrawScope.(Color) -> Unit, modifier: Modifier = Modifier, selected: Boolean? = null, enabled: Boolean = true, onClick: () -> Unit) {
    val p = LocalSpace.current
    val on = selected == true
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(16.dp),
        color = if (on) p.surfaceHigh else p.surface.copy(alpha = 0.92f),
        border = BorderStroke(if (on) 3.dp else 1.dp, if (on) p.accent else p.outline),
        modifier = modifier.heightIn(min = 64.dp).semantics {
            role = Role.Button
            if (selected != null) stateDescription = if (on) "On" else "Off"
        },
    ) {
        Column(Modifier.padding(horizontal = 6.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            val tint = if (enabled) (if (on) p.accent else p.text) else p.textMuted
            Canvas(Modifier.size(24.dp)) { icon(tint) }
            Text(label, style = MaterialTheme.typography.labelMedium, color = tint, maxLines = 2, textAlign = TextAlign.Center)
        }
    }
}

object SkyIcons {
    val phone: DrawScope.(Color) -> Unit = { c ->
        val w = size.width; val h = size.height
        drawRoundRect(c, Offset(w * 0.28f, h * 0.06f), androidx.compose.ui.geometry.Size(w * 0.44f, h * 0.88f), androidx.compose.ui.geometry.CornerRadius(w * 0.08f), style = Stroke(w * 0.08f))
        drawCircle(c, w * 0.05f, Offset(w * 0.5f, h * 0.82f))
    }
    val camera: DrawScope.(Color) -> Unit = { c ->
        val w = size.width; val h = size.height
        drawRoundRect(c, Offset(w * 0.06f, h * 0.28f), androidx.compose.ui.geometry.Size(w * 0.88f, h * 0.6f), androidx.compose.ui.geometry.CornerRadius(w * 0.1f), style = Stroke(w * 0.08f))
        drawRect(c, Offset(w * 0.34f, h * 0.16f), androidx.compose.ui.geometry.Size(w * 0.32f, h * 0.12f))
        drawCircle(c, w * 0.17f, Offset(w * 0.5f, h * 0.58f), style = Stroke(w * 0.08f))
    }
    val list: DrawScope.(Color) -> Unit = { c ->
        val w = size.width; val h = size.height
        for (i in 0..2) {
            drawCircle(c, w * 0.07f, Offset(w * 0.15f, h * (0.25f + i * 0.25f)))
            drawLine(c, Offset(w * 0.32f, h * (0.25f + i * 0.25f)), Offset(w * 0.92f, h * (0.25f + i * 0.25f)), w * 0.08f)
        }
    }
    val more: DrawScope.(Color) -> Unit = { c ->
        val w = size.width; val h = size.height
        for (i in 0..2) drawCircle(c, w * 0.09f, Offset(w * (0.2f + i * 0.3f), h * 0.5f))
    }
    val hand: DrawScope.(Color) -> Unit = { c ->
        val w = size.width; val h = size.height
        drawLine(c, Offset(w * 0.5f, h * 0.1f), Offset(w * 0.5f, h * 0.9f), w * 0.08f)
        drawLine(c, Offset(w * 0.1f, h * 0.5f), Offset(w * 0.9f, h * 0.5f), w * 0.08f)
        for (tip in listOf(Offset(w * 0.5f, h * 0.05f), Offset(w * 0.5f, h * 0.95f), Offset(w * 0.05f, h * 0.5f), Offset(w * 0.95f, h * 0.5f))) {
            drawCircle(c, w * 0.08f, tip)
        }
    }
}
