package ark.spacetrace.app.feature.objects

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.invisibleToUser
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ark.spacetrace.app.container
import ark.spacetrace.app.data.Settings
import ark.spacetrace.app.feature.sky.SkyWords
import ark.spacetrace.app.feature.sky.legendShape
import ark.spacetrace.app.ui.components.ArkIcons
import ark.spacetrace.app.ui.components.ArkTextField
import ark.spacetrace.app.ui.components.ChildTarget
import ark.spacetrace.app.ui.components.ChoiceButton
import ark.spacetrace.app.ui.components.InfoCard
import ark.spacetrace.app.ui.components.ArkScreen
import ark.spacetrace.app.ui.components.PipSays
import ark.spacetrace.app.ui.components.SectionTitle
import ark.spacetrace.app.ui.components.Tag
import ark.spacetrace.app.ui.theme.LocalSpace
import ark.spacetrace.catalog.CatalogObject
import ark.spacetrace.catalog.Eligibility
import ark.spacetrace.catalog.ObjectType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Type filter of the search screen; "all" plus the three kinds a child can tell apart. */
internal enum class SearchKind(val label: String) {
    ALL("Everything"), SATELLITES("Satellites"), ROCKETS("Rocket parts"), DEBRIS("Debris");

    fun accepts(o: CatalogObject): Boolean = when (this) {
        ALL -> true
        SATELLITES -> o.type == ObjectType.PAYLOAD
        ROCKETS -> o.type == ObjectType.ROCKET_BODY
        DEBRIS -> o.type == ObjectType.DEBRIS
    }
}

/** Ready-made starting points: shown only when they are really in the catalogue on this device. */
internal val QUICK_PICKS = listOf(
    ObjectWords.ISS_ID to "The space station (ISS)",
    ObjectWords.CSS_ID to "China's space station",
    20580L to "Hubble Space Telescope",
    25338L to "A weather satellite (NOAA 15)",
    33591L to "A weather satellite (NOAA 19)",
)

/**
 * CATALOGUE SEARCH: names, other names, catalogue number and international designator, all on the
 * device (CatalogSearch). Objects without usable orbit data stay findable and say so; nothing is
 * sent anywhere.
 */
@Composable
fun SearchScreen(settings: Settings, onBack: () -> Unit, onOpenObject: (Long) -> Unit) {
    val c = LocalContext.current.container
    val p = LocalSpace.current
    val data = rememberSpaceData(settings)
    var query by rememberSaveable { mutableStateOf("") }
    var kindIndex by rememberSaveable { mutableIntStateOf(0) }
    val kind = SearchKind.entries[kindIndex]
    val favourites by c.journalDb.dao().favourites().collectAsState(initial = emptyList())

    val results by produceState<List<CatalogObject>?>(null, query, kind, data.state?.manifest?.snapshotId) {
        val st = data.state ?: return@produceState
        if (query.isBlank()) { value = null; return@produceState }
        delay(150) // let typing settle
        value = withContext(Dispatchers.Default) { st.search.search(query, limit = 60) { kind.accepts(it) } }
    }

    ArkScreen(title = "Find a satellite", onBack = onBack) {
        ArkTextField(query, { query = it.take(60) }, "Name or catalogue number")
        // Four choices do not fit one pill on a phone without breaking words, so they wrap.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((i, k) in SearchKind.entries.withIndex()) ChoiceButton(k.label, i == kindIndex) { kindIndex = i }
        }
        data.dataTag?.let { Tag("Searching ${data.state?.objects?.size ?: 0} objects · $it", color = if (data.demo) p.caution else p.good) }

        val list = results
        when {
            data.state == null && data.loadError != null -> InfoCard(null, "The orbit data could not be opened, so there is nothing to search right now.", icon = ArkIcons.info)
            data.state == null -> Text("Opening the catalogue…", style = MaterialTheme.typography.bodyLarge, color = p.textMuted)
            query.isBlank() -> {
                PipSays("Type a name like \"ISS\" or \"NOAA\", or a catalogue number. Or start with one of these.", title = "What shall we look for?", state = "think")
                val picks = QUICK_PICKS.mapNotNull { (id, label) -> data.state.byId[id]?.let { it to label } }
                for ((o, label) in picks) ResultRow(o, label) { onOpenObject(o.id) }
                if (favourites.isNotEmpty()) {
                    SectionTitle("Your favourites")
                    for (f in favourites) {
                        val o = data.state.byId[f.objectId]
                        if (o != null) ResultRow(o, "★ ${o.name}") { onOpenObject(o.id) }
                        else Text("★ ${f.name}: not in the orbit data on this device now.", style = MaterialTheme.typography.bodyMedium, color = p.textMuted)
                    }
                }
            }
            list == null -> Text("Looking…", style = MaterialTheme.typography.bodyLarge, color = p.textMuted)
            list.isEmpty() -> InfoCard(
                "Nothing found",
                "No object called \"$query\" in this catalogue${if (kind != SearchKind.ALL) " under ${kind.label}" else ""}. Public catalogues do not list everything, and this one is a selection. Let's try another name.",
                icon = ArkIcons.search,
            )
            else -> {
                Text(
                    if (list.size >= 60) "Showing the first 60 matches. Type more to narrow it down." else "${list.size} ${if (list.size == 1) "match" else "matches"}",
                    style = MaterialTheme.typography.titleMedium, color = p.text, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                for (o in list) ResultRow(o, null) { onOpenObject(o.id) }
            }
        }
    }
}

@Composable
private fun ResultRow(o: CatalogObject, label: String?, onClick: () -> Unit) {
    val p = LocalSpace.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = p.surface.copy(alpha = 0.92f),
        border = BorderStroke(1.dp, p.outline),
        modifier = Modifier.fillMaxWidth().heightIn(min = ChildTarget).semantics { role = Role.Button },
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(34.dp).semantics { invisibleToUser() }) { legendShape(o.type, p, filled = false) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(label ?: o.name, style = MaterialTheme.typography.titleMedium, color = p.text)
                val line = listOfNotNull(
                    if (label != null) o.name else null,
                    SkyWords.typeName(o.type),
                    SkyWords.statusName(o.opsStatus),
                    "No. ${o.id}",
                ).joinToString(" · ")
                Text(line, style = MaterialTheme.typography.bodyMedium, color = p.textMuted)
                if (o.eligibility != Eligibility.ELIGIBLE) {
                    FlowRow { Tag(if (ObjectWords.cameDown(o) != null) "Came back down" else "No orbit to show", color = p.accent3) }
                }
            }
        }
    }
}
