package ark.spacetrace.pose

import org.junit.Assert.assertEquals
import org.junit.Test

class CompassCheckTest {

    // A mid-latitude total intensity: 48 000 nT = 48 uT.
    private val expectedNt = 48_000.0

    private fun assess(uT: Double?, accuracy: Int? = null) = CompassCheck.assess(uT, expectedNt, accuracy)

    @Test
    fun strengthThresholds() {
        assertEquals(0.15, CompassCheck.GOOD_RELATIVE_DEVIATION, 0.0)
        assertEquals(0.30, CompassCheck.QUESTIONABLE_RELATIVE_DEVIATION, 0.0)

        assertEquals(CompassQuality.GOOD, assess(48.0))
        assertEquals("+14.9 %", CompassQuality.GOOD, assess(48.0 * 1.149))
        assertEquals("-14.9 %", CompassQuality.GOOD, assess(48.0 * 0.851))
        assertEquals("+15.1 %", CompassQuality.QUESTIONABLE, assess(48.0 * 1.151))
        assertEquals("-15.1 %", CompassQuality.QUESTIONABLE, assess(48.0 * 0.849))
        assertEquals("+29.9 %", CompassQuality.QUESTIONABLE, assess(48.0 * 1.299))
        assertEquals("-29.9 %", CompassQuality.QUESTIONABLE, assess(48.0 * 0.701))
        assertEquals("+30.1 %", CompassQuality.POOR, assess(48.0 * 1.301))
        assertEquals("-30.1 %", CompassQuality.POOR, assess(48.0 * 0.699))
        assertEquals("next to a speaker magnet", CompassQuality.POOR, assess(400.0))
        assertEquals("shielded / dead sensor", CompassQuality.POOR, assess(0.0))
    }

    @Test
    fun comparisonIsRelativeToTheLocalExpectedField() {
        // 30 uT is fine near the magnetic equator (expected ~30 000 nT) but not where 60 000 nT is expected.
        assertEquals(CompassQuality.GOOD, CompassCheck.assess(30.0, 30_000.0, null))
        assertEquals(CompassQuality.POOR, CompassCheck.assess(30.0, 60_000.0, null))
        // Units: measured in micro-tesla, expected in nano-tesla. Passing nT for both must not read GOOD.
        assertEquals(CompassQuality.POOR, CompassCheck.assess(48_000.0, 48_000.0, null))
    }

    @Test
    fun unavailableWhenThereIsNothingToCompare() {
        assertEquals(CompassQuality.UNAVAILABLE, assess(null))
        assertEquals(CompassQuality.UNAVAILABLE, assess(Double.NaN))
        assertEquals(CompassQuality.UNAVAILABLE, assess(Double.POSITIVE_INFINITY))
        assertEquals(CompassQuality.UNAVAILABLE, assess(-1.0))
        assertEquals(CompassQuality.UNAVAILABLE, CompassCheck.assess(48.0, 0.0, 3))
        assertEquals(CompassQuality.UNAVAILABLE, CompassCheck.assess(48.0, Double.NaN, 3))
        assertEquals(CompassQuality.UNAVAILABLE, CompassCheck.assess(48.0, -48_000.0, 3))
        assertEquals("no contact", CompassQuality.UNAVAILABLE, assess(48.0, CompassCheck.SENSOR_STATUS_NO_CONTACT))
    }

    @Test
    fun androidAccuracyCanOnlyLowerTheResult() {
        // Perfect field strength:
        assertEquals(CompassQuality.GOOD, assess(48.0, CompassCheck.SENSOR_STATUS_ACCURACY_HIGH))
        assertEquals(CompassQuality.GOOD, assess(48.0, CompassCheck.SENSOR_STATUS_ACCURACY_MEDIUM))
        assertEquals(CompassQuality.GOOD, assess(48.0, null))
        assertEquals(CompassQuality.QUESTIONABLE, assess(48.0, CompassCheck.SENSOR_STATUS_ACCURACY_LOW))
        assertEquals(CompassQuality.POOR, assess(48.0, CompassCheck.SENSOR_STATUS_UNRELIABLE))
        assertEquals("unknown status values change nothing", CompassQuality.GOOD, assess(48.0, 99))
    }

    @Test
    fun highAndroidAccuracyIsNeverProofOfAGoodCompass() {
        // Field strength is 40 % off: interference. "HIGH" from Android must not rescue it.
        assertEquals(CompassQuality.POOR, assess(48.0 * 1.4, CompassCheck.SENSOR_STATUS_ACCURACY_HIGH))
        assertEquals(CompassQuality.QUESTIONABLE, assess(48.0 * 1.2, CompassCheck.SENSOR_STATUS_ACCURACY_HIGH))
        // The worse of the two verdicts wins in both directions.
        assertEquals(CompassQuality.POOR, assess(48.0 * 1.2, CompassCheck.SENSOR_STATUS_UNRELIABLE))
        assertEquals(CompassQuality.POOR, assess(48.0 * 1.4, CompassCheck.SENSOR_STATUS_ACCURACY_LOW))
        assertEquals(CompassQuality.QUESTIONABLE, assess(48.0 * 1.2, CompassCheck.SENSOR_STATUS_ACCURACY_LOW))
    }

    @Test
    fun statusConstantsMatchAndroid() {
        // SensorManager.SENSOR_STATUS_* as published.
        assertEquals(-1, CompassCheck.SENSOR_STATUS_NO_CONTACT)
        assertEquals(0, CompassCheck.SENSOR_STATUS_UNRELIABLE)
        assertEquals(1, CompassCheck.SENSOR_STATUS_ACCURACY_LOW)
        assertEquals(2, CompassCheck.SENSOR_STATUS_ACCURACY_MEDIUM)
        assertEquals(3, CompassCheck.SENSOR_STATUS_ACCURACY_HIGH)
    }

    @Test
    fun worksWithTheModelFieldForARealPlace() {
        // London, mid-2026: the model says about 49 uT; a phone reading 49 uT is consistent.
        val field = Wmm2025.field(51.5, -0.13, 0.0, 2026.5).first
        assertEquals(49.2, field.totalNt / 1000.0, 0.5)
        assertEquals(CompassQuality.GOOD, CompassCheck.assess(field.totalNt / 1000.0, field.totalNt, 3))
        assertEquals(CompassQuality.POOR, CompassCheck.assess(75.0, field.totalNt, 3))
    }
}
