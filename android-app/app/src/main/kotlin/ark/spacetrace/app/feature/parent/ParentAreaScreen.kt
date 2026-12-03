package ark.spacetrace.app.feature.parent

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import ark.spacetrace.app.BuildConfig
import ark.spacetrace.app.container
import ark.spacetrace.app.data.CatalogState
import ark.spacetrace.app.data.DataMode
import ark.spacetrace.app.data.EarthPictures
import ark.spacetrace.app.data.EarthTodayRepository
import ark.spacetrace.app.data.RealEarthPicture
import ark.spacetrace.app.data.Settings
import ark.spacetrace.app.data.UpdatePolicy
import ark.spacetrace.app.feature.journal.JournalExport
import ark.spacetrace.app.sync.SnapshotSync
import ark.spacetrace.app.ui.components.ChildTarget
import ark.spacetrace.app.ui.components.ArkScreen
import ark.spacetrace.app.ui.components.ChoiceButton
import ark.spacetrace.app.ui.components.InfoCard
import ark.spacetrace.app.ui.components.PrimaryButton
import ark.spacetrace.app.ui.components.SecondaryButton
import ark.spacetrace.app.ui.components.SectionTitle
import ark.spacetrace.app.ui.theme.LocalSpace
import ark.spacetrace.catalog.Eligibility
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Parent area: behind the adult gate. Settings, data provenance, export, reset, privacy, licences. */
@Composable
fun ParentAreaScreen(settings: Settings, onBack: () -> Unit, onChangeCity: () -> Unit, onResetDone: () -> Unit) {
    var unlocked by rememberSaveable { mutableStateOf(false) }
    ArkScreen(title = "For grown-ups", onBack = onBack) {
        if (!unlocked) AdultGate(settings, onUnlocked = { unlocked = true }, onCancel = onBack)
        else ParentContent(settings, onChangeCity, onResetDone)
    }
}

@Composable
private fun ParentContent(settings: Settings, onChangeCity: () -> Unit, onResetDone: () -> Unit) {
    val context = LocalContext.current
    val c = context.container
    val scope = rememberCoroutineScope()
    val p = LocalSpace.current
    val catalog by c.catalog.state.collectAsState()
    val sync by c.catalog.sync.collectAsState()
    var refreshing by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { c.catalog.load() }
    val cityState by produceState<ark.spacetrace.app.data.City?>(null, settings.cityId) { value = c.cityRepo().byId(settings.cityId) }
    val city = cityState
    val zone = ZoneId.systemDefault()
    val dt = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM).withZone(zone)
    fun fmt(iso: String?) = iso?.let { runCatching { dt.format(Instant.parse(it)) }.getOrDefault(it) } ?: "never"

    // ---- Data -------------------------------------------------------------------------------
    SectionTitle("Orbit data")
    catalog?.let { DataProvenance(it, ::fmt) }
    InfoCard(
        "Updates",
        if (c.catalog.updatesConfigured) {
            "The app can download a new catalogue file about once a day. It sends no information about " +
                "this device, the city or the journal: every device asks for the same file.\n\n" +
                "Last try: ${fmt(sync.lastAttemptAt)}. ${sync.lastOutcome ?: ""}\nLast success: ${fmt(sync.lastSuccessAt)}."
        } else {
            "This build has no update address, so it uses the demo data that came with the app. " +
                "Everything works offline; positions are a replay of the demo period."
        },
    ) {
        if (c.catalog.updatesConfigured) {
            Text("Download new data", style = MaterialTheme.typography.titleMedium, color = p.text)
            for ((policy, label) in listOf(
                UpdatePolicy.UNMETERED_ONLY to "On Wi-Fi only",
                UpdatePolicy.ANY_NETWORK to "On any network",
                UpdatePolicy.OFF to "Never (keep current data)",
            )) {
                ChoiceButton(label, settings.updatePolicy == policy, Modifier.fillMaxWidth()) {
                    scope.launch {
                        c.settings.update { it.copy(updatePolicy = policy) }
                        SnapshotSync.apply(context, policy)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PrimaryButton(if (refreshing) "Checking…" else "Check now", enabled = !refreshing) {
                    refreshing = true
                    scope.launch { c.catalog.refresh(); refreshing = false }
                }
                SecondaryButton("Remove downloads") { confirm = "downloads" }
            }
        }
    }

    // ---- Real pictures of the Earth ------------------------------------------------------------
    SectionTitle("Pictures of Earth")
    val earthPicture by c.earthToday.picture.collectAsState()
    var earthNote by remember { mutableStateOf<String?>(null) }
    InfoCard(
        null,
        "\"Explore around Earth\" can show a real picture of the whole Earth, clouds and all, taken by the " +
            "NOAA-20 weather satellite. The app comes with the picture of ${EarthPictures.dayWords(RealEarthPicture.BUNDLED.day)}.\n\n" +
            "If you switch this on, the app fetches a newer picture from NASA about once a day, on Wi-Fi only " +
            "(about half a megabyte). Every device asks for the same picture: the request holds a date and " +
            "nothing about this device, the city or the journal. NASA's server sees this device's internet " +
            "address, as any website does.\n\n" +
            "Picture in use: ${EarthPictures.dayWords(earthPicture.day)}" + (if (earthPicture.bundled) " (came with the app)." else " (downloaded)."),
    ) {
        SettingSwitch("Fetch newer pictures from NASA", "One picture a day, the same for everyone", settings.realEarthPictures) { on ->
            earthNote = null
            scope.launch {
                c.settings.update { it.copy(realEarthPictures = on) }
                if (on) {
                    earthNote = "Looking for a newer picture…"
                    earthNote = when (val r = c.earthToday.refresh()) {
                        is EarthTodayRepository.Outcome.Installed -> "Now showing ${EarthPictures.dayWords(r.day)}."
                        EarthTodayRepository.Outcome.AlreadyCurrent -> "This is already the newest picture."
                        is EarthTodayRepository.Outcome.Failed -> "No newer picture could be fetched just now (${r.reason}). The app will try again later."
                        EarthTodayRepository.Outcome.NotAllowed -> null
                    }
                } else {
                    c.earthToday.clear()
                    earthNote = "Downloaded pictures removed. The picture that came with the app is in use."
                }
            }
        }
        earthNote?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = p.textMuted, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
    }

    // ---- City -------------------------------------------------------------------------------
    SectionTitle("Observing city")
    InfoCard(
        city?.label ?: "No city chosen",
        "Predictions are for the centre of the chosen city, so times and directions are approximate " +
            "for places away from it. The city stays on this device. The app never asks for the device location.",
    ) { SecondaryButton("Change city", onClick = onChangeCity) }

    // ---- Display and sky -------------------------------------------------------------------
    SectionTitle("Display")
    SettingSwitch("Night viewing colours", "Dimmer colours for outdoors after dark. Turning the screen brightness down helps too.", settings.nightTheme) { v ->
        scope.launch { c.settings.update { it.copy(nightTheme = v) } }
    }
    Text("Animations", style = MaterialTheme.typography.titleMedium, color = p.text)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((value, label) in listOf(null to "Follow the device", true to "Reduced", false to "Full")) {
            ChoiceButton(label, settings.reducedMotion == value) { scope.launch { c.settings.update { it.copy(reducedMotion = value) } } }
        }
    }
    SettingSwitch("Gentle vibration", "A short buzz on some actions, never as the only signal.", settings.haptics) { v ->
        scope.launch { c.settings.update { it.copy(haptics = v) } }
    }
    SettingSwitch("Open lessons on \"More detail\"", "Children can still switch between the simple and the detailed text.", settings.showMoreDetail) { v ->
        scope.launch { c.settings.update { it.copy(showMoreDetail = v) } }
    }
    SectionTitle("Sky and passes")
    Text("Look ahead for passes", style = MaterialTheme.typography.titleMedium, color = p.text)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (h in listOf(24, 48, 72)) ChoiceButton("$h hours", settings.passWindowHours == h, Modifier.weight(1f)) {
            scope.launch { c.settings.update { it.copy(passWindowHours = h) } }
        }
    }
    SettingSwitch("Show names in the sky", "Labels for the brightest few objects; tap any object for its name.", settings.skyLabels) { v ->
        scope.launch { c.settings.update { it.copy(skyLabels = v) } }
    }
    InfoCard(
        "Compass alignment",
        "Heading correction ${"%.1f".format(settings.headingOffsetDeg)}°, tilt correction ${"%.1f".format(settings.elevationOffsetDeg)}°. " +
            "These are set in Sky with \"Line it up\".",
    ) {
        SecondaryButton("Reset alignment") { scope.launch { c.settings.update { it.copy(headingOffsetDeg = 0.0, elevationOffsetDeg = 0.0) } } }
    }

    // ---- Journal ----------------------------------------------------------------------------
    SectionTitle("Journal")
    InfoCard(
        null,
        "The journal, favourites and lesson progress are kept only on this device and are not backed up " +
            "by the app. You can share a text copy using your device's share menu.",
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PrimaryButton("Share a copy") {
                scope.launch {
                    val dao = c.journalDb.dao()
                    val text = JournalExport.text(dao.entries().first(), dao.favourites().first(), dao.progress().first(), zone, Instant.now())
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_SUBJECT, "Ark Space Trace journal")
                        .putExtra(Intent.EXTRA_TEXT, text)
                    context.startActivity(Intent.createChooser(send, "Share the journal"))
                }
            }
            SecondaryButton("Delete journal") { confirm = "journal" }
        }
    }

    // ---- Reset ------------------------------------------------------------------------------
    SectionTitle("Start again")
    InfoCard(null, "Removes the journal, favourites, lesson progress, the chosen city, settings, the PIN and downloaded data and pictures from this device.") {
        SecondaryButton("Reset everything") { confirm = "all" }
    }

    // ---- Privacy, licences, about -------------------------------------------------------------
    SectionTitle("Privacy")
    InfoCard(
        null,
        "No account, no ads, no analytics, no chat, no in-app purchases. The app does not ask for location, " +
            "microphone, contacts or photos. The camera is optional, used only while the sky camera view is open, " +
            "and nothing it sees is saved or sent. Reading aloud uses a voice installed on the device. " +
            "The app uses the network for two things only, both described above: the catalogue download, if this " +
            "build has one, and the daily picture of Earth from NASA, if you switch it on.",
    ) {
        if (BuildConfig.PRIVACY_URL.isNotBlank()) LinkButton("Read the privacy policy", BuildConfig.PRIVACY_URL)
        if (BuildConfig.SUPPORT_URL.isNotBlank()) LinkButton("Help and contact", BuildConfig.SUPPORT_URL)
    }
    SectionTitle("Sources and licences")
    InfoCard(
        null,
        "Orbit data: CelesTrak (celestrak.org), from US Space Force data published via Space-Track.org.\n" +
            "Orbit model: SGP4, ported from the public code by David Vallado et al. (AIAA 2006-6753).\n" +
            "Compass model: World Magnetic Model 2025 (NOAA NCEI / British Geological Survey), public domain.\n" +
            "City list: Natural Earth populated places, public domain.\n" +
            "Earth pictures: NASA Blue Marble Next Generation and Black Marble (NASA Earth Observatory), and " +
            "daily pictures from NASA's Global Imagery Browse Services (GIBS), part of NASA's Earth Science " +
            "Data and Information System (ESDIS).\n" +
            "Photographs of the International Space Station and the Hubble Space Telescope: NASA.\n" +
            "NASA does not endorse this app.\n" +
            "App artwork (crew, satellites, debris): made for Ark Space Trace.\n" +
            "Fonts: Fredoka (The Fredoka Project Authors) and Nunito (The Nunito Project Authors), " +
            "SIL Open Font License 1.1.\n" +
            "Libraries: AndroidX, Jetpack Compose, CameraX, Room, WorkManager, DataStore, Kotlin and kotlinx " +
            "(Apache License 2.0).\nLesson sources are listed in each lesson.",
    )
    SectionTitle("About")
    InfoCard(
        "Ark Space Trace ${BuildConfig.VERSION_NAME}",
        "Inspired by a young explorer.\nPredictions come from published orbit data and can be wrong. " +
            "This app does not track objects live and cannot confirm a sighting.",
    )

    notice?.let { Text(it, color = p.good, style = MaterialTheme.typography.bodyLarge) }

    confirm?.let { what ->
        val (title, body) = when (what) {
            "downloads" -> "Remove downloaded data?" to "The app goes back to the demo data that came with it."
            "journal" -> "Delete the journal?" to "This removes every journal entry and favourite on this device. It cannot be undone."
            else -> "Reset everything?" to "This removes all the app's data on this device. It cannot be undone."
        }
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(title) },
            text = { Text(body) },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    scope.launch {
                        when (what) {
                            "downloads" -> { c.catalog.clearDownloads(); notice = "Downloaded data removed." }
                            "journal" -> {
                                val dao = c.journalDb.dao()
                                dao.clearEntries(); dao.clearFavourites()
                                notice = "Journal deleted."
                            }
                            else -> {
                                val dao = c.journalDb.dao()
                                dao.clearEntries(); dao.clearFavourites(); dao.clearProgress()
                                c.catalog.clearDownloads()
                                c.earthToday.clear()
                                c.narrator.stop()
                                c.settings.clearAll()
                                SnapshotSync.apply(context, Settings().updatePolicy)
                                onResetDone()
                            }
                        }
                    }
                }, modifier = Modifier.semantics { role = Role.Button }) { Text(if (what == "downloads") "Remove" else "Delete") }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Keep") } },
        )
    }
}

@Composable
private fun DataProvenance(state: CatalogState, fmt: (String?) -> String) {
    val m = state.manifest
    val p = LocalSpace.current
    InfoCard(
        if (state.mode == DataMode.DEMO) "Demo data (replay)" else "Downloaded data",
        buildString {
            if (state.mode == DataMode.DEMO) {
                append("The app is using the demo catalogue that came with it. Sky and Explore replay the demo period, so what they show is not the sky right now.\n\n")
            }
            append("Snapshot ${m.snapshotId}, made ${fmt(m.generatedAt)}.\n")
            val byEligibility = state.objects.groupingBy { it.eligibility }.eachCount()
            append("${m.counts.total} objects: ${m.counts.eligible} with usable orbit data")
            byEligibility[Eligibility.DECAYED]?.let { append(", $it no longer in orbit") }
            byEligibility[Eligibility.NO_ELEMENTS]?.let { append(", $it without orbit data") }
            val other = state.objects.count { it.eligibility !in setOf(Eligibility.ELIGIBLE, Eligibility.DECAYED, Eligibility.NO_ELEMENTS) }
            if (other > 0) append(", $other whose data cannot be used here")
            append(".\n${m.counts.payloads} payloads, ${m.counts.rocketBodies} rocket bodies, ${m.counts.debris} debris, ${m.counts.unknownType} of unknown type.\n")
            for (s in m.sources) append("\n${s.name}: retrieved ${fmt(s.retrievedAt)}, groups ${s.groups.joinToString()}.")
            append("\n\n${m.attribution}")
        },
        accent = if (state.mode == DataMode.DEMO) p.caution else p.outline,
    ) {
        state.loadProblems.takeIf { it.isNotEmpty() }?.let {
            Text("Downloaded data could not be used: ${it.joinToString("; ")}. The app kept working with other data.",
                style = MaterialTheme.typography.bodyMedium, color = p.caution)
        }
    }
}

@Composable
private fun SettingSwitch(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val p = LocalSpace.current
    // The whole row is the switch: a bigger target, and one "on/off" control for screen readers.
    Row(
        Modifier.fillMaxWidth().heightIn(min = ChildTarget)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = p.text)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = p.textMuted)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** External links exist only here, behind the adult gate, and open in the browser. */
@Composable
private fun LinkButton(label: String, url: String) {
    val context = LocalContext.current
    TextButton(onClick = {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
    }, modifier = Modifier.fillMaxWidth().semantics { role = Role.Button }) {
        Text("$label (opens your browser)", style = MaterialTheme.typography.labelLarge)
    }
}

