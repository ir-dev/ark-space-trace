package ark.spacetrace.app.feature.objects

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ark.spacetrace.app.container
import ark.spacetrace.app.data.Settings
import ark.spacetrace.app.feature.journal.EntryKind
import ark.spacetrace.app.feature.journal.JournalEntry
import ark.spacetrace.app.feature.journal.ObservationStatus
import ark.spacetrace.app.feature.sky.SkyTimeText
import ark.spacetrace.app.feature.sky.SkyWords
import ark.spacetrace.app.ui.components.ArkIcons
import ark.spacetrace.app.ui.components.ArkScreen
import ark.spacetrace.app.ui.components.Callout
import ark.spacetrace.app.ui.components.DetailSwitch
import ark.spacetrace.app.ui.components.InfoCard
import ark.spacetrace.app.ui.components.SecondaryButton
import ark.spacetrace.app.ui.components.SegmentedChoice
import ark.spacetrace.app.ui.components.Tag
import ark.spacetrace.app.ui.theme.LocalSpace
import ark.spacetrace.catalog.CatalogObject
import ark.spacetrace.orbit.Pass
import ark.spacetrace.orbit.PassSearchResult
import ark.spacetrace.orbit.PassTruncation
import ark.spacetrace.orbit.PassVisibility
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * PASSES (brief §5): the next passes over the chosen city in a bounded window (24, 48 or 72 hours;
 * PassPredictor never searches more than 72 h). Start, highest point and end with directions,
 * sunlight, local date and time with the zone, and the orbit-data epoch. Geometric passes and
 * "might be seen" passes are kept apart, and the assumptions are said plainly.
 */
@Composable
fun PassesScreen(objectId: Long, settings: Settings, onBack: () -> Unit, onChooseCity: () -> Unit, onShowInSky: (Long) -> Unit) {
    val c = LocalContext.current.container
    val p = LocalSpace.current
    val scope = rememberCoroutineScope()
    val data = rememberSpaceData(settings)
    val o = data.state?.byId?.get(objectId)
    var onlyVisible by rememberSaveable { mutableStateOf(false) }
    var showDetail by rememberSaveable { mutableStateOf(settings.showMoreDetail) }
    var toast by remember { mutableStateOf<String?>(null) }
    val hoursOptions = listOf(24, 48, 72)
    var hoursIndex by rememberSaveable { mutableIntStateOf(hoursOptions.indexOf(settings.passWindowHours).takeIf { it >= 0 } ?: 1) }
    val hours = hoursOptions[hoursIndex]

    val from = remember(data.nowSupported) { data.moment() }
    val result by produceState<PassSearchResult?>(null, data.engine, data.city?.id, data.nowSupported, hours) {
        value = null
        val e = data.engine ?: return@produceState
        val obs = data.observer ?: return@produceState
        if (data.nowSupported == null || !e.has(objectId)) return@produceState
        value = withContext(Dispatchers.Default) { runCatching { e.passes(objectId, obs, from, hours.toDouble()) }.getOrNull() }
    }

    ArkScreen(title = o?.let { "Passes: ${it.name}" } ?: "Passes", onBack = onBack) {
        val city = data.city
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (city != null) Tag("For ${city.name}", color = p.accent2, icon = ArkIcons.pin)
            data.dataTag?.let { Tag(it, color = if (data.demo) p.caution else p.good) }
        }
        when {
            o == null && data.state != null -> { InfoCard(null, "This object is not in the orbit data on this device."); return@ArkScreen }
            o == null -> { Text("Opening the catalogue…", color = p.textMuted); return@ArkScreen }
            city == null && !data.cityLoading -> {
                InfoCard("Choose a city first", "Passes are worked out for the centre of a town or city you choose. The app never uses your phone's location.", accent = p.accent2) {
                    SecondaryButton("Choose a city", Modifier.fillMaxWidth(), icon = ArkIcons.pin, onClick = onChooseCity)
                }
                return@ArkScreen
            }
            data.engine?.has(objectId) == false -> { InfoCard(null, "We can't work out passes for it, because its orbit data can't be used."); return@ArkScreen }
        }
        val obj = o ?: return@ArkScreen
        val zone = data.zone

        Text(
            "Times are in ${city?.name ?: "the city"} time (${zone.id}). " +
                (if (data.isReplay) "Replay of the demo day, starting ${SkyTimeText.dateTime(from, zone)}." else "Starting from now."),
            style = MaterialTheme.typography.bodyMedium, color = p.textMuted,
        )
        Text("Look ahead:", style = MaterialTheme.typography.titleSmall, color = p.text)
        SegmentedChoice(listOf("24 hours", "48 hours", "72 hours"), hoursIndex, { hoursIndex = it; scope.launch { c.settings.update { s -> s.copy(passWindowHours = hoursOptions[it]) } } })
        SegmentedChoice(listOf("All passes", "Might be seen"), if (onlyVisible) 1 else 0, { onlyVisible = it == 1 })
        DetailSwitch(showDetail, { showDetail = it })

        when (val r = result) {
            null -> Text("Looking for passes…", style = MaterialTheme.typography.bodyLarge, color = p.textMuted)
            PassSearchResult.Cancelled -> Text("Looking for passes…", style = MaterialTheme.typography.bodyLarge, color = p.textMuted)
            is PassSearchResult.Failed -> InfoCard(null, "We could not work out passes from these orbit data. They may be too old for this day.", icon = ArkIcons.info)
            is PassSearchResult.Passes -> {
                val shown = if (onlyVisible) r.passes.filter { it.visibility == PassVisibility.LIKELY_VISIBLE } else r.passes
                val searchedHours = ((r.windowEnd.epochSecond - r.windowStart.epochSecond) / 3600.0).roundToInt()
                Text(
                    when {
                        r.alwaysAboveHorizon -> "It stays above the horizon of ${city?.name} the whole time (typical for a satellite that stays over one place)."
                        r.neverAboveHorizon -> "It does not come above the horizon of ${city?.name} in the next $searchedHours hours."
                        shown.isEmpty() && onlyVisible -> "${r.passes.size} passes, but none we think might be seen. Try \"All passes\"."
                        else -> "${shown.size} ${if (shown.size == 1) "pass" else "passes"} in the next $searchedHours hours."
                    },
                    style = MaterialTheme.typography.titleMedium, color = p.text, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                if (r.truncated) Text(truncationNote(r.truncation), style = MaterialTheme.typography.bodyMedium, color = p.caution)
                for (ps in shown) PassCard(ps, r, from, zone, city?.name, showDetail) {
                    scope.launch {
                        c.journalDb.dao().insert(
                            JournalEntry(
                                createdAtMillis = System.currentTimeMillis(),
                                kind = EntryKind.OBJECT,
                                status = ObservationStatus.PREDICTED_PASS,
                                objectId = obj.id,
                                objectName = obj.name,
                                snapshotId = data.state?.manifest?.snapshotId,
                                demoData = data.demo,
                                cityName = city?.name,
                                predictedAtMillis = ps.culmination.at.toEpochMilli(),
                                elementEpoch = obj.elements?.epoch,
                            ),
                        )
                        toast = "Saved the predicted pass to your journal. It is a prediction, not a sighting."
                    }
                }
                toast?.let { Callout(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, p.good) }
            }
        }

        SecondaryButton("Show it in the sky now", Modifier.fillMaxWidth(), icon = ArkIcons.sky) { onShowInSky(obj.id) }
        InfoCard(
            "How we work these out",
            "We predict from orbit data for the centre of ${city?.name ?: "the city"}, with a flat horizon: no hills, trees or buildings. " +
                "\"Might be seen\" means it is in sunlight, your sky is dark (the Sun at least 6° below the horizon) and it climbs at least 10° up. " +
                "We do not work out how bright it is, and we do not know the weather or clouds. " +
                "Being somewhere else in or near the city can shift the times a little.",
            icon = ArkIcons.info,
        )
        data.engine?.elementEpoch(obj.id)?.let {
            Text("Orbit data from ${SkyTimeText.dateTime(it, ZoneId.of("UTC"))} UTC. ${data.attribution ?: ""}", style = MaterialTheme.typography.bodySmall, color = p.textMuted)
        }
    }
}

private fun truncationNote(t: PassTruncation?): String = when (t) {
    PassTruncation.BOUNDS_CLIPPED -> "We stopped early: after that, the orbit data are too old to use."
    PassTruncation.MAX_PASSES -> "There are more passes than we list; these are the first ones."
    PassTruncation.MAX_PROPAGATIONS -> "We stopped early to keep the phone fast."
    PassTruncation.PROPAGATION_ERROR -> "We stopped early because the orbit data stopped working (it may come down)."
    null -> "We searched a shorter time than asked."
}

@Composable
private fun PassCard(ps: Pass, r: PassSearchResult.Passes, now: Instant, zone: ZoneId, cityName: String?, detail: Boolean, onSave: () -> Unit) {
    val p = LocalSpace.current
    val rise = ps.rise
    val set = ps.set
    val inProgress = rise == null || !rise.at.isAfter(now)
    val title = when {
        inProgress -> "Crossing the sky now"
        else -> SkyTimeText.dayAndTime(rise.at, now, zone)
    } + SkyTimeText.cityClock(rise?.at ?: now, zone, cityName)
    val steps = buildList {
        add(if (rise != null && !inProgress) "Comes up at ${ObjectWords.time(rise.at, zone)} in the ${SkyWords.direction(rise.azimuthDeg)}." else "Already above the horizon when we started looking.")
        val high = ps.culmination.elevationDeg
        val highest = if (high >= 80) "almost straight up (${high.roundToInt()}°)" else "${high.roundToInt()}° up, in the ${SkyWords.direction(ps.culmination.azimuthDeg)}"
        add("Highest at ${ObjectWords.time(ps.culmination.at, zone)}: $highest." + if (high < 15) " That is low, so it may pass behind trees or buildings." else "")
        add(if (set != null) "Goes down at ${ObjectWords.time(set.at, zone)} in the ${SkyWords.direction(set.azimuthDeg)}." else "Still above the horizon when we stopped looking.")
    }
    InfoCard(
        title,
        steps.joinToString("\n"),
        accent = if (ps.visibility == PassVisibility.LIKELY_VISIBLE) p.good else p.outline,
        icon = ArkIcons.clock,
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Tag(ObjectWords.passTag(ps.visibility), color = if (ps.visibility == PassVisibility.LIKELY_VISIBLE) p.good else p.textMuted)
            if (ps.visibility != PassVisibility.LIKELY_VISIBLE) Tag("Above the horizon only", color = p.outline)
            ObjectWords.durationMinutes(ps)?.let { Tag("About $it min", color = p.accent4) }
        }
        Text(SkyWords.passVisibility(ps.visibility), style = MaterialTheme.typography.bodyLarge, color = p.text)
        Text(ObjectWords.sunlight(ps, r.windowStart, r.windowEnd, zone), style = MaterialTheme.typography.bodyMedium, color = p.textMuted)
        if (detail) {
            val utc = ZoneId.of("UTC")
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                rise?.let { Text("Rise ${SkyTimeText.dateTime(it.at, utc)} UTC, azimuth ${ObjectWords.fmt(it.azimuthDeg, 0)}°", style = MaterialTheme.typography.bodySmall, color = p.textMuted) }
                Text("Highest ${SkyTimeText.dateTime(ps.culmination.at, utc)} UTC, ${ObjectWords.fmt(ps.culmination.elevationDeg, 1)}° up, ${ObjectWords.km(ps.culmination.rangeKm)} from the city centre", style = MaterialTheme.typography.bodySmall, color = p.textMuted)
                set?.let { Text("Set ${SkyTimeText.dateTime(it.at, utc)} UTC, azimuth ${ObjectWords.fmt(it.azimuthDeg, 0)}°", style = MaterialTheme.typography.bodySmall, color = p.textMuted) }
                for (v in ps.visibleIntervals) Text("Might be seen ${ObjectWords.time(v.start, zone)}–${ObjectWords.time(v.end, zone)}", style = MaterialTheme.typography.bodySmall, color = p.textMuted)
            }
        }
        SecondaryButton("Save this pass to my journal", Modifier.fillMaxWidth(), icon = ArkIcons.journal, onClick = onSave)
    }
}

