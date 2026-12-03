package ark.spacetrace.app.feature.objects

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.invisibleToUser
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import ark.spacetrace.app.container
import ark.spacetrace.app.data.Settings
import ark.spacetrace.app.feature.journal.EntryKind
import ark.spacetrace.app.feature.journal.Favourite
import ark.spacetrace.app.feature.journal.JournalEntry
import ark.spacetrace.app.feature.journal.ObservationStatus
import ark.spacetrace.app.feature.sky.SkyTimeText
import ark.spacetrace.app.feature.sky.SkyWords
import ark.spacetrace.app.feature.sky.legendShape
import ark.spacetrace.app.ui.components.ArkIcons
import ark.spacetrace.app.ui.components.ArkScreen
import ark.spacetrace.app.ui.components.Callout
import ark.spacetrace.app.ui.components.DetailSwitch
import ark.spacetrace.app.ui.components.InfoCard
import ark.spacetrace.app.ui.components.Pip
import ark.spacetrace.app.ui.components.PrimaryButton
import ark.spacetrace.app.ui.components.ReadToMeButton
import ark.spacetrace.app.ui.components.SecondaryButton
import ark.spacetrace.app.ui.components.SectionTitle
import ark.spacetrace.app.ui.components.Tag
import ark.spacetrace.app.ui.pictures.ObjectPictureCard
import ark.spacetrace.app.ui.pictures.ObjectPictures
import ark.spacetrace.app.ui.theme.LocalSpace
import ark.spacetrace.catalog.CatalogObject
import ark.spacetrace.orbit.Geodetic
import ark.spacetrace.orbit.PassSearchResult
import ark.spacetrace.sky.SkyFailure
import ark.spacetrace.sky.SkyVisibility
import ark.spacetrace.sky.SkyObjectState
import ark.spacetrace.sky.SkySkipReason
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

data class ObjectActions(
    val back: () -> Unit,
    val follow: (Long) -> Unit,
    val showInSky: (Long) -> Unit,
    val lesson: (String) -> Unit,
    val passes: (Long) -> Unit,
    val chooseCity: () -> Unit,
)

/** Where one object is at the described moment, or why the app cannot say. */
private data class LiveInfo(val state: SkyObjectState?, val failure: SkyFailure?, val at: Instant)

/**
 * OBJECT DETAILS (brief §5): name and catalogue number, purpose or "We do not have that detail",
 * type and status side by side, launch and owner as the catalogue gives them, predicted values kept
 * apart from catalogue facts, next passes for the chosen city, and the four actions.
 */
@Composable
fun ObjectScreen(objectId: Long, settings: Settings, actions: ObjectActions) {
    val data = rememberSpaceData(settings)
    val st = data.state
    val obj = st?.byId?.get(objectId)
    if (obj == null) {
        ArkScreen(title = "Object", onBack = actions.back) {
            when {
                st == null && data.loadError == null -> Text("Opening the catalogue…", style = MaterialTheme.typography.bodyLarge, color = LocalSpace.current.textMuted)
                else -> {
                    Pip(Modifier.size(140.dp).align(Alignment.CenterHorizontally), "think", "Pip the explorer, thinking")
                    InfoCard(
                        "We could not find it",
                        "Catalogue number $objectId is not in the orbit data on this device. Public catalogues do not list everything, and this one is a selection.",
                        icon = ArkIcons.info,
                    ) { SecondaryButton("Go back", Modifier.fillMaxWidth(), onClick = actions.back) }
                }
            }
        }
        return
    }
    ObjectDetails(obj, data, settings, actions)
}

@Composable
private fun ObjectDetails(o: CatalogObject, data: SpaceData, settings: Settings, actions: ObjectActions) {
    val c = LocalContext.current.container
    val p = LocalSpace.current
    val scope = rememberCoroutineScope()
    val dao = c.journalDb.dao()
    val favourites by dao.favourites().collectAsState(initial = emptyList())
    val favourite = favourites.any { it.objectId == o.id }
    var showDetail by rememberSaveable(o.id) { mutableStateOf(settings.showMoreDetail) }
    var toast by remember { mutableStateOf<String?>(null) }
    val voice by c.narrator.state.collectAsState()
    DisposableEffect(o.id) { onDispose { c.narrator.stop() } }

    val engine = data.engine
    val canPlace = engine?.has(o.id) == true
    val skip: SkySkipReason? = engine?.skipped?.get(o.id)

    // Live values once a second while the screen is in front (none in the background, brief §12).
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        val job = scope.launch { while (true) { delay(1000); tick++ } }
        onPauseOrDispose { job.cancel() }
    }
    val live by produceState<LiveInfo?>(null, engine, tick, data.city?.id, data.nowSupported) {
        val e = engine ?: return@produceState
        if (!e.has(o.id) || data.nowSupported == null) return@produceState
        // Without a city, height and speed are still right (they do not depend on the observer);
        // distance and direction are then never shown.
        val observer = data.observer ?: Geodetic(0.0, 0.0, 0.0)
        val at = data.moment()
        value = withContext(Dispatchers.Default) {
            runCatching {
                val snap = e.snapshot(at, observer, listOf(o.id))
                LiveInfo(snap.objects.firstOrNull(), snap.failed[o.id], at)
            }.getOrNull()
        }
    }
    val passes by produceState<PassSearchResult?>(null, engine, data.city?.id, data.nowSupported, settings.passWindowHours) {
        val e = engine ?: return@produceState
        val obs = data.observer ?: return@produceState
        if (!e.has(o.id) || data.nowSupported == null) return@produceState
        value = withContext(Dispatchers.Default) { runCatching { e.passes(o.id, obs, data.moment(), settings.passWindowHours.toDouble()) }.getOrNull() }
    }
    val summary = remember(engine, o.id) { engine?.orbitSummary(o.id) }
    val epoch = remember(engine, o.id) { engine?.elementEpoch(o.id) }

    val purpose = ObjectWords.purpose(o)
    val cameDown = ObjectWords.cameDown(o)
    val where = whereSentence(o, live, data, canPlace, skip)
    val speakId = "object/${o.id}"
    val speaking = voice.speakingId == speakId

    // The name is the page heading below; the bar says what kind of page this is.
    ArkScreen(title = "About it", onBack = actions.back) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(52.dp).semantics { invisibleToUser() }) { legendShape(o.type, p, filled = live?.state?.sunlit == true) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(o.name, style = MaterialTheme.typography.headlineMedium, color = p.text, modifier = Modifier.semantics { heading() })
                Text("Catalogue number ${o.id}", style = MaterialTheme.typography.bodyMedium, color = p.textMuted)
                if (o.altNames.isNotEmpty()) Text("Also called ${o.altNames.joinToString(", ")}", style = MaterialTheme.typography.bodyMedium, color = p.textMuted)
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Tag("Type: ${SkyWords.typeName(o.type)}", color = p.accent2)
            Tag("Status: ${SkyWords.statusName(o.opsStatus)}", color = p.accent4)
            data.dataTag?.let { Tag(it, color = if (data.demo) p.caution else p.good) }
            if (favourite) Tag("★ Favourite", color = p.accent)
        }
        // A real photo for the two that have one in the app; a general drawing of its kind otherwise.
        ObjectPictures.of(o)?.let { ObjectPictureCard(it) }

        InfoCard("What it is", listOfNotNull(purpose, ObjectWords.brightNote(o)).joinToString(" "), accent = p.accent2, icon = ArkIcons.satellite)
        if (cameDown != null) Callout(cameDown, color = p.accent3)

        SectionTitle(if (data.isReplay) "On the replay day" else "Right now")
        Text(where, style = MaterialTheme.typography.bodyLarge, color = p.text, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        live?.state?.let { s ->
            // "Below the horizon" is already said by the sentence above; the others add to it.
            if (data.city != null && s.visibility != SkyVisibility.BELOW_HORIZON) Text(SkyWords.visibility(s.visibility, o.type, live = !data.isReplay), style = MaterialTheme.typography.bodyLarge, color = p.textMuted)
            FactRow("Height above Earth", ObjectWords.km(s.altitudeKm))
            FactRow("Speed", ObjectWords.speed(s.inertialSpeedKmS))
            if (data.city != null) FactRow("Distance from your observing city", ObjectWords.km(s.rangeKm))
            Text(SkyWords.span(s.span), style = MaterialTheme.typography.bodyMedium, color = p.textMuted)
        }
        if (canPlace) Text(
            "These numbers are predicted from orbit data and change all the time.",
            style = MaterialTheme.typography.bodySmall, color = p.textMuted,
        )

        ReadToMeButton(speaking, voice.available) {
            if (speaking) c.narrator.stop() else c.narrator.speak(speakId, listOfNotNull(o.name, purpose, cameDown, where).joinToString(" "))
        }

        // The four actions the brief asks for, plus a favourite. Each says what it does in words.
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (canPlace) PrimaryButton("See it around Earth", Modifier.fillMaxWidth(), icon = ArkIcons.earth, color = p.accent3) { actions.follow(o.id) }
            if (canPlace) PrimaryButton("Show in the sky", Modifier.fillMaxWidth(), icon = ArkIcons.sky, color = p.accent2) { actions.showInSky(o.id) }
            val (lesson, label) = ObjectWords.lessonFor(o)
            SecondaryButton(label, Modifier.fillMaxWidth(), icon = ArkIcons.book) { actions.lesson(lesson) }
            SecondaryButton("Save to my journal", Modifier.fillMaxWidth(), icon = ArkIcons.journal) {
                scope.launch {
                    dao.insert(
                        JournalEntry(
                            createdAtMillis = System.currentTimeMillis(),
                            kind = EntryKind.OBJECT,
                            status = ObservationStatus.EXPLORED,
                            objectId = o.id,
                            objectName = o.name,
                            snapshotId = data.state?.manifest?.snapshotId,
                            demoData = data.demo,
                            cityName = data.city?.name,
                            predictedAtMillis = live?.at?.toEpochMilli(),
                            elementEpoch = o.elements?.epoch,
                        ),
                    )
                    toast = "Saved to your journal as \"Explored\". That means you looked it up, not that you saw it."
                }
            }
            SecondaryButton(if (favourite) "★ Remove from favourites" else "☆ Add to favourites", Modifier.fillMaxWidth()) {
                scope.launch {
                    if (favourite) dao.removeFavourite(o.id) else dao.addFavourite(Favourite(o.id, o.name, System.currentTimeMillis()))
                    toast = if (favourite) "Removed from your favourites." else "Added to your favourites."
                }
            }
            toast?.let { Callout(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, p.good) }
        }

        if (canPlace) PassesPreview(o, data, passes, actions)

        DetailSwitch(showDetail, { showDetail = it })
        if (showDetail) MoreDetail(o, data, live, summary, epoch, skip)

        Text(SkyWords.PREDICTION_NOT_SIGHTING, style = MaterialTheme.typography.bodySmall, color = p.textMuted)
        data.attribution?.let { Text(it + if (data.demo) " Demo data from a fixed day." else "", style = MaterialTheme.typography.bodySmall, color = p.textMuted) }
    }
}

private fun whereSentence(o: CatalogObject, live: LiveInfo?, data: SpaceData, canPlace: Boolean, skip: SkySkipReason?): String {
    if (!canPlace) return when {
        data.engine == null -> "Working out where it is…"
        ObjectWords.cameDown(o) != null -> "Because it came back down, there is no orbit to show."
        skip == SkySkipReason.NO_ELEMENTS -> "We do not have orbit data for it, so we can't show where it is."
        else -> "Its orbit data can't be used, so we can't show where it is."
    }
    if (live == null) return "Working out where it is…"
    when (live.failure) {
        SkyFailure.OUT_OF_BOUNDS -> return "Its orbit data are too old for this day, so we won't guess where it is."
        SkyFailure.PROPAGATION_FAILED -> return "We could not work out where it is from its orbit data."
        null -> Unit
    }
    val s = live.state ?: return "Working out where it is…"
    val city = data.city ?: return "It is about ${ObjectWords.km(s.altitudeKm)} above Earth. Choose a city to see where it is in your sky."
    val zone = data.zone
    val at = if (data.isReplay) " at ${SkyTimeText.dateTime(live.at, zone)}" else ""
    return if (s.elevationDeg > 0) "In the sky of ${city.name}$at: ${SkyWords.whereInSky(s.azimuthDeg, s.elevationDeg)}."
    else "Below the horizon of ${city.name}$at, on the other side of Earth."
}

@Composable
private fun FactRow(label: String, value: String) {
    val p = LocalSpace.current
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.Top) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = p.textMuted, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Text(value, style = MaterialTheme.typography.titleMedium, color = p.text, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun PassesPreview(o: CatalogObject, data: SpaceData, result: PassSearchResult?, actions: ObjectActions) {
    val p = LocalSpace.current
    val city = data.city
    SectionTitle(if (city != null) "When it comes over ${city.name}" else "When it comes over")
    if (city == null) {
        if (!data.cityLoading) InfoCard(null, "Choose a town or city to see when it passes over. The app never uses your phone's location.", accent = p.accent2) {
            SecondaryButton("Choose a city", Modifier.fillMaxWidth(), icon = ArkIcons.pin, onClick = actions.chooseCity)
        }
        return
    }
    val zone = data.zone
    val now = data.moment()
    when (result) {
        null -> Text("Looking for the next passes…", style = MaterialTheme.typography.bodyLarge, color = p.textMuted)
        is PassSearchResult.Failed, PassSearchResult.Cancelled -> Text("We could not work out its passes from these orbit data.", style = MaterialTheme.typography.bodyLarge, color = p.textMuted)
        is PassSearchResult.Passes -> {
            val hours = ((result.windowEnd.epochSecond - result.windowStart.epochSecond) / 3600.0).roundToInt()
            when {
                result.alwaysAboveHorizon -> Text("It stays above the horizon of ${city.name} the whole time we looked ($hours hours).", style = MaterialTheme.typography.bodyLarge, color = p.text)
                result.passes.isEmpty() -> Text("It does not come over ${city.name} in the next $hours hours.", style = MaterialTheme.typography.bodyLarge, color = p.text)
                else -> for (ps in result.passes.take(3)) {
                    val start = ps.rise?.at
                    val whenText = if (start == null || !start.isAfter(now)) "Crossing the sky now" else SkyTimeText.dayAndTime(start, now, zone)
                    InfoCard(
                        whenText + SkyTimeText.cityClock(start ?: now, zone, city.name),
                        "Highest ${ps.culmination.elevationDeg.roundToInt()}° up, in the ${SkyWords.direction(ps.culmination.azimuthDeg)}. ${SkyWords.passVisibility(ps.visibility)}",
                        accent = if (ps.visibility == ark.spacetrace.orbit.PassVisibility.LIKELY_VISIBLE) p.good else p.outline,
                        icon = ArkIcons.clock,
                    )
                }
            }
            SecondaryButton("See all passes", Modifier.fillMaxWidth(), icon = ArkIcons.clock) { actions.passes(o.id) }
        }
    }
}

@Composable
private fun MoreDetail(o: CatalogObject, data: SpaceData, live: LiveInfo?, summary: ark.spacetrace.orbit.OrbitSummary?, epoch: Instant?, skip: SkySkipReason?) {
    val p = LocalSpace.current
    val utc = ZoneId.of("UTC")
    val catalogueFacts = buildList {
        add("Catalogue number" to o.id.toString())
        add("International designator" to (o.intlDes ?: ObjectWords.NO_DETAIL))
        add("Type (as the catalogue says)" to SkyWords.typeFormal(o.type) + (o.providerType?.let { " ($it)" } ?: ""))
        add("Status (as the catalogue says)" to (o.providerOpsStatus?.let { "\"$it\" — " } ?: "") + SkyWords.statusName(o.opsStatus))
        add("Owner" to (ObjectWords.ownerName(o.owner)?.let { name -> name + (o.owner?.let { if (name.startsWith("catalogue code")) "" else " ($it)" } ?: "") } ?: ObjectWords.NO_DETAIL))
        add("Launch" to (ObjectWords.launch(o) ?: ObjectWords.NO_DETAIL))
        o.decayDate?.let { add("Came down" to (ObjectWords.date(it) ?: it)) }
        add("Size and mass" to "We do not have its size or mass.")
        o.rcsM2?.let { add("Radar size (RCS)" to "${ObjectWords.fmt(it, 2)} m². This is how strongly it reflects radar, not its real size.") }
        add("Groups it was downloaded from" to o.groups.joinToString(", ").ifBlank { ObjectWords.NO_DETAIL })
    }
    val orbitFacts = buildList {
        summary?.let { s ->
            add("Orbit family" to ObjectWords.familyName(s.family))
            add("Once around Earth" to ObjectWords.minutes(s.periodMinutes))
            add("Lowest / highest point" to "${ObjectWords.km(s.perigeeAltitudeKm)} / ${ObjectWords.km(s.apogeeAltitudeKm)} (mean orbit)")
        }
        o.elements?.let { e ->
            add("Inclination" to "${ObjectWords.fmt(e.inclination, 1)}° (tilt of the orbit to the equator)")
            add("Eccentricity" to "${ObjectWords.fmt(e.eccentricity, 4)} (0 is a circle)")
            add("Mean-element theory" to "${e.meanElementTheory}, frame ${e.refFrame}, time ${e.timeSystem}")
        }
        epoch?.let { add("Orbit data from" to SkyTimeText.dateTime(it, utc) + " UTC") }
        if (skip != null) add("Why it is not placed" to when (skip) {
            SkySkipReason.NOT_ELIGIBLE -> "The catalogue marks it as not computable (for example it came down)."
            SkySkipReason.NO_ELEMENTS -> "There is no orbit data for it."
            SkySkipReason.BAD_EPOCH -> "Its orbit data have a date we cannot read."
            SkySkipReason.REJECTED_ELEMENTS -> "Its orbit data did not pass our checks."
        })
    }
    val predicted = buildList {
        live?.state?.let { s ->
            add("At" to SkyTimeText.dateTime(live.at, data.zone) + " (" + data.zone.id + "), " + SkyTimeText.dateTime(live.at, utc) + " UTC")
            add("Height above Earth" to ObjectWords.km(s.altitudeKm) + " (above the WGS84 ellipsoid)")
            add("Speed" to "${ObjectWords.fmt(s.inertialSpeedKmS, 2)} km/s (relative to Earth's centre, not turning with Earth)")
            if (data.city != null) {
                add("Distance from your observing city" to ObjectWords.km(s.rangeKm) + " (from the city centre)")
                add("Direction" to "azimuth ${ObjectWords.fmt(s.azimuthDeg, 1)}° from true north, elevation ${ObjectWords.fmt(s.elevationDeg, 1)}° above a flat horizon")
                add("Getting closer or further" to when {
                    s.rangeRateKmS < -0.05 -> "coming closer at ${ObjectWords.fmt(-s.rangeRateKmS, 2)} km/s"
                    s.rangeRateKmS > 0.05 -> "moving away at ${ObjectWords.fmt(s.rangeRateKmS, 2)} km/s"
                    else -> "about the same distance"
                })
            }
            add("Sunlight" to when (s.sunlit) { true -> "in sunlight"; false -> "in Earth's shadow"; null -> "unknown" })
        }
    }
    DetailTable("From the catalogue", catalogueFacts)
    DetailTable("Its orbit (from the orbit data)", orbitFacts)
    if (predicted.isNotEmpty()) DetailTable("Predicted, changes all the time", predicted)
    Text(
        "Ages of orbit data are a freshness sign, not a measured error. Snapshot: ${data.state?.manifest?.snapshotId ?: "—"}.",
        style = MaterialTheme.typography.bodySmall, color = p.textMuted,
    )
}

@Composable
private fun DetailTable(title: String, rows: List<Pair<String, String>>) {
    val p = LocalSpace.current
    if (rows.isEmpty()) return
    Text(title, style = MaterialTheme.typography.titleMedium, color = p.accent, modifier = Modifier.padding(top = 6.dp).semantics { heading() })
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((k, v) in rows) {
            Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
                Text(k, style = MaterialTheme.typography.labelMedium, color = p.textMuted)
                Text(v, style = MaterialTheme.typography.bodyLarge, color = p.text)
            }
        }
    }
}
