package ark.spacetrace.app.feature.sky

import android.Manifest
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import ark.spacetrace.app.container
import ark.spacetrace.app.data.City
import ark.spacetrace.app.data.CityRepository
import ark.spacetrace.app.data.DataMode
import ark.spacetrace.app.data.Settings
import ark.spacetrace.app.feature.explore.FoldButton
import ark.spacetrace.app.feature.explore.PanelStrip
import ark.spacetrace.app.feature.explore.SceneButton
import ark.spacetrace.app.feature.explore.touchExploration
import ark.spacetrace.app.ui.FullScreenView
import ark.spacetrace.app.ui.components.BackButton
import ark.spacetrace.app.ui.components.ChildTarget
import ark.spacetrace.app.ui.components.ChoiceButton
import ark.spacetrace.app.ui.components.PrimaryButton
import ark.spacetrace.app.ui.components.SecondaryButton
import ark.spacetrace.app.ui.components.SectionTitle
import ark.spacetrace.app.ui.components.Tag
import ark.spacetrace.app.ui.pictures.ObjectPictures
import ark.spacetrace.app.ui.theme.LocalSpace
import ark.spacetrace.catalog.CatalogObject
import ark.spacetrace.pose.Alignment as PoseAlignment
import ark.spacetrace.pose.CompassCheck
import ark.spacetrace.pose.CompassQuality
import ark.spacetrace.pose.DeviceOrientation
import ark.spacetrace.sky.SkyLight
import ark.spacetrace.sky.SkyVisibility
import java.time.Instant
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class Sheet { NONE, LIST, MORE, CHOOSE, CAMERA_ASK, LINE_UP }

/**
 * Sky: where the catalogued objects are in the sky of the chosen city, drawn as a chart that can
 * follow the phone, optionally over the camera picture (brief §5 SKY, §10).
 *
 * Order of a visit: city (if none) → safety message → the drawn sky. The camera is never on by
 * default; it asks for permission only when a child taps "Camera", after a plain explanation, and
 * everything keeps working without it.
 */
@Composable
fun SkyScreen(
    settings: Settings,
    initialObjectId: Long?,
    onBack: () -> Unit,
    onChooseCity: () -> Unit,
    onLesson: (String) -> Unit,
    onOpenObject: (Long) -> Unit = {},
    onFollow: (Long) -> Unit = {},
) {
    val context = LocalContext.current
    val c = context.container
    val p = LocalSpace.current
    val scope = rememberCoroutineScope()
    val vm: SkyViewModel = viewModel { SkyViewModel(c) }

    val cityRepo by produceState<CityRepository?>(null) { value = c.cityRepo() }
    val city: City? = remember(cityRepo, settings.cityId) { cityRepo?.byId(settings.cityId) }
    val demoCity = remember(cityRepo) { cityRepo?.cities?.firstOrNull { it.name == CityRepository.DEMO_CITY_NAME && it.capital == 1 } }
    LaunchedEffect(city) { vm.setCity(city) }
    LaunchedEffect(settings.passWindowHours) { vm.setPassWindowHours(settings.passWindowHours) }
    LaunchedEffect(initialObjectId) { if (initialObjectId != null) vm.select(initialObjectId) }

    var safetyDone by rememberSaveable { mutableStateOf(false) }

    when {
        cityRepo == null -> { Box(Modifier.fillMaxSize().background(p.background)); return }
        city == null -> {
            SkyCityFirst(demoCity, onChoose = onChooseCity, onUseDemo = { d -> scope.launch { c.settings.update { it.copy(cityId = d.id) } } }, onBack = onBack)
            return
        }
        !safetyDone -> {
            SkySafety(onReady = { safetyDone = true }, onBack = onBack, onRead = { c.narrator.speak("sky-safety", it) })
            return
        }
    }
    SkyMain(vm, settings, city!!, onBack, onChooseCity, onLesson, onOpenObject, onFollow)
}

@Composable
private fun SkyMain(
    vm: SkyViewModel,
    settings: Settings,
    city: City,
    onBack: () -> Unit,
    onChooseCity: () -> Unit,
    onLesson: (String) -> Unit,
    onOpenObject: (Long) -> Unit,
    onFollow: (Long) -> Unit,
) {
    val context = LocalContext.current
    val c = context.container
    val p = LocalSpace.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    LifecycleResumeEffect(Unit) {
        vm.setVisible(true)
        onPauseOrDispose { vm.setVisible(false) }
    }

    val catalog by vm.catalog.collectAsState()
    val engine by vm.engine.collectAsState()
    val observer by vm.observer.collectAsState()
    val frame by vm.frame.collectAsState()
    val pass by vm.pass.collectAsState()
    val selectedId by vm.selected.collectAsState()
    val time by vm.time.collectAsState()
    val favourites by vm.favourites.collectAsState()
    val toast by vm.toast.collectAsState()
    val loadError by c.catalog.loadError.collectAsState()

    val support = remember { sensorSupport(context) }
    var followPhone by rememberSaveable { mutableStateOf(support != SensorSupport.NONE) }
    var cameraOn by rememberSaveable { mutableStateOf(false) }
    var sheet by rememberSaveable { mutableStateOf(Sheet.NONE) }
    var chooseIds by remember { mutableStateOf<List<Long>>(emptyList()) }
    var moreDetail by rememberSaveable { mutableStateOf(settings.showMoreDetail) }
    var touchAz by rememberSaveable { mutableDoubleStateOf(if (city.lat >= 0) 180.0 else 0.0) }
    var touchEl by rememberSaveable { mutableDoubleStateOf(35.0) }
    var touchFov by rememberSaveable { mutableDoubleStateOf(75.0) }
    var cameraFov by remember { mutableStateOf<CameraFovResult?>(null) }
    var cameraNote by rememberSaveable { mutableStateOf<String?>(null) }
    var lineUpTarget by rememberSaveable { mutableStateOf<String?>(null) }
    // The sky has the whole screen: the card is folded into a short strip until it is asked for,
    // and the move buttons are tucked away for fingers that can drag and pinch.
    var panelOpen by rememberSaveable { mutableStateOf(false) }
    var padOpen by rememberSaveable { mutableStateOf(touchExploration(context)) }
    FullScreenView()

    val phoneMode = followPhone && support != SensorSupport.NONE
    val pose = rememberSkyPose(active = phoneMode)
    val rotation = rememberDisplayRotation()
    val alignment = PoseAlignment(settings.headingOffsetDeg, settings.elevationOffsetDeg)
    val probe = remember { SkyChartProbe() }
    val objects: Map<Long, CatalogObject> = catalog?.byId ?: emptyMap()
    val obs = observer
    val zone = obs?.zone ?: java.time.ZoneId.systemDefault()

    // The phone is held up to the sky: keep the screen on and the layout still while it follows
    // the phone. Both are undone when leaving (no wake lock permission is involved).
    val activity = LocalActivity.current
    DisposableEffect(phoneMode) {
        val before = activity?.requestedOrientation
        if (phoneMode) activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
        view.keepScreenOn = phoneMode
        onDispose {
            if (before != null) activity?.requestedOrientation = before
            view.keepScreenOn = false
        }
    }

    // Camera permission: asked just in time, after the explanation sheet (brief §3).
    fun cameraGranted() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            cameraOn = true; followPhone = true; cameraNote = null
        } else {
            val again = activity?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) == true
            cameraNote = if (again) "No camera? No problem. The drawn sky works just the same."
            else "The camera is switched off for this app. A grown-up can allow it in the phone's Settings. The drawn sky works just the same."
        }
    }
    LifecycleResumeEffect(Unit) {
        // Revoked while away: fall back to the drawn sky quietly.
        if (cameraOn && !cameraGranted()) cameraOn = false
        onPauseOrDispose { }
    }
    val showCamera = cameraOn && phoneMode && cameraGranted()
    LaunchedEffect(showCamera) { if (!showCamera) cameraFov = null }

    // Found it: the chosen object is inside the centre ring (polled from what was drawn).
    var found by remember { mutableStateOf(false) }
    var waiting by remember { mutableStateOf(false) }
    var compass by remember { mutableStateOf(CompassQuality.UNAVAILABLE) }
    var description by remember { mutableStateOf("Sky chart") }
    LaunchedEffect(phoneMode, selectedId, settings.haptics) {
        var waitingSince = 0L
        var tick = 0
        while (true) {
            val nowFound = phoneMode && (probe.selectedOffAxisDeg ?: 99.0) <= FOUND_DEG
            if (nowFound && !found && settings.haptics) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            found = nowFound
            waitingSince = if (phoneMode && probe.waitingForSensor) (if (waitingSince == 0L) System.currentTimeMillis() else waitingSince) else 0L
            waiting = waitingSince != 0L && System.currentTimeMillis() - waitingSince > 1500
            if (tick++ % 4 == 0) {
                compass = if (phoneMode) CompassCheck.assess(pose.magneticStrengthUt, vm.observer.value?.expectedFieldNt ?: 0.0, pose.magneticAccuracy) else CompassQuality.UNAVAILABLE
                description = chartDescription(probe, frame, objects, city.name, selectedId)
            }
            delay(250)
        }
    }

    BackHandler(enabled = sheet != Sheet.NONE) { sheet = Sheet.NONE; lineUpTarget = null }

    val wallNow = Instant.now()
    val skyAt = frame?.at ?: wallNow
    val kind = frame?.kind ?: SkyTimeKind.NOW
    val t = time
    val badge = if (t != null) SkyTimeText.badge(kind, skyAt, wallNow, zone, t.speed, t.following, obs?.city?.name) else "Getting the sky ready…"
    val hfov = if (showCamera) ((cameraFov as? CameraFovResult.Ready)?.fov?.horizontalFovDeg ?: touchFov) else touchFov
    val selectedObj = selectedId?.let { objects[it] }

    var topBarPx by remember { mutableIntStateOf(0) }
    var bottomPanelPx by remember { mutableIntStateOf(0) }
    Box(Modifier.fillMaxSize().background(p.skyTop)) {
        if (showCamera) {
            SkyCameraPreview(rotation, onFov = { r ->
                cameraFov = r
                if (r is CameraFovResult.Failed) { cameraOn = false; cameraNote = r.reason + " The drawn sky is back." }
            }, modifier = Modifier.fillMaxSize())
        }
        val source: SkyViewSource =
            if (phoneMode) SkyViewSource.Phone(pose, obs?.declinationDeg ?: 0.0, alignment, rotation)
            else SkyViewSource.Touch(touchAz, touchEl)
        val camReady = !showCamera || cameraFov is CameraFovResult.Ready
        if (camReady) {
            SkyChartCanvas(
                frame = frame,
                objects = objects,
                source = source,
                hfovDeg = hfov,
                options = SkyChartOptions(
                    camera = showCamera,
                    types = settings.skyTypes,
                    favouritesOnly = settings.skyFavouritesOnly,
                    favourites = favourites,
                    labels = settings.skyLabels,
                    moreDetail = moreDetail,
                    selectedId = selectedId,
                    track = (pass as? PassInfo.Ready)?.track,
                    zone = zone,
                    reticle = phoneMode,
                    highlightMoon = lineUpTarget == MOON_TARGET,
                    highlightStar = lineUpTarget?.takeIf { it != MOON_TARGET },
                    labelKeepOutTopPx = topBarPx,
                    labelKeepOutBottomPx = bottomPanelPx,
                    southern = city.lat < 0,
                ),
                palette = p,
                probe = probe,
                description = description,
                onTap = { hits ->
                    when {
                        hits.isEmpty() -> Unit
                        hits.size == 1 -> vm.select(hits[0])
                        else -> { chooseIds = hits.take(8); sheet = Sheet.CHOOSE }
                    }
                },
                onPan = if (phoneMode) null else { dx, dy, degPerPx ->
                    touchAz = ((touchAz - dx * degPerPx) % 360 + 360) % 360
                    touchEl = (touchEl + dy * degPerPx).coerceIn(-10.0, 90.0)
                },
                onZoom = if (phoneMode) null else { f -> touchFov = (touchFov / f).coerceIn(MIN_FOV, MAX_FOV) },
                modifier = Modifier.fillMaxSize(),
            )
        }

        // ---------------------------------------------------------------- top: title and time
        Column(
            Modifier.fillMaxWidth().onSizeChanged { topBarPx = it.height }
                .windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 8.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BackButton(onBack)
                Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                    Text(
                        "Sky for ${city.name}", style = MaterialTheme.typography.titleMedium, color = p.text,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.background(Color(0xE60B1630), RoundedCornerShape(8.dp)).padding(horizontal = 6.dp),
                    )
                }
                // "Now" fits beside the title; a prediction, earlier sky or replay gets its own
                // full-width line below, where it is bigger and never squeezes the title.
                if (kind == SkyTimeKind.NOW) TimeBadge(badge, kind) { sheet = Sheet.MORE }
            }
            if (kind != SkyTimeKind.NOW) TimeBadge(badge, kind, Modifier.fillMaxWidth()) { sheet = Sheet.MORE }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // A solid backing: the tags sit over a bright camera picture as well as the drawn sky.
                if (catalog?.mode == DataMode.DEMO) Tag("Demo data", Modifier.background(p.surface, RoundedCornerShape(50)), color = p.caution)
                if (phoneMode && !alignment.isIdentity) Tag("Lined up by hand", Modifier.background(p.surface, RoundedCornerShape(50)), color = p.accent2)
            }
            if (showCamera) SkyTimeText.cameraWarning(kind)?.let { Banner(it, p.caution, dark = true) }
            if (waiting) Banner("Waiting for the motion sensor… Hold the phone still for a moment.", p.caution, dark = true, action = "Move by touch") { followPhone = false }
            if (phoneMode && (compass == CompassQuality.POOR || compass == CompassQuality.QUESTIONABLE)) {
                Banner(
                    if (compass == CompassQuality.POOR) "Something nearby is confusing the compass (metal, magnets, a car?). Directions may be wrong."
                    else "The compass may be a little off. Moving away from metal can help.",
                    p.caution, dark = true, action = "Line up",
                ) { sheet = Sheet.LINE_UP }
            }
            if (phoneMode && obs?.declinationNote != null) Banner(obs.declinationNote, p.caution, dark = true)
            if (found && selectedObj != null) {
                val v = frame?.selected?.visibility
                Banner(
                    "You are pointing at where ${shortName(selectedObj)} should be! " + when (v) {
                        SkyVisibility.POTENTIALLY_VISIBLE -> "Look for a slowly moving dot of light."
                        SkyVisibility.NOT_SUNLIT -> "It is in Earth's shadow now, so it will not shine."
                        SkyVisibility.ABOVE_HORIZON_BRIGHT_SKY -> "The sky is too bright to see it now."
                        else -> ""
                    },
                    p.good, dark = true,
                )
            }
            if (loadError != null && catalog == null) Banner("The orbit data could not be opened, so there is nothing to show in the sky. Lessons still work.", p.caution, dark = true)
        }

        // --------------------------------------------------------------- bottom: card and bar
        BoxWithConstraints(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            val maxCard = maxHeight
            Column(
                Modifier.align(Alignment.BottomCenter).widthIn(max = 760.dp).fillMaxWidth()
                    .onSizeChanged { bottomPanelPx = it.height }
                    .windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!phoneMode && sheet == Sheet.NONE) {
                    Column(Modifier.align(Alignment.End), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (padOpen) TouchPad(
                            onLook = { dAz, dEl -> touchAz = ((touchAz + dAz) % 360 + 360) % 360; touchEl = (touchEl + dEl).coerceIn(-10.0, 90.0) },
                            onZoom = { f -> touchFov = (touchFov / f).coerceIn(MIN_FOV, MAX_FOV) },
                        )
                        SceneButton(if (padOpen) "Hide buttons" else "Move buttons", selected = padOpen) { padOpen = !padOpen }
                    }
                }
                val aboveCount = remember(frame, objects, settings.skyTypes) {
                    frame?.above?.count { objects[it.id]?.let { o -> SkyWords.filterKey(o.type) in settings.skyTypes } == true } ?: 0
                }
                val selectedFailure = when {
                    selectedObj == null -> null
                    engine?.has(selectedObj.id) == false -> "We cannot work out where it is: there are no usable orbit data for it."
                    frame?.selectedFailure != null -> SkyWords.span(ark.spacetrace.orbit.EpochSpan.UNSUPPORTED)
                    else -> null
                }
                if (!panelOpen) {
                    // Folded: what was just saved, and why the camera is off, still get said.
                    toast?.let { msg ->
                        Banner(msg, p.good, dark = true)
                        LaunchedEffect(msg) { delay(3000); vm.clearToast() }
                    }
                    cameraNote?.let { Banner(it, p.caution, dark = true) }
                    val (title, line) = skyStrip(selectedObj, frame, selectedFailure, city.name, aboveCount, phoneMode, kind)
                    PanelStrip(
                        title = title,
                        line = line,
                        picture = selectedObj?.let { ObjectPictures.of(it) },
                        shape = selectedObj?.type,
                        onOpen = { panelOpen = true },
                        onClose = if (selectedObj != null) ({ vm.select(null) }) else null,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                val panelMax = (maxCard * 0.46f).coerceAtLeast(160.dp)
                if (panelOpen) Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = p.surface.copy(alpha = 0.95f),
                    border = BorderStroke(1.dp, p.outline),
                    modifier = Modifier.fillMaxWidth().heightIn(max = panelMax),
                ) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        FoldButton("Show more of the sky", down = true) { panelOpen = false }
                        if (selectedObj != null && obs != null) {
                            val st = frame?.selected
                            SelectedCard(
                                info = SelectedInfo(
                                    obj = selectedObj,
                                    state = st,
                                    failure = selectedFailure,
                                    pass = pass,
                                    summary = engine?.orbitSummary(selectedObj.id),
                                    epoch = engine?.elementEpoch(selectedObj.id),
                                    favourite = selectedObj.id in favourites,
                                    cityName = city.name,
                                    zone = zone,
                                    skyNow = skyAt,
                                    attribution = catalog?.manifest?.attribution,
                                    demo = catalog?.mode == DataMode.DEMO,
                                    live = kind == SkyTimeKind.NOW,
                                ),
                                moreDetail = moreDetail,
                                onMoreDetail = { moreDetail = it },
                                onClose = { vm.select(null) },
                                onSave = { vm.saveToJournal(selectedObj, null) },
                                onSavePass = { vm.saveToJournal(selectedObj, it) },
                                onFavourite = { vm.toggleFavourite(selectedObj) },
                                onLesson = onLesson,
                                onRead = { c.narrator.speak("sky-object", it) },
                                onDetails = { onOpenObject(selectedObj.id) },
                                onFollow = if (engine?.has(selectedObj.id) == true) ({ onFollow(selectedObj.id) }) else null,
                            )
                        } else {
                            IdleHint(
                                light = frame?.light,
                                cityName = city.name,
                                aboveCount = aboveCount,
                                issAvailable = engine?.has(SkyWords.ISS_ID) == true,
                                phoneMode = phoneMode,
                                kind = kind,
                                onFindIss = { vm.select(SkyWords.ISS_ID) },
                                onList = { sheet = Sheet.LIST },
                            )
                        }
                        toast?.let { msg ->
                            Text(msg, style = MaterialTheme.typography.bodyLarge, color = p.good, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                            LaunchedEffect(msg) { delay(3000); vm.clearToast() }
                        }
                        cameraNote?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = p.textMuted) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    if (support != SensorSupport.NONE) {
                        SkyBarButton(if (phoneMode) "Following phone" else "Follow my phone", SkyIcons.phone, selected = phoneMode, modifier = Modifier.weight(1f)) {
                            followPhone = !followPhone
                            if (!followPhone) cameraOn = false
                        }
                    } else {
                        SkyBarButton("Move by touch", SkyIcons.hand, selected = true, modifier = Modifier.weight(1f)) { }
                    }
                    SkyBarButton("Camera", SkyIcons.camera, selected = showCamera, enabled = support != SensorSupport.NONE, modifier = Modifier.weight(1f)) {
                        when {
                            showCamera -> cameraOn = false
                            cameraGranted() -> { cameraOn = true; followPhone = true; cameraNote = null }
                            else -> sheet = Sheet.CAMERA_ASK
                        }
                    }
                    SkyBarButton("What's up?", SkyIcons.list, modifier = Modifier.weight(1f)) { sheet = Sheet.LIST }
                    SkyBarButton("More", SkyIcons.more, modifier = Modifier.weight(1f)) { sheet = Sheet.MORE }
                }
                if (support == SensorSupport.NONE) {
                    Text("This device cannot tell which way it is pointing, so move the sky with your finger or the arrow buttons.", style = MaterialTheme.typography.bodySmall, color = p.text,
                        modifier = Modifier.background(Color(0x990B1630), RoundedCornerShape(8.dp)).padding(6.dp))
                }
            }
        }

        // ---------------------------------------------------------------------------- sheets
        when (sheet) {
            Sheet.NONE -> Unit
            Sheet.CHOOSE -> SkySheet("Several things are here. Which one?", onClose = { sheet = Sheet.NONE }) {
                for (id in chooseIds) {
                    val o = objects[id] ?: continue
                    SkyObjectRow(o, frame?.above?.firstOrNull { it.id == id }) { vm.select(id); sheet = Sheet.NONE }
                }
            }
            Sheet.LIST -> SkySheet("What's up there?", onClose = { sheet = Sheet.NONE }) {
                val shown = frame?.above.orEmpty().filter { st ->
                    val o = objects[st.id] ?: return@filter false
                    SkyWords.filterKey(o.type) in settings.skyTypes && (!settings.skyFavouritesOnly || st.id in favourites)
                }.sortedWith(compareBy({ if (it.visibility == SkyVisibility.POTENTIALLY_VISIBLE) 0 else 1 }, { -it.elevationDeg }))
                Text(
                    if (shown.isEmpty()) "Nothing from the app's catalogue is above the horizon of ${city.name} with these filters."
                    else "${shown.size} things from the app's catalogue are above the horizon of ${city.name}. The ones that might be seen come first.",
                    style = MaterialTheme.typography.bodyLarge, color = p.textMuted,
                )
                for (st in shown.take(60)) {
                    val o = objects[st.id] ?: continue
                    SkyObjectRow(o, st) {
                        vm.select(st.id)
                        if (!phoneMode) { touchAz = st.azimuthDeg; touchEl = st.elevationDeg.coerceIn(-10.0, 90.0) }
                        sheet = Sheet.NONE
                    }
                }
                if (shown.size > 60) Text("…and ${shown.size - 60} more. Use the filters in \"More\" to show fewer.", style = MaterialTheme.typography.bodyMedium, color = p.textMuted)
            }
            Sheet.CAMERA_ASK -> SkySheet("Show the real sky behind the dots?", onClose = { sheet = Sheet.NONE }) {
                Text("The camera picture goes behind the drawn dots, so you can see your real sky with them.", style = MaterialTheme.typography.bodyLarge, color = p.text)
                Text("The picture stays on this device. Nothing is saved or sent, and the app does not look for anything in it.", style = MaterialTheme.typography.bodyLarge, color = p.textMuted)
                Text("Your phone will ask if the app may use the camera. You can say no: the drawn sky works just the same.", style = MaterialTheme.typography.bodyLarge, color = p.textMuted)
                PrimaryButton("Ask to use the camera", Modifier.fillMaxWidth()) { sheet = Sheet.NONE; askCamera.launch(Manifest.permission.CAMERA) }
                SecondaryButton("Not now", Modifier.fillMaxWidth()) { sheet = Sheet.NONE }
            }
            Sheet.LINE_UP -> SkySheet("Line up the sky", onClose = { sheet = Sheet.NONE; lineUpTarget = null }) {
                LineUpPanel(
                    frame = frame,
                    phoneMode = phoneMode,
                    target = lineUpTarget,
                    onTarget = { lineUpTarget = it },
                    headingOffset = settings.headingOffsetDeg,
                    onAlign = {
                        val f = frame ?: return@LineUpPanel "The sky is not ready yet."
                        val ref = referenceOf(f, lineUpTarget) ?: return@LineUpPanel "Choose the Moon or a star first."
                        val raw = pose.unalignedBasis(obs?.declinationDeg ?: 0.0, rotation) ?: return@LineUpPanel "The motion sensor has not started yet."
                        if (!PoseAlignment.canAlignOn(raw, ref.second)) return@LineUpPanel "That is too high up to line up with. Choose one lower in the sky."
                        val a = PoseAlignment.fromReference(raw, ref.first, ref.second)
                        scope.launch { c.settings.update { it.copy(headingOffsetDeg = a.headingOffsetDeg, elevationOffsetDeg = 0.0) } }
                        lineUpTarget = null
                        "Lined up. The dots turned by ${a.headingOffsetDeg.roundToInt()}°."
                    },
                    onNudge = { d -> scope.launch { c.settings.update { it.copy(headingOffsetDeg = wrap180(it.headingOffsetDeg + d)) } } },
                    onReset = { scope.launch { c.settings.update { it.copy(headingOffsetDeg = 0.0, elevationOffsetDeg = 0.0) } } },
                )
            }
            Sheet.MORE -> SkySheet("More", onClose = { sheet = Sheet.NONE }) {
                SectionTitle("Time")
                val tt = time
                if (tt != null) {
                    TimeControls(
                        badge = badge,
                        replay = tt.replayOf != null,
                        nowSupported = vm.nowSupported(),
                        offsetMinutes = vm.offsetMinutes(),
                        maxHours = settings.passWindowHours,
                        speed = tt.speed,
                        following = tt.following,
                        onBackToNow = { vm.backToNow() },
                        onOffset = { vm.setOffsetMinutes(it) },
                        onSpeed = { vm.setSpeed(it) },
                    )
                }
                if (phoneMode) {
                    SectionTitle("Directions")
                    Text("If the dots do not match the real sky, line them up with the Moon or a bright star.", style = MaterialTheme.typography.bodyLarge, color = p.textMuted)
                    SecondaryButton("Line up the sky", Modifier.fillMaxWidth()) { sheet = Sheet.LINE_UP }
                }
                SectionTitle("What to show")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (key in listOf("payload", "rocket_body", "debris", "unknown")) {
                        ChoiceButton(SkyWords.filterName(key), key in settings.skyTypes) {
                            scope.launch { c.settings.update { s -> s.copy(skyTypes = if (key in s.skyTypes) s.skyTypes - key else s.skyTypes + key) } }
                        }
                    }
                }
                ChoiceButton("Only my favourites", settings.skyFavouritesOnly, Modifier.fillMaxWidth()) {
                    scope.launch { c.settings.update { s -> s.copy(skyFavouritesOnly = !s.skyFavouritesOnly) } }
                }
                ChoiceButton("Show names", settings.skyLabels, Modifier.fillMaxWidth()) {
                    scope.launch { c.settings.update { s -> s.copy(skyLabels = !s.skyLabels) } }
                }
                SectionTitle("What the shapes mean")
                SkyLegend()
                SectionTitle("Watching from")
                Text("${city.label} (the centre of the city)", style = MaterialTheme.typography.bodyLarge, color = p.text)
                SecondaryButton("Choose another city", Modifier.fillMaxWidth(), onClick = onChooseCity)
                SectionTitle("About this sky")
                AboutThisSky(city.name, catalog?.mode == DataMode.DEMO, catalog?.manifest?.attribution)
                SecondaryButton("Learn why satellites appear and disappear", Modifier.fillMaxWidth()) { onLesson("appear-and-disappear") }
                SecondaryButton("Learn about satellites and other lights", Modifier.fillMaxWidth()) { onLesson("satellites-and-other-lights") }
            }
        }
    }
}

private const val MOON_TARGET = "__moon__"
private const val MIN_FOV = 25.0
private const val MAX_FOV = 110.0

private fun wrap180(d: Double): Double = ((d + 180.0) % 360.0 + 360.0) % 360.0 - 180.0

/** Azimuth and elevation of the chosen line-up reference: the Moon or a bright star, never the Sun. */
private fun referenceOf(f: SkyFrame, target: String?): Pair<Double, Double>? = when (target) {
    null -> null
    MOON_TARGET -> f.moon?.let { it.azimuthDeg to it.elevationDeg }
    else -> f.stars.firstOrNull { it.name == target }?.let { it.azimuthDeg to it.elevationDeg }
}

@Composable
private fun LineUpPanel(
    frame: SkyFrame?,
    phoneMode: Boolean,
    target: String?,
    onTarget: (String?) -> Unit,
    headingOffset: Double,
    onAlign: () -> String,
    onNudge: (Double) -> Unit,
    onReset: () -> Unit,
) {
    val p = LocalSpace.current
    var result by remember { mutableStateOf<String?>(null) }
    Text("Phone compasses can be a few degrees off. Use something you can really see in the sky to fix it.", style = MaterialTheme.typography.bodyLarge, color = p.text)
    if (!phoneMode) {
        Text("Lining up works when the sky follows your phone. Turn on \"Follow my phone\" first.", style = MaterialTheme.typography.bodyLarge, color = p.textMuted)
        return
    }
    // Candidates: the Moon and bright stars that are clearly up but not overhead. The Sun is never offered.
    val choices = buildList {
        frame?.moon?.takeIf { it.elevationDeg in 5.0..PoseAlignment.MAX_REFERENCE_ELEVATION_DEG }?.let { add(MOON_TARGET to "The Moon, ${SkyWords.whereInSky(it.azimuthDeg, it.elevationDeg)}") }
        frame?.stars.orEmpty().filter { it.elevationDeg in 10.0..PoseAlignment.MAX_REFERENCE_ELEVATION_DEG }.sortedBy { it.vMag }.take(4)
            .forEach { add(it.name to "${it.name} (bright star), ${SkyWords.whereInSky(it.azimuthDeg, it.elevationDeg)}") }
    }
    if (frame?.light == SkyLight.DAY && choices.none { it.first == MOON_TARGET }) {
        Text("In daytime, stars cannot be seen. You can still turn the dots a little with the buttons below.", style = MaterialTheme.typography.bodyLarge, color = p.textMuted)
    } else if (choices.isEmpty()) {
        Text("Nothing good to line up with is in the sky right now.", style = MaterialTheme.typography.bodyLarge, color = p.textMuted)
    }
    for ((key, words) in choices) ChoiceButton(words, target == key, Modifier.fillMaxWidth()) { onTarget(key); result = null }
    if (target != null) {
        Text("1. Find it in the real sky.\n2. Point the back of the phone at it, so it is in the middle ring.\n3. Hold still and tap the button.", style = MaterialTheme.typography.bodyLarge, color = p.text)
        PrimaryButton("It's in the middle ring", Modifier.fillMaxWidth()) { result = onAlign() }
    }
    result?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = p.good, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
    SectionTitle("Small turns")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SecondaryButton("◀ Turn dots left", Modifier.weight(1f)) { onNudge(-2.0) }
        SecondaryButton("Turn dots right ▶", Modifier.weight(1f)) { onNudge(2.0) }
    }
    Text("Turned by hand: ${headingOffset.roundToInt()}°", style = MaterialTheme.typography.bodyMedium, color = p.textMuted)
    SecondaryButton("Undo all lining up", Modifier.fillMaxWidth(), onClick = onReset)
}

/**
 * The two lines of the folded strip: what is chosen and where it is, or what to do when nothing is
 * chosen. The daytime sentence stays here too, so the Sun warning is never folded away.
 */
internal fun skyStrip(
    selected: CatalogObject?,
    frame: SkyFrame?,
    failure: String?,
    cityName: String,
    aboveCount: Int,
    phoneMode: Boolean,
    kind: SkyTimeKind,
): Pair<String, String> {
    if (selected != null) {
        val st = frame?.selected
        val line = when {
            failure != null -> "We cannot work out where it is."
            st == null -> "Working out where it is…"
            st.elevationDeg > 0 -> SkyWords.whereInSky(st.azimuthDeg, st.elevationDeg).replaceFirstChar { it.uppercase() } + " · " + SkyWords.visibilityShort(st.visibility)
            else -> if (kind == SkyTimeKind.NOW) "Below the horizon right now" else "Below the horizon at that time"
        }
        return selected.name to line
    }
    val title = if (phoneMode) "Move the phone around. Tap a shape." else "Drag the sky. Tap a shape."
    val line = when {
        frame == null -> "Getting the sky ready…"
        frame.light == SkyLight.DAY -> "Daytime: the sky is too bright to see satellites. Never look at the Sun."
        aboveCount > 0 -> (if (aboveCount == 1) "1 thing is" else "$aboveCount things are") + " above $cityName's horizon " + when (kind) {
            SkyTimeKind.NOW -> "now"
            else -> "at that time"
        }
        else -> "Nothing from the app's catalogue is above the horizon"
    }
    return title to line
}

/** Buttons that do what dragging and pinching do (brief §6: no interaction is gesture-only). */
@Composable
private fun TouchPad(onLook: (Double, Double) -> Unit, onZoom: (Float) -> Unit, modifier: Modifier = Modifier) {
    val p = LocalSpace.current
    Surface(shape = RoundedCornerShape(16.dp), color = p.surface.copy(alpha = 0.85f), border = BorderStroke(1.dp, p.outline), modifier = modifier) {
        Column(Modifier.padding(4.dp)) {
            Row {
                PadButton("◀", "Look left") { onLook(-15.0, 0.0) }
                PadButton("▲", "Look up") { onLook(0.0, 10.0) }
                PadButton("▶", "Look right") { onLook(15.0, 0.0) }
            }
            Row {
                PadButton("−", "See more of the sky") { onZoom(0.8f) }
                PadButton("▼", "Look down") { onLook(0.0, -10.0) }
                PadButton("+", "Look closer") { onZoom(1.25f) }
            }
        }
    }
}

@Composable
private fun PadButton(symbol: String, label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.size(ChildTarget).semantics { contentDescription = label }) {
        Text(symbol, style = MaterialTheme.typography.titleLarge, color = LocalSpace.current.text)
    }
}

@Composable
private fun IdleHint(light: SkyLight?, cityName: String, aboveCount: Int, issAvailable: Boolean, phoneMode: Boolean, kind: SkyTimeKind, onFindIss: () -> Unit, onList: () -> Unit) {
    val p = LocalSpace.current
    Text(
        if (phoneMode) "Hold the phone up and move it around. Tap a shape to find out what it is."
        else "Drag the sky to look around. Tap a shape to find out what it is.",
        style = MaterialTheme.typography.bodyLarge, color = p.text,
    )
    // The counts and the daylight note describe the sky being shown, which is not always now.
    val (are, isDay) = when (kind) {
        SkyTimeKind.NOW -> "are above $cityName's horizon now" to "It is daytime in $cityName."
        SkyTimeKind.PREDICTION -> "will be above $cityName's horizon at that time" to "It will be daytime in $cityName then."
        SkyTimeKind.EARLIER, SkyTimeKind.REPLAY -> "were above $cityName's horizon at that time" to "It was daytime in $cityName then."
    }
    if (aboveCount > 0) Text("$aboveCount things from the app's catalogue $are.", style = MaterialTheme.typography.bodyLarge, color = p.textMuted)
    if (light == SkyLight.DAY) {
        Text("$isDay The satellites are still there, but the sky is too bright to see them. Never look at the Sun.", style = MaterialTheme.typography.bodyLarge, color = p.textMuted)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (issAvailable) PrimaryButton("Find the space station", Modifier.weight(1f), onClick = onFindIss)
        SecondaryButton("What's up there?", Modifier.weight(1f), onClick = onList)
    }
}

@Composable
private fun Banner(text: String, colour: Color, dark: Boolean, action: String? = null, onAction: () -> Unit = {}) {
    Surface(shape = RoundedCornerShape(14.dp), color = colour, modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, style = MaterialTheme.typography.bodyLarge, color = if (dark) Color(0xFF1A1400) else LocalSpace.current.text, modifier = Modifier.weight(1f))
            if (action != null) TextButton(onClick = onAction, modifier = Modifier.heightIn(min = ChildTarget)) {
                Text(action, style = MaterialTheme.typography.labelLarge, color = Color(0xFF1A1400))
            }
        }
    }
}

/** Spoken summary of the chart for TalkBack; refreshed a few times a second at most. */
private fun chartDescription(probe: SkyChartProbe, frame: SkyFrame?, objects: Map<Long, CatalogObject>, cityName: String, selectedId: Long?): String {
    val b = probe.basis ?: return "Sky chart for $cityName. Waiting for the motion sensor."
    val pointing = DeviceOrientation.pointing(b)
    val dir = if (pointing.azimuthReliable) "towards the ${SkyWords.direction(pointing.azimuthDeg)}, " else ""
    val shown = probe.positions.size
    val sel = selectedId?.let { objects[it] }?.let { o ->
        val st = frame?.selected
        when {
            st == null -> " Selected: ${o.name}."
            st.elevationDeg <= 0 -> " Selected: ${o.name}, below the horizon."
            probe.selectedOnScreen -> " Selected: ${o.name}, on the screen."
            else -> " Selected: ${o.name}, " + when (probe.turn) {
                ark.spacetrace.sky.TurnHint.LEFT -> "turn left."
                ark.spacetrace.sky.TurnHint.RIGHT -> "turn right."
                ark.spacetrace.sky.TurnHint.UP -> "look up."
                ark.spacetrace.sky.TurnHint.DOWN -> "look lower."
                ark.spacetrace.sky.TurnHint.TURN_AROUND -> "turn around."
                null -> "off the screen."
            }
        }
    } ?: ""
    return "Sky chart for $cityName, looking ${dir}${pointing.elevationDeg.roundToInt()} degrees up. $shown objects on the screen. " +
        "Use \"What's up?\" for a list.$sel"
}

/** The time label of the sky: "Now", or a coloured "Prediction · …", "Earlier · …", "Replay · …". Opens the time controls. */
@Composable
private fun TimeBadge(badge: String, kind: SkyTimeKind, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = LocalSpace.current
    val now = kind == SkyTimeKind.NOW
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (now) p.surface.copy(alpha = 0.92f) else p.caution,
        border = BorderStroke(2.dp, if (now) p.good else p.caution),
        modifier = modifier.heightIn(min = ChildTarget),
    ) {
        Box(contentAlignment = Alignment.CenterStart) {
            Text(
                badge,
                style = MaterialTheme.typography.labelLarge,
                color = if (now) p.text else Color(0xFF1A1400),
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}
