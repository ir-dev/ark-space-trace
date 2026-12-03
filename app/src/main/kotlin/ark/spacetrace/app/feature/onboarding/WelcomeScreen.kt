package ark.spacetrace.app.feature.onboarding

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ark.spacetrace.app.ui.components.ArkIcons
import ark.spacetrace.app.ui.components.ArkScreen
import ark.spacetrace.app.ui.components.ArkWordmark
import ark.spacetrace.app.ui.components.EarthScene
import ark.spacetrace.app.ui.components.Pip
import ark.spacetrace.app.ui.components.PillButton
import ark.spacetrace.app.ui.components.PrimaryButton
import ark.spacetrace.app.ui.components.SecondaryButton
import ark.spacetrace.app.ui.components.SpaceBackdrop
import ark.spacetrace.app.ui.components.StepDots
import ark.spacetrace.app.ui.theme.LocalSpace

/** First launch: a working scene at once, "Explore now", and an optional short tour. No permissions. */
@Composable
fun WelcomeScreen(onExploreNow: () -> Unit, onTour: () -> Unit) {
    val p = LocalSpace.current
    SpaceBackdrop {
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            val viewport = maxHeight
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                // At least the screen's height: the buttons sit at the bottom on tall screens, and
                // everything scrolls on short ones or with very large text.
                Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().heightIn(min = viewport).padding(horizontal = 20.dp, vertical = 16.dp)) {
                    // Weights share out any spare height (the Column's minimum is the screen height),
                    // keeping the picture and words centred above the buttons.
                    Spacer(Modifier.weight(0.5f))
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        ArkWordmark(Modifier.align(Alignment.CenterHorizontally))
                        Box(Modifier.fillMaxWidth().aspectRatio(1.3f)) {
                            EarthScene(Modifier.fillMaxSize())
                            Pip(Modifier.size(118.dp).align(Alignment.BottomStart), "wave")
                        }
                        Text(
                            "Hello, explorer!",
                            style = MaterialTheme.typography.displaySmall,
                            color = p.text,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().semantics { heading() },
                        )
                        Text(
                            "Earth has many helpers going around it: satellites that take pictures, carry messages and help " +
                                "people find their way. Let's find them, follow them, and learn how they work.",
                            style = MaterialTheme.typography.bodyLarge, color = p.textMuted, textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Column(Modifier.padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        PrimaryButton("Explore now", Modifier.fillMaxWidth(), icon = ArkIcons.rocket, onClick = onExploreNow)
                        SecondaryButton("Show me around first", Modifier.fillMaxWidth(), onClick = onTour)
                    }
                }
            }
        }
    }
}

private data class TourPage(val title: String, val body: String, val icon: DrawScope.(Color) -> Unit, val colour: @Composable () -> Color)

private val pages = listOf(
    TourPage("Look at the sky", "Point the phone at the sky, or move the sky chart with your finger. " +
        "It shows where satellites are for the city you choose.", ArkIcons.sky) { LocalSpace.current.accent2 },
    TourPage("Explore around Earth", "Spin the globe and follow a satellite on its journey. You can speed time up or stop it.",
        ArkIcons.earth) { LocalSpace.current.accent3 },
    TourPage("How do satellites work?", "Short lessons with things to try, little labs, and a word list. " +
        "Tap \"Read it to me\" to hear the words.", ArkIcons.satellite) { LocalSpace.current.accent4 },
    TourPage("Your journal", "Save what you explored. Everything stays on this phone or tablet. " +
        "A grown-up can change settings in \"For grown-ups\".", ArkIcons.journal) { LocalSpace.current.accent },
)

@Composable
fun TourScreen(onFinish: () -> Unit) {
    var index by rememberSaveable { mutableIntStateOf(0) }
    val page = pages[index]
    val colour = page.colour()
    val p = LocalSpace.current
    ArkScreen(title = "A quick tour", onBack = if (index > 0) ({ index -= 1 }) else onFinish, actions = {
        PillButton("Skip", onClick = onFinish)
    }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StepDots(pages.size, index, Modifier.weight(1f), color = colour)
            Text(
                "${index + 1} of ${pages.size}",
                style = MaterialTheme.typography.labelMedium, color = p.textMuted,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(220.dp).clip(CircleShape)
                    .background(Brush.radialGradient(listOf(colour.copy(alpha = 0.3f), colour.copy(alpha = 0.06f), Color.Transparent))),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(156.dp).clip(CircleShape).background(p.surface).border(2.dp, colour.copy(alpha = 0.7f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(Modifier.size(96.dp)) { page.icon(this, colour) }
                }
            }
        }
        Text(page.title, style = MaterialTheme.typography.headlineMedium, color = p.text, modifier = Modifier.semantics { heading() })
        Text(page.body, style = MaterialTheme.typography.bodyLarge, color = p.text)
        if (index < pages.lastIndex) {
            PrimaryButton("Next", Modifier.fillMaxWidth().padding(top = 8.dp)) { index += 1 }
        } else {
            PrimaryButton("Start exploring", Modifier.fillMaxWidth().padding(top = 8.dp), icon = ArkIcons.rocket, onClick = onFinish)
        }
    }
}
