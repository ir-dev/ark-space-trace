package ark.spacetrace.app.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsStore by preferencesDataStore(name = "settings")

enum class UpdatePolicy { UNMETERED_ONLY, ANY_NETWORK, OFF }

/** Everything the app remembers about preferences. All of it stays on this device (docs/privacy.md). */
data class Settings(
    val onboardingDone: Boolean = false,
    /** Natural Earth id of the chosen observing city, or null when none is chosen yet. */
    val cityId: Int? = null,
    val nightTheme: Boolean = false,
    /** Null = follow the system "remove animations" setting. */
    val reducedMotion: Boolean? = null,
    val haptics: Boolean = true,
    val showMoreDetail: Boolean = false,
    val skyTypes: Set<String> = setOf("payload", "rocket_body", "debris", "unknown"),
    val skyFavouritesOnly: Boolean = false,
    val skyLabels: Boolean = true,
    val headingOffsetDeg: Double = 0.0,
    val elevationOffsetDeg: Double = 0.0,
    val passWindowHours: Int = 48,
    val updatePolicy: UpdatePolicy = UpdatePolicy.UNMETERED_ONLY,
    /**
     * A grown-up allowed the app to fetch one new real picture of the Earth a day from NASA
     * (parent area). Off by default: it is a request to a server that is not the app's own.
     */
    val realEarthPictures: Boolean = false,
    val parentPinHash: String? = null,
    val parentPinSalt: String? = null,
)

class SettingsRepository(private val context: Context) {
    private object K {
        val onboarding = booleanPreferencesKey("onboarding_done")
        val city = intPreferencesKey("city_id")
        val night = booleanPreferencesKey("night_theme")
        val reducedMotion = stringPreferencesKey("reduced_motion")
        val haptics = booleanPreferencesKey("haptics")
        val moreDetail = booleanPreferencesKey("more_detail")
        val skyTypes = stringSetPreferencesKey("sky_types")
        val skyFav = booleanPreferencesKey("sky_favourites_only")
        val skyLabels = booleanPreferencesKey("sky_labels")
        val heading = doublePreferencesKey("heading_offset_deg")
        val elevation = doublePreferencesKey("elevation_offset_deg")
        val passWindow = intPreferencesKey("pass_window_hours")
        val update = stringPreferencesKey("update_policy")
        val realEarth = booleanPreferencesKey("real_earth_pictures")
        val pinHash = stringPreferencesKey("parent_pin_hash")
        val pinSalt = stringPreferencesKey("parent_pin_salt")
    }

    val settings: Flow<Settings> = context.settingsStore.data.map { p -> p.toSettings() }

    private fun Preferences.toSettings() = Settings(
        onboardingDone = this[K.onboarding] ?: false,
        cityId = this[K.city],
        nightTheme = this[K.night] ?: false,
        reducedMotion = this[K.reducedMotion]?.toBooleanStrictOrNull(),
        haptics = this[K.haptics] ?: true,
        showMoreDetail = this[K.moreDetail] ?: false,
        skyTypes = this[K.skyTypes] ?: Settings().skyTypes,
        skyFavouritesOnly = this[K.skyFav] ?: false,
        skyLabels = this[K.skyLabels] ?: true,
        headingOffsetDeg = this[K.heading] ?: 0.0,
        elevationOffsetDeg = this[K.elevation] ?: 0.0,
        passWindowHours = (this[K.passWindow] ?: 48).coerceIn(24, 72),
        updatePolicy = this[K.update]?.let { runCatching { UpdatePolicy.valueOf(it) }.getOrNull() } ?: UpdatePolicy.UNMETERED_ONLY,
        realEarthPictures = this[K.realEarth] ?: false,
        parentPinHash = this[K.pinHash],
        parentPinSalt = this[K.pinSalt],
    )

    suspend fun update(block: (Settings) -> Settings) {
        context.settingsStore.edit { p ->
            val s = block(p.toSettings())
            p[K.onboarding] = s.onboardingDone
            if (s.cityId != null) p[K.city] = s.cityId else p.remove(K.city)
            p[K.night] = s.nightTheme
            if (s.reducedMotion != null) p[K.reducedMotion] = s.reducedMotion.toString() else p.remove(K.reducedMotion)
            p[K.haptics] = s.haptics
            p[K.moreDetail] = s.showMoreDetail
            p[K.skyTypes] = s.skyTypes
            p[K.skyFav] = s.skyFavouritesOnly
            p[K.skyLabels] = s.skyLabels
            p[K.heading] = s.headingOffsetDeg
            p[K.elevation] = s.elevationOffsetDeg
            p[K.passWindow] = s.passWindowHours.coerceIn(24, 72)
            p[K.update] = s.updatePolicy.name
            p[K.realEarth] = s.realEarthPictures
            if (s.parentPinHash != null) p[K.pinHash] = s.parentPinHash else p.remove(K.pinHash)
            if (s.parentPinSalt != null) p[K.pinSalt] = s.parentPinSalt else p.remove(K.pinSalt)
        }
    }

    /** Full local reset of preferences (parent area). */
    suspend fun clearAll() {
        context.settingsStore.edit { it.clear() }
    }
}
