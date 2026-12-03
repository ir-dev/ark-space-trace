package ark.spacetrace.app.data

import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules behind the Earth pictures: which map fits a date, and what the one network request may contain. */
class EarthPicturesTest {
    @Test fun theMapFollowsTheSeason() {
        assertEquals("earth/earth_day_01.webp", EarthPictures.seasonAsset(Instant.parse("2026-12-03T11:00:00Z")))
        assertEquals("earth/earth_day_01.webp", EarthPictures.seasonAsset(Instant.parse("2027-02-28T23:59:59Z")))
        assertEquals("earth/earth_day_04.webp", EarthPictures.seasonAsset(Instant.parse("2027-03-01T00:00:00Z")))
        assertEquals("earth/earth_day_07.webp", EarthPictures.seasonAsset(Instant.parse("2027-07-15T12:00:00Z")))
        assertEquals("earth/earth_day_10.webp", EarthPictures.seasonAsset(Instant.parse("2027-11-30T12:00:00Z")))
        assertEquals(setOf("01", "04", "07", "10"), (1..12).map(EarthPictures::seasonMonth).toSet())
    }

    @Test fun theRequestNamesOnlyADateAndIsTheSameForEveryone() {
        val url = EarthTodayRepository.requestUrl(LocalDate.of(2026, 12, 2))
        assertTrue(url.startsWith("https://gibs.earthdata.nasa.gov/"))
        assertTrue(url.endsWith("&TIME=2026-12-02"))
        // the whole Earth, never a box around a place
        assertTrue(url.contains("BBOX=-90,-180,90,180"))
        assertTrue(url.contains("WIDTH=2048&HEIGHT=1024"))
        for (word in listOf("lat", "lon", "city", "id=", "key", "token", "user")) assertFalse(word, url.lowercase().contains(word))
    }

    @Test fun onlyAFinishedDayIsAskedFor() {
        // At 11:00 UTC on the 3rd the 2nd is still being photographed in the far west; the 1st is complete.
        assertEquals(LocalDate.of(2026, 12, 1), EarthTodayRepository.newestCompleteDay(Instant.parse("2026-12-03T11:00:00Z")))
        assertEquals(LocalDate.of(2026, 12, 2), EarthTodayRepository.newestCompleteDay(Instant.parse("2026-12-03T18:00:00Z")))
        assertEquals(LocalDate.of(2026, 12, 31), EarthTodayRepository.newestCompleteDay(Instant.parse("2027-01-02T17:59:59Z")))
    }

    @Test fun storedFileNamesRoundTripAndStrangeNamesAreIgnored() {
        val day = LocalDate.of(2027, 1, 9)
        assertEquals(day, EarthTodayRepository.dayOf(EarthTodayRepository.fileName(day)))
        assertNull(EarthTodayRepository.dayOf("real-2027-01-09.jpg.part"))
        assertNull(EarthTodayRepository.dayOf("real-2027-13-40.jpg"))
        assertNull(EarthTodayRepository.dayOf("../real-2027-01-09.jpg"))
    }

    @Test fun theBundledPictureIsDatedAndHasNoFile() {
        assertTrue(RealEarthPicture.BUNDLED.bundled)
        assertEquals("2 December 2026", EarthPictures.dayWords(RealEarthPicture.BUNDLED.day))
    }
}
