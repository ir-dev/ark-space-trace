package ark.spacetrace.app.data

import android.content.Context
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.util.Log
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** How the globe of "Explore around Earth" is painted. */
enum class EarthStyle {
    /** A real picture of one whole day, with that day's clouds; the date is always shown beside it. */
    REAL_DAY,
    /** The season's map without clouds, where land and sea are easy to find. */
    MAP,
}

/**
 * A real picture of the whole Earth on one day ([day], UTC): NASA's daily mosaic from the NOAA-20
 * weather satellite. [file] is `null` for the picture that comes with the app.
 */
class RealEarthPicture(val file: File?, val day: LocalDate) {
    val bundled: Boolean get() = file == null

    companion object {
        /** The picture inside the app: 2 December 2026 (tools/assets/make_earth_textures.py). */
        val BUNDLED = RealEarthPicture(null, LocalDate.of(2026, 12, 2))
    }
}

/** Names of the Earth pictures inside the app, and which one fits a date. */
object EarthPictures {
    const val SAMPLE_ASSET = "earth/earth_real_sample.webp"
    const val NIGHT_ASSET = "earth/earth_night.webp"

    /** One pixel used when a picture cannot be read: plain sea blue, and a night without lights (RGBA). */
    val PLAIN_OCEAN: ByteArray = byteArrayOf(24, 60, 110, 255.toByte())
    val NO_LIGHTS: ByteArray = byteArrayOf(0, 0, 0, 255.toByte())

    /**
     * The cloud-free map for the season of [at]: NASA's Blue Marble for January, April, July or
     * October, whichever month is nearest. Snow and green move with the seasons in these maps.
     */
    fun seasonAsset(at: Instant): String = "earth/earth_day_${seasonMonth(at.atZone(ZoneOffset.UTC).monthValue)}.webp"

    /** "01", "04", "07" or "10": the mapped month nearest to [month] (1..12). */
    fun seasonMonth(month: Int): String = when (month) {
        12, 1, 2 -> "01"
        3, 4, 5 -> "04"
        6, 7, 8 -> "07"
        else -> "10"
    }

    private val DAY_WORDS: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)

    /** "2 December 2026". */
    fun dayWords(day: LocalDate): String = DAY_WORDS.format(day)
}

/**
 * Newer real pictures of the Earth, fetched from NASA's public map service GIBS, at most one a
 * day and only when a grown-up has switched this on in the parent area (it is off by default).
 *
 * Privacy: the request is the same for every user. It names a date and a picture size and nothing
 * else: no city, no identifier, no cookie. NASA's server sees the device's internet address, as
 * any web server does. The picture is stored in the app's private files and never leaves the device.
 *
 * A download is kept only if it really is a 2048 x 1024 JPEG picture; otherwise the picture in use
 * stays. Nothing here can make the screen fail: the globe always has the bundled pictures.
 */
class EarthTodayRepository(private val context: Context, private val allowed: suspend () -> Boolean) {
    sealed interface Outcome {
        data object NotAllowed : Outcome
        data object AlreadyCurrent : Outcome
        data class Installed(val day: LocalDate) : Outcome
        data class Failed(val reason: String) : Outcome
    }

    private val dir = File(context.filesDir, "earth")
    private val lock = Mutex()
    private var lastAttempt: Instant? = null

    private val _picture = MutableStateFlow(RealEarthPicture.BUNDLED)

    /** The newest real picture on this device: a stored download if there is one, else the bundled one. */
    val picture: StateFlow<RealEarthPicture> = _picture

    /** Looks for a stored download from an earlier visit. Cheap; call once at start. */
    suspend fun load() = withContext(Dispatchers.IO) {
        stored()?.let { _picture.value = it }
    }

    /** Removes every downloaded picture (the switch was turned off, or "delete everything"). */
    suspend fun clear() = withContext(Dispatchers.IO) {
        lock.withLock {
            dir.listFiles()?.forEach { it.delete() }
            _picture.value = RealEarthPicture.BUNDLED
        }
    }

    /**
     * Fetches the newest whole-day picture if this is allowed, the stored one is older, and no
     * attempt was made in the last [RETRY_AFTER]. Safe to call every time the globe opens.
     */
    suspend fun refresh(now: Instant = Instant.now()): Outcome = withContext(Dispatchers.IO) {
        lock.withLock {
            if (!allowed()) return@withLock Outcome.NotAllowed
            val wanted = newestCompleteDay(now)
            if (!_picture.value.day.isBefore(wanted)) return@withLock Outcome.AlreadyCurrent
            lastAttempt?.let { if (Duration.between(it, now) < RETRY_AFTER) return@withLock Outcome.Failed("tried a short while ago") }
            lastAttempt = now
            val result = runCatching { download(wanted) }
            result.fold(
                onSuccess = { file ->
                    dir.listFiles()?.filter { it != file }?.forEach { it.delete() }
                    _picture.value = RealEarthPicture(file, wanted)
                    Outcome.Installed(wanted)
                },
                onFailure = { e ->
                    Log.w(TAG, "no new Earth picture: ${e.message}")
                    Outcome.Failed(e.message ?: e.javaClass.simpleName)
                },
            )
        }
    }

    private fun stored(): RealEarthPicture? =
        dir.listFiles().orEmpty()
            .mapNotNull { f -> dayOf(f.name)?.let { RealEarthPicture(f, it) } }
            .filter { it.day.isAfter(RealEarthPicture.BUNDLED.day) && isEarthPicture(it.file!!) }
            .maxByOrNull { it.day }

    private fun download(day: LocalDate): File {
        check(!meteredAndNotWanted()) { "waiting for Wi-Fi" }
        dir.mkdirs()
        val target = File(dir, fileName(day))
        val part = File(dir, target.name + ".part")
        val connection = URL(requestUrl(day)).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", "ArkSpaceTrace")
            connection.setRequestProperty("Accept", "image/jpeg")
            check(connection.responseCode == 200) { "the server answered ${connection.responseCode}" }
            check(connection.contentType.orEmpty().startsWith("image/jpeg")) { "the answer is not a picture (${connection.contentType})" }
            connection.inputStream.use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        total += n
                        check(total <= MAX_BYTES) { "the picture is larger than expected" }
                        output.write(buffer, 0, n)
                    }
                }
            }
            check(isEarthPicture(part)) { "the download is not a ${WIDTH} x ${HEIGHT} picture" }
            check(part.renameTo(target)) { "the picture could not be stored" }
            return target
        } finally {
            connection.disconnect()
            part.delete()
        }
    }

    /** True when the network is one the grown-up may be paying for by the megabyte. Unknown counts as metered. */
    private fun meteredAndNotWanted(): Boolean {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        return runCatching { manager.isActiveNetworkMetered }.getOrDefault(true)
    }

    companion object {
        private const val TAG = "ArkEarth"
        const val WIDTH = 2048
        const val HEIGHT = 1024
        private const val MAX_BYTES = 4L * 1024 * 1024
        val RETRY_AFTER: Duration = Duration.ofHours(6)

        /** NASA GIBS, the NOAA-20 satellite's true-colour picture of one day, the whole Earth in one image. */
        const val LAYER = "VIIRS_NOAA20_CorrectedReflectance_TrueColor"
        private const val SERVICE = "https://gibs.earthdata.nasa.gov/wms/epsg4326/best/wms.cgi"

        fun requestUrl(day: LocalDate): String =
            "$SERVICE?SERVICE=WMS&REQUEST=GetMap&VERSION=1.3.0&LAYERS=$LAYER&STYLES=&FORMAT=image/jpeg" +
                "&WIDTH=$WIDTH&HEIGHT=$HEIGHT&CRS=EPSG:4326&BBOX=-90,-180,90,180&TIME=$day"

        /**
         * The newest day whose picture is complete. The satellite photographs each place in its
         * early afternoon, so a UTC day is finished everywhere about a day and a half after it
         * began; a few more hours are left for NASA's processing.
         */
        fun newestCompleteDay(now: Instant): LocalDate = now.minus(Duration.ofHours(42)).atZone(ZoneOffset.UTC).toLocalDate()

        fun fileName(day: LocalDate): String = "real-$day.jpg"

        fun dayOf(fileName: String): LocalDate? =
            Regex("""real-(\d{4}-\d{2}-\d{2})\.jpg""").matchEntire(fileName)?.let { runCatching { LocalDate.parse(it.groupValues[1]) }.getOrNull() }

        /** A stored or downloaded file counts only if it decodes as a picture of exactly the size asked for. */
        fun isEarthPicture(file: File): Boolean {
            if (!file.isFile || file.length() < 50_000) return false
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            return bounds.outWidth == WIDTH && bounds.outHeight == HEIGHT
        }
    }
}
