package ark.spacetrace.app.feature.explore

import android.app.ActivityManager
import android.content.Context
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import ark.spacetrace.app.data.RealEarthPicture
import ark.spacetrace.app.ui.FullScreenView
import ark.spacetrace.app.ui.pictures.ObjectPictures
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import ark.spacetrace.app.container
import ark.spacetrace.app.data.DataMode
import ark.spacetrace.app.data.Settings
import ark.spacetrace.app.feature.sky.SkyWords
import ark.spacetrace.app.ui.LocalReducedMotion
import ark.spacetrace.app.ui.components.ArkIcons
import ark.spacetrace.app.ui.components.BackButton
import ark.spacetrace.app.ui.components.PrimaryButton
import ark.spacetrace.app.ui.components.SecondaryButton
import ark.spacetrace.app.ui.components.Tag
import ark.spacetrace.app.ui.theme.LocalSpace
import ark.spacetrace.app.ui.theme.SpacePalette
import ark.spacetrace.sky.scene.SceneScale
import java.time.ZoneId
import kotlin.math.roundToInt

private enum class Sheet { NONE, TOURS, TIME, SHOW, LIST, CHOOSE }

/** Frames are asked for at least this often while nothing moves fast (the scene still creeps at real speed). */
private const val IDLE_FRAME_NANOS = 100_000_000L

/**
 * Explore around Earth: a globe with the catalogued objects around it, where the orbit data
 * predict them to be at the time shown (brief §5, 3D). It can be turned, zoomed, sped up, filtered
 * and toured; every finger gesture has a button, and the list "What's around Earth" says in words
 * what the picture shows.
 */
@Composable
fun ExploreScreen(
    settings: Settings,
    initialObjectId: Long?,
    onBack: () -> Unit,
    onOpenObject: (Long) -> Unit,
    onShowInSky: (Long) -> Unit,
    onLesson: (String) -> Unit,
) {
    val context = LocalContext.current
    val c = context.container
    val p = LocalSpace.current
    val view = LocalView.current
    val reduced = LocalReducedMotion.current
    val vm: ExploreViewModel = viewModel { ExploreViewModel(c, initialObjectId) }
    SideEffect { vm.animate = !reduced }

    LifecycleResumeEffect(Unit) {
        vm.setVisible(true)
        onPauseOrDispose { vm.setVisible(false) }
    }
    DisposableEffect(Unit) { onDispose { c.narrator.stop() } }
    LaunchedEffect(p) { vm.shared.colours = sceneColours(p) }

    val catalog by vm.catalog.collectAsState()
    val world by vm.world.collectAsState()
    val options by vm.options.collectAsState()
    val selectedId by vm.selected.collectAsState()
    val tour by vm.tour.collectAsState()
    val tours by vm.tours.collectAsState()
    val following by vm.following.collectAsState()
    // These change several times a second. They are read only inside the small pieces that show
    // them (never in this function's own body), so a tick redraws a few lines of text and not the whole screen.
    val cardState = vm.card.collectAsState()
    val nowState = vm.now.collectAsState()
    val summaryState = vm.summary.collectAsState()
    val noteState = vm.note.collectAsState()
    val loadError by c.catalog.loadError.collectAsState()
    val voice by c.narrator.state.collectAsState()

    var sheet by rememberSaveable { mutableStateOf(Sheet.NONE) }
    var chooseIds by remember { mutableStateOf<List<Long>>(emptyList()) }
    var moreDetail by rememberSaveable { mutableStateOf(settings.showMoreDetail) }
    val zone = remember { ZoneId.systemDefault() }
    val glSupported = remember { supportsGlEs3(context) }
    val demo = catalog?.mode == DataMode.DEMO
    val currentCard: () -> ExploreCard? = { cardState.value?.takeIf { it.obj.id == selectedId } }
    val label by remember(selectedId) {
        derivedStateOf { cardState.value?.takeIf { it.obj.id == selectedId && it.state != null }?.let { ExploreWords.shortName(it.obj) } }
    }

    BackHandler(enabled = sheet != Sheet.NONE) { sheet = Sheet.NONE }
    BackHandler(enabled = sheet == Sheet.NONE && tour != null) { c.narrator.stop(); vm.endTour() }

    val badgeOf: (ExploreNow?) -> String = { t ->
        if (t != null) ExploreTimeText.badge(t.kind, t.at, t.wall, zone, t.clock.speed, t.clock.following) else "Getting ready…"
    }

    fun pick(id: Long) {
        vm.select(id)
        if (settings.haptics) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
    }

    val earthStyle = options.earth
    val realPicture by c.earthToday.picture.collectAsState()
    LaunchedEffect(realPicture) { vm.shared.realPicture = realPicture }
    LaunchedEffect(earthStyle) { vm.shared.earthStyle = earthStyle }
    // A newer real picture is looked for when the globe opens, if a grown-up has allowed it.
    LaunchedEffect(settings.realEarthPictures) { if (settings.realEarthPictures) c.earthToday.refresh() }

    // The panel under the scene is a short strip until someone asks for more, so the Earth has the
    // screen. A tour is read from the panel, so it opens with the tour.
    var panelOpen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(tour?.tour?.key) { if (tour != null) panelOpen = true }
    // The move buttons are tucked away for fingers that can drag and pinch, and out from the start
    // for anyone exploring by touch with a screen reader.
    var padOpen by rememberSaveable { mutableStateOf(touchExploration(context)) }

    val sceneCore: @Composable (Modifier) -> Unit = { modifier ->
        Box(modifier) {
            if (glSupported && vm.shared.failure == null) {
                SceneView(
                    vm = vm,
                    description = { sceneDescription(summaryState.value, currentCard(), options, following, badgeOf(nowState.value), vm, world != null, realPicture) },
                    label = label,
                    onTap = { hits ->
                        when {
                            hits.isEmpty() -> Unit
                            hits.size == 1 -> if (settings.haptics) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                            else -> { chooseIds = hits; sheet = Sheet.CHOOSE }
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Column(Modifier.align(Alignment.Center).padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "This device cannot draw the 3D view. You can still open the list of what is around Earth.",
                        style = MaterialTheme.typography.bodyLarge, color = p.text,
                    )
                    PrimaryButton("What's around Earth?") { sheet = Sheet.LIST }
                }
            }
            if (world == null) {
                Text(
                    if (loadError != null && catalog == null) "The orbit data could not be opened, so there is nothing to show around Earth. Lessons still work."
                    else "Getting the orbit data ready…",
                    style = MaterialTheme.typography.bodyLarge, color = p.text,
                    modifier = Modifier.align(Alignment.Center).padding(24.dp).background(p.surface.copy(alpha = 0.9f), RoundedCornerShape(12.dp)).padding(12.dp),
                )
            }
        }
    }

    // ---- what the picture is, always in words
    val tags: @Composable (Modifier) -> Unit = { modifier ->
        FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val backing = Modifier.background(p.surface.copy(alpha = 0.9f), RoundedCornerShape(50))
            if (demo) Tag(ExploreWords.DEMO_DATA, backing, color = p.caution)
            Tag(ExploreWords.MARKERS_ENLARGED, backing, color = p.accent2)
            Tag(ExploreWords.scaleTag(options.scale), backing, color = if (options.scale == SceneScale.OVERVIEW) p.accent4 else p.good)
            Tag(ExploreWords.earthTag(earthStyle, realPicture), backing, color = p.accent)
            if (options.seeThrough) Tag(ExploreWords.SEE_THROUGH_TAG, backing, color = p.accent3)
        }
    }

    // ---- the buttons that do what fingers do, and the view buttons
    val sceneControls: @Composable (Modifier) -> Unit = { modifier ->
        if (sheet == Sheet.NONE) {
            Row(modifier, verticalAlignment = Alignment.Bottom) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (padOpen) SceneButton("Reset view") { vm.resetView() }
                    if (padOpen || following) SceneButton("Back to Earth", selected = following) { vm.backToEarth() }
                }
                Spacer(Modifier.weight(1f))
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (padOpen) CameraPad(onTurn = vm::turn, onZoom = vm::zoom)
                    SceneButton(if (padOpen) "Hide buttons" else "Move buttons", selected = padOpen) { padOpen = !padOpen }
                }
            }
        }
    }

    val topBar: @Composable (Boolean) -> Unit = { oneLine ->
        val t = nowState.value
        val badge = badgeOf(t)
        val simulated = t?.clock?.simulated == true
        val title: @Composable (Modifier) -> Unit = { m ->
            Text(
                ExploreWords.TITLE, style = MaterialTheme.typography.titleMedium, color = p.text, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = m.padding(horizontal = 8.dp).semantics { heading() },
            )
        }
        val nowButton: @Composable () -> Unit = {
            if (simulated) SecondaryButton(if (t?.clock?.replayOf != null) "Start" else "Now") { vm.backToNow() }
        }
        if (oneLine) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                BackButton(onBack)
                title(Modifier.weight(1f))
                TimeBadge(badge, simulated, Modifier.weight(1.4f)) { sheet = Sheet.TIME }
                nowButton()
            }
        } else {
            Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // "Now" fits beside the title; simulated time gets its own full-width line, where it cannot be missed.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BackButton(onBack)
                    title(Modifier.weight(1f))
                    if (!simulated) TimeBadge(badge, false) { sheet = Sheet.TIME }
                }
                if (simulated) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TimeBadge(badge, true, Modifier.weight(1f)) { sheet = Sheet.TIME }
                        nowButton()
                    }
                }
            }
        }
    }

    val panelBody: @Composable () -> Unit = {
        val running = tour
        val card = currentCard()
        val summary = summaryState.value
        val note = noteState.value
        if (running != null) {
            TourPanel(
                progress = running,
                moreDetail = moreDetail,
                voice = voice,
                nextTour = vm.nextTour(),
                onMoreDetail = { moreDetail = it; c.narrator.stop() },
                onRead = { id, words -> c.narrator.speak(id, words) },
                onStopReading = { c.narrator.stop() },
                onStep = { c.narrator.stop(); vm.tourStep(it) },
                onNextTour = { c.narrator.stop(); vm.startTour(it) },
                onEnd = { c.narrator.stop(); vm.endTour() },
                onLesson = onLesson,
            )
            val st = card?.state
            if (card != null && st != null) {
                Text(
                    "${ExploreWords.shortName(card.obj)}: ${ExploreWords.km(st.subPoint.heightKm)} above the ground, ${ExploreWords.twoDecimals(st.inertialSpeedKmS)} km every second.",
                    style = MaterialTheme.typography.bodyMedium, color = p.textMuted,
                )
            }
        } else if (card != null) {
            ObjectCard(
                card = card,
                zone = zone,
                demo = demo,
                following = following,
                seeThrough = options.seeThrough,
                moreDetail = moreDetail,
                onMoreDetail = { moreDetail = it },
                onClose = { vm.select(null) },
                onFollow = vm::setFollowing,
                onOpenDetails = { onOpenObject(card.obj.id) },
                onShowInSky = { onShowInSky(card.obj.id) },
                onLesson = onLesson,
            )
        } else {
            IdleHint(summary, world != null, onTours = { vm.refreshTours(); sheet = Sheet.TOURS }, onList = { sheet = Sheet.LIST })
        }
        note?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = p.caution, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
    }

    /** The whole panel: everything about the tour stop or the chosen object. [onSmaller] folds it back into the strip. */
    val panel: @Composable (Modifier, (() -> Unit)?) -> Unit = { modifier, onSmaller ->
        Surface(shape = RoundedCornerShape(20.dp), color = p.surface.copy(alpha = 0.96f), border = BorderStroke(1.dp, p.outline), modifier = modifier) {
            // a new tour stop or a newly chosen object starts at its top, not where the last one was scrolled to
            val panelScroll = rememberScrollState()
            LaunchedEffect(tour?.tour?.key, tour?.step, selectedId) { panelScroll.scrollTo(0) }
            Column(Modifier.verticalScroll(panelScroll).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onSmaller != null) FoldButton("Show more of Earth", down = true, onClick = onSmaller)
                panelBody()
            }
        }
    }

    /** The strip: one or two lines about what is chosen, and a way to open the whole panel. */
    val strip: @Composable (Modifier) -> Unit = { modifier ->
        val card = currentCard()
        val running = tour
        val summary = summaryState.value
        val st = card?.state
        val (title, line) = when {
            running != null -> running.tour.title to "Tour · step ${running.step + 1} of ${running.tour.stops.size}"
            card != null -> card.obj.name to when {
                st != null -> "${ExploreWords.km(st.subPoint.heightKm)} up · ${ExploreWords.twoDecimals(st.inertialSpeedKmS)} km every second"
                else -> "Not drawn at this time"
            }
            world != null && summary.counted -> "Drag to turn Earth. Tap a shape." to "${ExploreWords.things(summary.shown)} around Earth are drawn"
            else -> "Drag to turn Earth. Pinch to zoom." to "Working out where everything is…"
        }
        PanelStrip(
            title = title,
            line = line,
            picture = if (running == null) card?.obj?.let { ObjectPictures.of(it) } else null,
            shape = if (running == null) card?.obj?.type else null,
            onOpen = { panelOpen = true },
            onClose = if (card != null && running == null) ({ vm.select(null) }) else null,
            modifier = modifier,
        )
    }

    val bar: @Composable () -> Unit = {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            ExploreBarButton("Tours", ArkIcons.rocket, Modifier.weight(1f), selected = if (tour != null) true else null) { vm.refreshTours(); sheet = Sheet.TOURS }
            ExploreBarButton("Time", ArkIcons.clock, Modifier.weight(1f)) { sheet = Sheet.TIME }
            ExploreBarButton("Show", ExploreIcons.sliders, Modifier.weight(1f)) { sheet = Sheet.SHOW }
            ExploreBarButton("List", ExploreIcons.list, Modifier.weight(1f)) { sheet = Sheet.LIST }
        }
    }

    FullScreenView()
    Box(Modifier.fillMaxSize().background(p.background)) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // Wide (a phone on its side, a tablet): the scene beside the controls. Otherwise the
            // scene fills the whole screen and everything else floats over its edges.
            val wide = maxWidth >= 640.dp && maxWidth > maxHeight
            val roomy = maxWidth >= 900.dp
            if (wide) {
                Row(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        sceneCore(Modifier.fillMaxSize())
                        Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Start))) {
                            topBar(roomy)
                            tags(Modifier.padding(6.dp))
                        }
                        sceneControls(Modifier.align(Alignment.BottomCenter).fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Start)).padding(6.dp))
                    }
                    Column(
                        Modifier.width(if (roomy) 400.dp else 340.dp).fillMaxHeight()
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.End)).padding(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        panel(Modifier.weight(1f).fillMaxWidth(), null)
                        bar()
                    }
                }
            } else {
                val panelMax = maxHeight * 0.46f
                sceneCore(Modifier.fillMaxSize())
                Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
                    topBar(false)
                    tags(Modifier.padding(horizontal = 8.dp))
                }
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    sceneControls(Modifier.fillMaxWidth())
                    if (panelOpen) panel(Modifier.fillMaxWidth().heightIn(max = panelMax)) { panelOpen = false }
                    else strip(Modifier.fillMaxWidth())
                    bar()
                }
            }
        }

        // ---------------------------------------------------------------------------- sheets
        when (sheet) {
            Sheet.NONE -> Unit
            Sheet.TOURS -> ExploreSheet("Tours around Earth", onClose = { sheet = Sheet.NONE }) {
                TourList(tours) { chosen -> c.narrator.stop(); vm.startTour(chosen); sheet = Sheet.NONE }
            }
            Sheet.TIME -> ExploreSheet("Time", onClose = { sheet = Sheet.NONE }, maxFraction = 0.5f, scrim = 0.08f) {
                val t = nowState.value
                if (t != null) TimeControls(t, zone, noteState.value, onNow = vm::backToNow, onOffset = vm::setOffsetMinutes, onSpeed = vm::setSpeed)
                else Text("Getting ready…", style = MaterialTheme.typography.bodyLarge, color = p.textMuted)
            }
            Sheet.SHOW -> ExploreSheet("What to show", onClose = { sheet = Sheet.NONE }, maxFraction = 0.5f, scrim = 0.08f) {
                EarthControls(options.earth, realPicture, settings.realEarthPictures, onStyle = vm::setEarthStyle)
                ShowControls(options, summaryState.value, onType = vm::toggleType, onRegion = vm::toggleRegion, onEverything = vm::showEverything, onScale = vm::setScale, onSeeThrough = vm::setSeeThrough)
                ExploreLegend(catalog?.manifest?.attribution, demo)
            }
            Sheet.LIST -> ExploreSheet("What's around Earth", onClose = { sheet = Sheet.NONE }) {
                val summary = summaryState.value
                val rows by produceState<List<ExploreRow>?>(null, options, world, summary.counted) { value = vm.listRows() }
                AroundEarthList(rows, summary) { id -> pick(id); sheet = Sheet.NONE }
            }
            Sheet.CHOOSE -> ExploreSheet("Several things are here. Which one?", onClose = { sheet = Sheet.NONE }) {
                val objects = world?.objects.orEmpty()
                for (id in chooseIds) {
                    val o = objects[id] ?: continue
                    ExploreObjectRow(o, "${SkyWords.typeName(o.type)} · catalogue number ${o.id}") { pick(id); sheet = Sheet.NONE }
                }
            }
        }
    }
}

/**
 * The GL surface with the finger gestures on top: drag turns, pinch zooms, a tap chooses the
 * nearest marker within 48 dp (several when they overlap). Frames are requested from here, so
 * drawing follows the screen's life: every display frame while things move fast, ten a second
 * otherwise, none when the screen is not in front.
 */
@Composable
private fun SceneView(vm: ExploreViewModel, description: () -> String, label: String?, onTap: (List<Long>) -> Unit, modifier: Modifier = Modifier) {
    val p = LocalSpace.current
    val density = LocalDensity.current
    val lifecycle = LocalLifecycleOwner.current
    var glView by remember { mutableStateOf<ExploreGlView?>(null) }
    var labelAt by remember { mutableLongStateOf(NO_LABEL) }
    // only "is there a label" is read while composing; where it is, is read when it is placed
    val labelShown by remember { derivedStateOf { labelAt != NO_LABEL } }

    LifecycleResumeEffect(glView) {
        glView?.onResume()
        onPauseOrDispose { glView?.onPause() }
    }
    LaunchedEffect(glView) {
        val gl = glView ?: return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var last = 0L
            while (true) {
                withFrameNanos { frame ->
                    if (vm.shared.wantsEveryFrame(System.nanoTime()) || frame - last >= IDLE_FRAME_NANOS) {
                        gl.requestRender()
                        vm.shared.renderRequests++
                        last = frame
                    }
                    val x = vm.shared.selectedX
                    val y = vm.shared.selectedY
                    labelAt = if (x.isNaN() || y.isNaN()) NO_LABEL else (x.roundToInt().toLong() shl 32) or (y.roundToInt().toLong() and 0xFFFFFFFFL)
                }
            }
        }
    }

    Box(modifier.background(p.background)) {
        AndroidView(factory = { context -> ExploreGlView(context).also { it.start(vm.shared); glView = it } }, modifier = Modifier.fillMaxSize())
        val radiusPx = with(density) { TAP_RADIUS.toPx() }
        val tiePx = with(density) { TAP_TIE.toPx() }
        val tapped by rememberUpdatedState(onTap)
        SceneTouchLayer(
            description = description,
            modifier = Modifier.fillMaxSize()
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        vm.drag(pan.x, pan.y, minOf(size.width, size.height))
                        if (zoom != 1f) vm.zoom(zoom.toDouble())
                    }
                }
                .pointerInput(radiusPx, tiePx) { detectTapGestures { at -> tapped(vm.tap(at.x, at.y, radiusPx, tiePx)) } },
        )
        if (label != null && labelShown) {
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = p.text,
                maxLines = 1,
                modifier = Modifier
                    .offset { IntOffset((labelAt shr 32).toInt() + 18.dp.roundToPx(), labelAt.toInt() - 34.dp.roundToPx()) }
                    .background(p.surface.copy(alpha = 0.88f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
                    .clearAndSetSemantics { },
            )
        }
    }
}

/**
 * The invisible layer that takes the fingers and tells TalkBack what the picture shows. The words
 * change with the time, so they are read here: a tick recomposes this one empty box only.
 */
@Composable
private fun SceneTouchLayer(description: () -> String, modifier: Modifier = Modifier) {
    val words = description()
    Box(modifier.semantics { contentDescription = words })
}

private const val NO_LABEL = Long.MIN_VALUE
private val TAP_RADIUS = 48.dp
private val TAP_TIE = 14.dp

@Composable
private fun IdleHint(summary: SceneSummary, ready: Boolean, onTours: () -> Unit, onList: () -> Unit) {
    val p = LocalSpace.current
    Text("Drag to turn Earth. Pinch to zoom. Tap a shape to find out what it is.", style = MaterialTheme.typography.bodyLarge, color = p.text)
    if (ready && !summary.counted) {
        Text("Working out where everything is…", style = MaterialTheme.typography.bodyLarge, color = p.textMuted)
    } else if (ready) {
        val left = summary.usable - summary.placed
        Text(
            "${ExploreWords.things(summary.shown)} from the app's catalogue are drawn." +
                if (left > 0 && summary.placed > 0) " $left more ${if (left == 1) "is" else "are"} left out: the orbit data do not reach this time." else "",
            style = MaterialTheme.typography.bodyLarge, color = p.textMuted,
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PrimaryButton("Take a tour", Modifier.weight(1f), onClick = onTours)
        SecondaryButton("What's around Earth?", Modifier.weight(1f), onClick = onList)
    }
}

/** What the picture shows, in words, for TalkBack. Built from the same numbers the picture is drawn from. */
private fun sceneDescription(
    summary: SceneSummary,
    card: ExploreCard?,
    options: ExploreOptions,
    following: Boolean,
    badge: String,
    vm: ExploreViewModel,
    ready: Boolean,
    realPicture: RealEarthPicture,
): String {
    if (!ready || !summary.counted) return "3D view of Earth. Getting the orbit data ready."
    val (lon, lat) = vm.shared.camera.above()
    val kinds = listOf("payload", "rocket_body", "debris", "unknown").mapNotNull { key ->
        val n = summary.shownByType[key] ?: 0
        if (n == 0) null else "$n ${SkyWords.filterName(key).lowercase()}"
    }.joinToString(", ")
    val chosen = card?.let { cd ->
        val st = cd.state
        " Chosen: ${cd.obj.name}" + (if (st != null) ", ${ExploreWords.km(st.subPoint.heightKm)} above the ground" else ", not drawn at this time") + (if (following) ", being followed." else ".")
    } ?: ""
    return "3D view of Earth with ${ExploreWords.things(summary.shown)} around it" + (if (kinds.isNotEmpty()) ": $kinds." else ".") +
        " Seen from above ${ExploreWords.place(lat, lon)}." +
        " ${ExploreWords.scaleTag(options.scale)}. ${ExploreWords.earthTag(options.earth, realPicture)}." + (if (options.seeThrough) " ${ExploreWords.SEE_THROUGH_TAG}." else "") +
        " Time: $badge.$chosen ${ExploreWords.MARKERS_ENLARGED}. Use the buttons to turn and zoom, or open List for everything in words."
}

/** True while a screen reader's explore-by-touch is on: dragging and pinching the scene are then not available. */
internal fun touchExploration(context: Context): Boolean =
    (context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? android.view.accessibility.AccessibilityManager)?.isTouchExplorationEnabled == true

private fun supportsGlEs3(context: Context): Boolean {
    val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
    return manager.deviceConfigurationInfo.reqGlEsVersion >= 0x30000
}

private fun rgb(c: Color): FloatArray = floatArrayOf(c.red, c.green, c.blue)

private fun sceneColours(p: SpacePalette): SceneColours = SceneColours(
    background = rgb(p.skyTop),
    markers = rgb(p.accent2) + rgb(p.accent3) + rgb(p.accent4) + rgb(p.textMuted),
    ring = rgb(p.accent),
    outline = floatArrayOf(0.02f, 0.03f, 0.07f),
    path = rgb(p.accent),
    track = rgb(p.text),
    dim = if (p.isNight) 0.6f else 1f,
)
