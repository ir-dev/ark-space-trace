package ark.spacetrace.pose

/** Small angle helpers. Everything public in this module takes and returns **degrees**. */
object Angles {
    const val DEG_TO_RAD: Double = Math.PI / 180.0
    const val RAD_TO_DEG: Double = 180.0 / Math.PI

    /** Wrap an azimuth into `[0, 360)`. */
    fun normalizeAzimuth(deg: Double): Double {
        val r = deg % 360.0
        val wrapped = if (r < 0.0) r + 360.0 else r
        // -1e-17 % 360 + 360 rounds to exactly 360.0; keep the half-open interval honest.
        return if (wrapped >= 360.0) 0.0 else wrapped
    }

    /** Wrap an angle difference into `(-180, 180]`: the signed shortest way round. */
    fun wrap180(deg: Double): Double {
        val r = normalizeAzimuth(deg)
        return if (r > 180.0) r - 360.0 else r
    }

    /** Great-circle angle (degrees, 0..180) between two sky directions given as azimuth/elevation. */
    fun separationDeg(az1Deg: Double, el1Deg: Double, az2Deg: Double, el2Deg: Double): Double {
        val a = SkyDirections.toWorld(az1Deg, el1Deg)
        val b = SkyDirections.toWorld(az2Deg, el2Deg)
        return separationDeg(a, b)
    }

    /** Angle (degrees, 0..180) between two vectors; atan2 form, accurate for tiny and near-180 angles. */
    fun separationDeg(a: V3, b: V3): Double =
        Math.atan2((a cross b).norm(), a dot b) * RAD_TO_DEG
}
