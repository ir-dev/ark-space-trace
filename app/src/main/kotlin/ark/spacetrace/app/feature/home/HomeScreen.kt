package ark.spacetrace.app.feature.home

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ark.spacetrace.app.container
import ark.spacetrace.app.data.CatalogState
import ark.spacetrace.app.data.DataMode
import ark.spacetrace.app.data.Settings
import ark.spacetrace.app.feature.sky.SkyWords
import ark.spacetrace.app.ui.LocalReducedMotion
import ark.spacetrace.app.feature.journal.Badges
import ark.spacetrace.app.ui.components.ActivityTile
import ark.spacetrace.app.ui.components.ArkIcons
import ark.spacetrace.app.ui.components.ArkScreen
import ark.spacetrace.app.ui.components.ArkWordmark
import ark.spacetrace.app.ui.components.EarthScene
import ark.spacetrace.app.ui.components.GoArrow
import ark.spacetrace.app.ui.components.IconBadge
import ark.spacetrace.app.ui.components.InfoCard
import ark.spacetrace.app.ui.components.Pip
import ark.spacetrace.app.ui.components.PipSays
import ark.spacetrace.app.ui.components.PressableCard
import ark.spacetrace.app.ui.components.PrimaryButton
import ark.spacetrace.app.ui.components.SecondaryButton
import ark.spacetrace.app.ui.components.Tag
import ark.spacetrace.app.ui.theme.LocalSpace
import ark.spacetrace.learning.Lesson
import ark.spacetrace.orbit.Geodetic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

data class HomeActions(
    val sky: () -> Unit,
    val explore: () -> Unit,
    val learn: () -> Unit,
    val lesson: (String) -> Unit,
    val journal: () -> Unit,
    val search: () -> Unit,
    val city: () -> Unit,
    val parent: () -> Unit,
)

@Composable
fun HomeScreen(settings: Settings, actions: HomeActions) {
    val c = LocalContext.current.container
    val p = LocalSpace.current
    LaunchedEffect(Unit) { c.catalog.load() }
    val catalog by c.catalog.state.collectAsState()
    val loadError by c.catalog.loadError.collectAsState()
    val progress by c.journalDb.dao().progress().collectAsState(initial = emptyList())
    val journalEntries by c.journalDb.dao().entries().collectAsState(initial = emptyList())
    val favourites by c.journalDb.dao().favourites().collectAsState(initial = emptyList())
    val lessons by produceState(emptyList<Lesson>()) { value = runCatching { c.content.load().lessons.sortedBy { it.order } }.getOrDefault(emptyList()) }
    val cityState by produceState<ark.spacetrace.app.data.City?>(null, settings.cityId) { value = c.cityRepo().byId(settings.cityId) }
    val city = cityState
    // A city is chosen but the bundled list is still being read (cold start): say nothing yet
    // rather than "No city chosen".
    val cityLoading = settings.cityId != null && city == null
    // Whether the orbit data still support "now". Demo data are shown live while they are recent
    // and as a labelled replay of their own day once they are old (the Sky screen's rule).
    val nowSupported by produceState<Boolean?>(null, catalog?.manifest?.snapshotId) {
        val st = catalog ?: return@produceState
        value = withContext(Dispatchers.Default) { runCatching { c.skyEngine(st).supportedFraction(Instant.now()) >= 0.5 }.getOrNull() }
    }
    // A live line for the sky card: how many catalogued objects are above the city right now.
    // Only when the orbit data still support "now" (never a stretched demo epoch).
    val skyNow by produceState<SkyNow?>(null, catalog?.manifest?.snapshotId, city?.id) {
        val st = catalog ?: return@produceState
        val cc = city ?: return@produceState
        value = withContext(Dispatchers.Default) {
            runCatching {
                val engine = c.skyEngine(st)
                val now = Instant.now()
                if (engine.supportedFraction(now) < 0.5) SkyNow(null, null, replay = true)
                else {
                    val snap = engine.snapshot(now, Geodetic(cc.lat, cc.lon, 0.0))
                    val iss = snap.objects.firstOrNull { it.id == SkyWords.ISS_ID }
                    SkyNow(snap.objects.count { it.elevationDeg > 0 }, iss?.let { it.elevationDeg > 0 }, replay = false)
                }
            }.getOrNull()
        }
    }
    val done = progress.filter { it.completed }.map { it.lessonId }.toSet()
    val nextLesson = lessons.firstOrNull { it.id !in done }

    ArkScreen(title = "", onBack = null, actions = {
        GrownUpsButton(onClick = actions.parent)
    }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Pip(Modifier.size(96.dp), "wave")
            Column(Modifier.weight(1f).padding(start = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                ArkWordmark(Modifier.semantics { heading() }, MaterialTheme.typography.headlineMedium)
                Text(
                    "Discover the helpers around Earth, explore their journeys, and learn how we can keep space useful and clean.",
                    style = MaterialTheme.typography.bodyMedium, color = p.textMuted,
                )
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            catalog?.let { Tag(dataTag(it, nowSupported), color = if (it.mode == DataMode.DEMO) p.caution else p.good) }
            if (!cityLoading) Tag(if (city != null) "For ${city.name}" else "No city chosen yet", color = p.accent2, icon = ArkIcons.pin)
        }

        SkyHero(city?.name, cityLoading, skyNow, onLook = actions.sky)
        ExploreCard(onClick = actions.explore)
        TwoUp(
            first = { m -> ActivityTile("How do satellites work?", "Short lessons, labs and words", p.accent4, ArkIcons.satellite, m, onClick = actions.learn) },
            second = { m ->
                val earned = Badges.compute(journalEntries, progress, favourites, lessons.size).count { it.earned }
                val badgeLine = if (earned > 0) " · $earned ${if (earned == 1) "badge" else "badges"}" else ""
                ActivityTile("My journal", "What you explored and saved$badgeLine", p.accent, ArkIcons.journal, m, onClick = actions.journal)
            },
        )
        FindBar(onClick = actions.search)

        // Suggested activity: location-independent when no city is chosen.
        when {
            city == null && !cityLoading && nextLesson != null -> PipSays(
                "Start with a lesson: \"${nextLesson.title}\". It works anywhere, with no city needed.",
                title = "Try this", state = "think",
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SecondaryButton("Open the lesson") { actions.lesson(nextLesson.id) }
                    SecondaryButton("Choose a city", onClick = actions.city)
                }
            }
            city != null && catalog?.mode == DataMode.DEMO -> PipSays(
                // Same Now/Replay rule as the data tag: say "replay" only when the sky really replays.
                if (nowSupported == false) "Open the sky for ${city.name} and watch the demo replay. Then find the space station in Explore."
                else "Open the sky for ${city.name} and look for the dots from the demo data. Then find the space station in Explore.",
                title = "Try this",
            ) {
                SecondaryButton("Look at the sky", onClick = actions.sky)
            }
            city != null -> PipSays("See which helpers pass over ${city.name} in the next days, then save one to your journal.", title = "Try this") {
                SecondaryButton("Look at the sky", onClick = actions.sky)
            }
            nextLesson != null -> PipSays("Next lesson: \"${nextLesson.title}\".", title = "Try this") {
                SecondaryButton("Open the lesson") { actions.lesson(nextLesson.id) }
            }
        }

        catalog?.let { InfoCard("About the data", cachedDataExplanation(it, nowSupported), icon = ArkIcons.info) }
        if (catalog == null && loadError != null) {
            InfoCard("About the data", "The orbit data in this app could not be opened, so Sky and Explore have nothing to show right now. " +
                "Lessons, labs and the journal still work. A grown-up can find details in \"For grown-ups\".", icon = ArkIcons.info)
        }
    }
}

/** Small and quiet on purpose: the way into the parent area, behind the adult gate. */
@Composable
private fun GrownUpsButton(onClick: () -> Unit) {
    val p = LocalSpace.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = p.surface.copy(alpha = 0.78f),
        border = BorderStroke(1.dp, p.outline),
        modifier = Modifier.heightIn(min = 48.dp).semantics { role = Role.Button },
    ) {
        Row(Modifier.padding(start = 12.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(18.dp)) { ArkIcons.lock(this, p.textMuted) }
            Spacer(Modifier.width(8.dp))
            Text("For grown-ups", style = MaterialTheme.typography.labelMedium, color = p.text)
        }
    }
}

/** Two tiles side by side when there is room; one above the other on narrow screens or with big text. */
@Composable
private fun TwoUp(first: @Composable (Modifier) -> Unit, second: @Composable (Modifier) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val side = maxWidth >= 340.dp && LocalDensity.current.fontScale <= 1.3f
        if (side) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                first(Modifier.weight(1f).fillMaxHeight())
                second(Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                first(Modifier.fillMaxWidth())
                second(Modifier.fillMaxWidth())
            }
        }
    }
}

/** "Explore around Earth", with the little turning globe beside the words. */
@Composable
private fun ExploreCard(onClick: () -> Unit) {
    val p = LocalSpace.current
    PressableCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 112.dp),
        tint = p.accent3,
        border = BorderStroke(1.5.dp, p.accent3.copy(alpha = 0.55f)),
    ) {
        Row(Modifier.padding(start = 4.dp, end = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            EarthScene(Modifier.width(116.dp).height(100.dp), stars = false)
            Column(Modifier.weight(1f).padding(start = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Explore around Earth", style = MaterialTheme.typography.titleLarge, color = p.text)
                Text("Spin the globe and follow orbits", style = MaterialTheme.typography.bodyMedium, color = p.textMuted)
            }
            Spacer(Modifier.width(8.dp))
            GoArrow(p.accent3)
        }
    }
}

/** "Find an object", shaped like a search box so it is recognised at a glance. */
@Composable
private fun FindBar(onClick: () -> Unit) {
    val p = LocalSpace.current
    PressableCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 68.dp),
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.5.dp, p.outline),
    ) {
        Row(Modifier.heightIn(min = 68.dp).padding(start = 20.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(28.dp)) { ArkIcons.search(this, p.accent2) }
            Column(Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 8.dp)) {
                Text("Find an object", style = MaterialTheme.typography.titleMedium, color = p.text)
                Text("Search by name or number", style = MaterialTheme.typography.bodySmall, color = p.textMuted)
            }
            GoArrow(p.accent2)
        }
    }
}

private fun dataTag(s: CatalogState, nowSupported: Boolean?): String = when (s.mode) {
    DataMode.DEMO -> if (nowSupported == false) "Demo data · Replay" else "Demo data"
    DataMode.LIVE -> "Orbit data from " + DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withZone(ZoneId.systemDefault()).format(Instant.parse(s.manifest.generatedAt))
}

/** Plain-language freshness. Offline is normal, never an error. Details are in the parent area. */
private fun cachedDataExplanation(s: CatalogState, nowSupported: Boolean?): String {
    if (s.mode == DataMode.DEMO) {
        return "This app came with a set of demo orbit data, so it works without the internet. " +
            if (nowSupported == false) "The data are old now, so the sky shows a replay of their own day, not this moment."
            else "They are recent enough to show the sky now, but they get less exact every day."
    }
    val age = Duration.between(Instant.parse(s.manifest.generatedAt), Instant.now())
    val days = age.toDays()
    return when {
        days < 1 -> "The orbit data were updated today. Predictions are best when the data are fresh."
        days < 4 -> "The orbit data are $days day${if (days == 1L) "" else "s"} old. That is fine for finding satellites."
        days < 14 -> "The orbit data are $days days old, so times may be a little off. The app still works offline."
        else -> "The orbit data are $days days old. Predictions may be quite far off now; a grown-up can look for new data."
    }
}

/** What the home sky card can say about this moment. [above] is null when unknown. */
private data class SkyNow(val above: Int?, val issUp: Boolean?, val replay: Boolean)

/** The first and biggest activity: looking at the real sky for the chosen city. */
@Composable
private fun SkyHero(cityName: String?, cityLoading: Boolean, now: SkyNow?, onLook: () -> Unit) {
    val p = LocalSpace.current
    val line = when {
        cityLoading -> "Hold up the phone to find the satellites in your sky. You can use the camera too."
        cityName == null -> "Choose your town, then hold up the phone to find satellites in your sky. You can use the camera too."
        now == null -> "Find the satellites above $cityName. Hold up the phone, or move the sky with your finger."
        now.replay -> "Watch a replay of the demo sky above $cityName and find the space station."
        now.issUp == true -> "The space station is above $cityName right now! ${now.above} things from the app's catalogue are up there. Can you find it?"
        now.above != null -> "Right now ${now.above} things from the app's catalogue are above $cityName. Can you find them?"
        else -> "Find the satellites above $cityName."
    }
    PressableCard(
        onClick = onLook,
        shape = RoundedCornerShape(30.dp),
        color = p.surface,
        border = BorderStroke(2.dp, p.accent2.copy(alpha = 0.85f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            NightSkyScene(Modifier.fillMaxWidth().height(148.dp))
            Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(ArkIcons.sky, p.accent2, size = 56.dp)
                    Text("Look at the sky", style = MaterialTheme.typography.headlineMedium, color = p.text, modifier = Modifier.padding(start = 14.dp))
                }
                Text(line, style = MaterialTheme.typography.bodyLarge, color = p.text)
                PrimaryButton(if (cityName == null && !cityLoading) "Let's start" else "Let's look!", Modifier.fillMaxWidth(), onClick = onLook)
            }
        }
    }
}

/**
 * A drawn evening sky over hills and rooftops, with one helper gliding across it as a steady moving
 * dot (which is what a satellite really looks like). Decorative; still with reduced motion.
 */
@Composable
private fun NightSkyScene(modifier: Modifier) {
    val p = LocalSpace.current
    val reduced = LocalReducedMotion.current
    val t by if (reduced) remember { mutableFloatStateOf(0.55f) }
    else rememberInfiniteTransition(label = "glide").animateFloat(0f, 1f, infiniteRepeatable(tween(16_000, easing = LinearEasing)), label = "t")
    Canvas(modifier.graphicsLayer { alpha = if (p.isNight) 0.8f else 1f }) {
        val w = size.width
        val h = size.height
        drawRect(Brush.verticalGradient(listOf(p.skyTop, p.skyHorizon, p.accent2.copy(alpha = 0.35f).compositeOver(p.skyHorizon))))
        val rnd = java.util.Random(11)
        repeat(42) {
            drawCircle(p.text.copy(alpha = 0.25f + rnd.nextFloat() * 0.55f), (0.5f + rnd.nextFloat() * rnd.nextFloat() * 1.5f) * density, Offset(rnd.nextFloat() * w, rnd.nextFloat() * h * 0.7f))
        }
        // Crescent Moon.
        val moonC = Offset(w * 0.86f, h * 0.24f)
        val mr = h * 0.12f
        drawCircle(p.text.copy(alpha = 0.1f), mr * 1.8f, moonC)
        drawPath(
            Path.combine(
                PathOperation.Difference,
                Path().apply { addOval(Rect(moonC, mr)) },
                Path().apply { addOval(Rect(Offset(moonC.x + mr * 0.45f, moonC.y - mr * 0.3f), mr * 0.9f)) },
            ),
            Color(0xFFFFF0C8),
        )
        // The helper's path and the helper.
        val arcTl = Offset(-w * 0.1f, h * 0.18f)
        val arcSize = Size(w * 1.2f, h * 1.4f)
        val ang = 200f + 140f * t
        val rad = Math.toRadians(ang.toDouble())
        val pos = Offset(
            (arcTl.x + arcSize.width / 2 + arcSize.width / 2 * kotlin.math.cos(rad)).toFloat(),
            (arcTl.y + arcSize.height / 2 + arcSize.height / 2 * kotlin.math.sin(rad)).toFloat(),
        )
        drawArc(
            p.text.copy(alpha = 0.45f), 200f, ang - 200f, false, arcTl, arcSize,
            style = Stroke(1.6f * density, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f * density, 7f * density))),
        )
        drawCircle(Color.White.copy(alpha = 0.22f), 7f * density, pos)
        drawCircle(Color.White, 3.2f * density, pos)
        // Hills and rooftops with lit windows.
        val far = Path().apply {
            moveTo(0f, h * 0.78f)
            quadraticTo(w * 0.22f, h * 0.62f, w * 0.48f, h * 0.76f)
            quadraticTo(w * 0.74f, h * 0.6f, w, h * 0.72f)
            lineTo(w, h); lineTo(0f, h); close()
        }
        drawPath(far, p.skyHorizon.compositeOver(Color.Black).copy(alpha = 0.9f))
        val near = Path().apply {
            moveTo(0f, h * 0.9f)
            lineTo(w * 0.06f, h * 0.9f); lineTo(w * 0.06f, h * 0.8f); lineTo(w * 0.11f, h * 0.74f); lineTo(w * 0.16f, h * 0.8f)
            lineTo(w * 0.16f, h * 0.9f); lineTo(w * 0.58f, h * 0.9f); lineTo(w * 0.58f, h * 0.78f); lineTo(w * 0.64f, h * 0.72f)
            lineTo(w * 0.7f, h * 0.78f); lineTo(w * 0.7f, h * 0.84f); lineTo(w * 0.74f, h * 0.84f); lineTo(w * 0.74f, h * 0.76f)
            lineTo(w * 0.8f, h * 0.76f); lineTo(w * 0.8f, h * 0.9f); lineTo(w, h * 0.9f); lineTo(w, h); lineTo(0f, h); close()
        }
        drawPath(near, Color(0xFF070D1C))
        for ((x, y) in listOf(0.095f to 0.82f, 0.62f to 0.8f, 0.765f to 0.8f)) {
            drawRoundRect(p.accent.copy(alpha = 0.8f), Offset(w * x, h * y), Size(w * 0.022f, h * 0.05f), CornerRadius(1.5f * density))
        }
    }
}
