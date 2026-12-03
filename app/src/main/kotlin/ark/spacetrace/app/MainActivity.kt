package ark.spacetrace.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import ark.spacetrace.app.data.Settings
import ark.spacetrace.app.feature.city.CityPickerScreen
import ark.spacetrace.app.feature.explore.ExploreScreen
import ark.spacetrace.app.feature.home.HomeActions
import ark.spacetrace.app.feature.learn.GlossaryScreen
import ark.spacetrace.app.feature.learn.LearnScreen
import ark.spacetrace.app.feature.learn.LessonActions
import ark.spacetrace.app.feature.learn.LessonScreen
import ark.spacetrace.app.feature.home.HomeScreen
import ark.spacetrace.app.feature.journal.JournalActions
import ark.spacetrace.app.feature.journal.JournalScreen
import ark.spacetrace.app.feature.lab.LabScreen
import ark.spacetrace.app.feature.objects.ObjectActions
import ark.spacetrace.app.feature.objects.ObjectScreen
import ark.spacetrace.app.feature.objects.PassesScreen
import ark.spacetrace.app.feature.objects.SearchScreen
import ark.spacetrace.app.feature.onboarding.TourScreen
import ark.spacetrace.app.feature.onboarding.WelcomeScreen
import ark.spacetrace.app.feature.parent.ParentAreaScreen
import ark.spacetrace.app.feature.sky.SkyScreen
import ark.spacetrace.app.ui.LocalReducedMotion
import ark.spacetrace.app.ui.components.ArkScreen
import ark.spacetrace.app.ui.illustrations.IllustrationGallery
import ark.spacetrace.app.ui.resolveReducedMotion
import ark.spacetrace.app.ui.theme.ArkTheme
import ark.spacetrace.app.ui.theme.SpaceColors
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // The app is always dark, so system bar icons are always light.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        setContent { ArkRoot() }
    }

    override fun onStop() {
        super.onStop()
        // Narration never continues in the background.
        container.narrator.stop()
    }
}

@Composable
private fun ArkRoot() {
    val c = LocalContext.current.container
    val loaded by c.settings.settings.collectAsState(initial = null)
    val settings = loaded
    if (settings == null) {
        Box(Modifier.fillMaxSize().background(SpaceColors.skyTop))
        return
    }
    val reduced = resolveReducedMotion(settings.reducedMotion)
    ArkTheme(night = settings.nightTheme) {
        CompositionLocalProvider(LocalReducedMotion provides reduced) {
            ArkNavHost(settings, reduced)
        }
    }
}

private const val WELCOME = "welcome"

@Composable
private fun ArkNavHost(settings: Settings, reduced: Boolean) {
    val nav = rememberNavController()
    val c = LocalContext.current.container
    val scope = rememberCoroutineScope()
    // Fixed for the life of this NavHost: changing a start destination later would rebuild the graph.
    val start = remember { if (settings.onboardingDone) Routes.HOME else WELCOME }
    val back: () -> Unit = { if (!nav.popBackStack()) nav.navigate(Routes.HOME) }
    fun finishOnboarding() = scope.launch {
        c.settings.update { it.copy(onboardingDone = true) }
        nav.navigate(Routes.HOME) { popUpTo(0) { inclusive = true } }
    }

    // Debug builds only: `adb shell am start ... --es route lab/orbit` opens a screen directly, for
    // checking screens on an emulator. Release builds ignore the extra.
    val activity = androidx.activity.compose.LocalActivity.current
    LaunchedEffect(Unit) {
        if (BuildConfig.DEBUG) activity?.intent?.getStringExtra("route")?.let { route -> runCatching { nav.navigate(route) } }
    }

    NavHost(
        navController = nav,
        startDestination = start,
        // A short slide with a fade: forward moves in from the right, Back from the left. None at all
        // with reduced motion.
        enterTransition = { if (reduced) EnterTransition.None else fadeIn(tween(260)) + slideInHorizontally(tween(320)) { it / 10 } },
        exitTransition = { if (reduced) ExitTransition.None else fadeOut(tween(200)) + slideOutHorizontally(tween(320)) { -it / 14 } },
        popEnterTransition = { if (reduced) EnterTransition.None else fadeIn(tween(260)) + slideInHorizontally(tween(320)) { -it / 10 } },
        popExitTransition = { if (reduced) ExitTransition.None else fadeOut(tween(200)) + slideOutHorizontally(tween(320)) { it / 14 } },
    ) {
        composable(WELCOME) { WelcomeScreen(onExploreNow = { finishOnboarding() }, onTour = { nav.navigate(Routes.TOUR) }) }
        composable(Routes.TOUR) { TourScreen(onFinish = { finishOnboarding() }) }
        composable(Routes.HOME) {
            HomeScreen(settings, HomeActions(
                sky = { nav.navigate(Routes.sky()) },
                explore = { nav.navigate(Routes.explore()) },
                learn = { nav.navigate(Routes.LEARN) },
                lesson = { nav.navigate(Routes.lesson(it)) },
                journal = { nav.navigate(Routes.JOURNAL) },
                search = { nav.navigate(Routes.SEARCH) },
                city = { nav.navigate(Routes.CITY) },
                parent = { nav.navigate(Routes.PARENT) },
            ))
        }
        composable(Routes.CITY) { CityPickerScreen(settings, onDone = back) }
        composable(Routes.PARENT) {
            ParentAreaScreen(
                settings,
                onBack = back,
                onChangeCity = { nav.navigate(Routes.CITY) },
                onResetDone = { nav.navigate(WELCOME) { popUpTo(0) { inclusive = true } } },
            )
        }
        composable(Routes.SKY, arguments = listOf(navArgument("objectId") { type = NavType.StringType; nullable = true })) { entry ->
            SkyScreen(
                settings = settings,
                initialObjectId = entry.arguments?.getString("objectId")?.toLongOrNull(),
                onBack = back,
                onChooseCity = { nav.navigate(Routes.CITY) },
                onLesson = { nav.navigate(Routes.lesson(it)) },
                onOpenObject = { nav.navigate(Routes.obj(it)) },
                onFollow = { nav.navigate(Routes.explore(it)) },
            )
        }
        composable(Routes.EXPLORE, arguments = listOf(navArgument("objectId") { type = NavType.StringType; nullable = true })) { entry ->
            ExploreScreen(
                settings = settings,
                initialObjectId = entry.arguments?.getString("objectId")?.toLongOrNull(),
                onBack = back,
                onOpenObject = { nav.navigate(Routes.obj(it)) },
                onShowInSky = { nav.navigate(Routes.sky(it)) },
                onLesson = { nav.navigate(Routes.lesson(it)) },
            )
        }
        composable(Routes.LEARN) {
            LearnScreen(onBack = back, onLesson = { nav.navigate(Routes.lesson(it)) }, onLab = { nav.navigate(Routes.lab(it)) }, onGlossary = { nav.navigate(Routes.GLOSSARY) })
        }
        composable(Routes.LESSON) { entry ->
            val id = entry.arguments?.getString("lessonId").orEmpty()
            LessonScreen(id, settings, LessonActions(
                back = back,
                openLab = { lab, preset -> nav.navigate(Routes.lab(lab, preset)) },
                openObject = { nav.navigate(Routes.obj(it)) },
                openLesson = { next -> nav.navigate(Routes.lesson(next)) { popUpTo(Routes.LESSON) { inclusive = true } } },
            ))
        }
        composable(Routes.LAB, arguments = listOf(navArgument("preset") { type = NavType.StringType; nullable = true })) { entry ->
            LabScreen(
                labId = entry.arguments?.getString("labId").orEmpty(),
                preset = entry.arguments?.getString("preset"),
                settings = settings,
                onBack = back,
                onLesson = { nav.navigate(Routes.lesson(it)) },
            )
        }
        composable(Routes.GLOSSARY) { GlossaryScreen(onBack = back) }
        composable(Routes.JOURNAL) {
            JournalScreen(JournalActions(
                back = back,
                openObject = { nav.navigate(Routes.obj(it)) },
                openLesson = { nav.navigate(Routes.lesson(it)) },
                openLab = { nav.navigate(Routes.lab(it)) },
                learn = { nav.navigate(Routes.LEARN) },
                sky = { nav.navigate(Routes.sky()) },
            ))
        }
        composable(Routes.SEARCH) { SearchScreen(settings, onBack = back, onOpenObject = { nav.navigate(Routes.obj(it)) }) }
        composable(Routes.OBJECT, arguments = listOf(navArgument("objectId") { type = NavType.LongType })) { entry ->
            ObjectScreen(entry.arguments?.getLong("objectId") ?: 0L, settings, ObjectActions(
                back = back,
                follow = { nav.navigate(Routes.explore(it)) },
                showInSky = { nav.navigate(Routes.sky(it)) },
                lesson = { nav.navigate(Routes.lesson(it)) },
                passes = { nav.navigate(Routes.passes(it)) },
                chooseCity = { nav.navigate(Routes.CITY) },
            ))
        }
        composable(Routes.PASSES, arguments = listOf(navArgument("objectId") { type = NavType.LongType })) { entry ->
            PassesScreen(
                entry.arguments?.getLong("objectId") ?: 0L, settings,
                onBack = back,
                onChooseCity = { nav.navigate(Routes.CITY) },
                onShowInSky = { nav.navigate(Routes.sky(it)) },
            )
        }
        // Debug builds only: every lesson picture in every state, for checking the drawings.
        if (BuildConfig.DEBUG) composable(DEV_ILLUSTRATIONS) {
            ArkScreen(title = "Pictures", onBack = back) { IllustrationGallery() }
        }
    }
}

private const val DEV_ILLUSTRATIONS = "dev/illustrations"

