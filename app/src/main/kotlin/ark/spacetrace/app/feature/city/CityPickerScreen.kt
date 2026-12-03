package ark.spacetrace.app.feature.city

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import ark.spacetrace.app.container
import ark.spacetrace.app.data.City
import ark.spacetrace.app.data.CityRepository
import ark.spacetrace.app.data.Settings
import ark.spacetrace.app.ui.components.ArkScreen
import ark.spacetrace.app.ui.components.ChildTarget
import ark.spacetrace.app.ui.components.ArkIcons
import ark.spacetrace.app.ui.components.ArkTextField
import ark.spacetrace.app.ui.components.PipSays
import ark.spacetrace.app.ui.components.PressableCard
import ark.spacetrace.app.ui.components.SecondaryButton
import ark.spacetrace.app.ui.components.SectionTitle
import ark.spacetrace.app.ui.theme.LocalSpace
import kotlinx.coroutines.launch

/**
 * Choose an observing city from the bundled list. Nothing leaves the device; there is no
 * location permission and no IP lookup. The choice is the city centre, which is approximate.
 */
@Composable
fun CityPickerScreen(settings: Settings, onDone: () -> Unit) {
    val c = LocalContext.current.container
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    val repo by produceState<CityRepository?>(null) { value = c.cityRepo() }
    val results = remember(query, repo) { repo?.search(query).orEmpty() }
    val demoCity = remember(repo) { repo?.cities?.firstOrNull { it.name == CityRepository.DEMO_CITY_NAME && it.capital == 1 } }
    fun choose(city: City?) = scope.launch {
        c.settings.update { it.copy(cityId = city?.id) }
        onDone()
    }

    ArkScreen(title = "Where are you watching from?", onBack = onDone) {
        PipSays(
            "Pick the nearest town or city. The app uses its centre, so times and directions are a little " +
                "different for places away from it. Your choice stays on this device.",
            state = "think",
        )
        ArkTextField(query, { query = it.take(60) }, "Type a town or city")
        if (query.isBlank() && demoCity != null) {
            SecondaryButton("Use the class demo city: ${demoCity.label}", Modifier.fillMaxWidth(), icon = ArkIcons.pin) { choose(demoCity) }
        }
        SectionTitle(if (query.isBlank()) "Some big cities" else "Matches")
        if (repo != null && results.isEmpty()) {
            Text("No town found with that name. Try a nearby bigger town.", style = MaterialTheme.typography.bodyLarge, color = LocalSpace.current.textMuted)
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (city in results) CityRow(city, city.id == settings.cityId) { choose(city) }
        }
        if (settings.cityId != null) SecondaryButton("Clear the city", Modifier.fillMaxWidth()) { choose(null) }
        Text(
            "City list: Natural Earth (public domain). ${repo?.cities?.size ?: 0} places.",
            style = MaterialTheme.typography.bodySmall, color = LocalSpace.current.textMuted,
        )
    }
}

@Composable
private fun CityRow(city: City, selected: Boolean, onClick: () -> Unit) {
    val p = LocalSpace.current
    PressableCard(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        tint = if (selected) p.accent else null,
        color = if (selected) p.surfaceHigh else p.surface.copy(alpha = 0.92f),
        border = BorderStroke(if (selected) 2.5.dp else 1.dp, if (selected) p.accent else p.outline),
        modifier = Modifier.fillMaxWidth().heightIn(min = ChildTarget).semantics {
            role = Role.Button
            if (selected) stateDescription = "Chosen"
        },
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(26.dp)) { (if (selected) ArkIcons.check else ArkIcons.pin)(this, if (selected) p.accent else p.accent2) }
            Spacer(Modifier.width(12.dp))
            Column {
                Text(city.name, style = MaterialTheme.typography.titleMedium, color = p.text)
                Text(listOf(city.region.takeIf { it.isNotBlank() && it != city.name }, city.country).filterNotNull().joinToString(", "),
                    style = MaterialTheme.typography.bodyMedium, color = p.textMuted)
            }
        }
    }
}
