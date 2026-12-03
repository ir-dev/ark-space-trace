package ark.spacetrace.learning.labs

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The conceptual satellite of the power lab. All values are assumptions the child can change.
 *
 * @property altitudeKm height of its circular orbit above the ground.
 * @property panelPowerW what the solar panels make whenever the satellite is in sunlight.
 * @property loadW what the satellite's equipment uses, all the time.
 * @property batteryCapacityWh how much energy the battery holds when full.
 * @property startChargeFraction how full the battery is at the start, 0..1.
 * @property betaAngleDeg the angle between the Sun's direction and the plane of the orbit.
 *   0° means the orbit passes straight behind Earth; at a large angle it never enters the shadow.
 */
data class PowerLabConfig(
    val altitudeKm: Double = 500.0,
    val panelPowerW: Double = 100.0,
    val loadW: Double = 60.0,
    val batteryCapacityWh: Double = 50.0,
    val startChargeFraction: Double = 0.8,
    val betaAngleDeg: Double = 0.0,
)

/**
 * What the battery is doing at one instant.
 *
 * [HOLDING] is an addition to the four obvious states: the panels make exactly what the load uses,
 * so a part-full battery neither charges nor discharges.
 */
enum class BatteryState { CHARGING, DISCHARGING, FULL, EMPTY, HOLDING }

/** Explanation keys for one moment of the power lab. */
enum class PowerExplanation(override val english: String) : LabExplanation {
    SUNLIGHT_CHARGING("The satellite is in sunlight. The solar arrays run everything and charge the battery too."),
    SUNLIGHT_BATTERY_FULL("The satellite is in sunlight and the battery is full. The solar arrays make more than is needed."),
    SUNLIGHT_STEADY("The satellite is in sunlight. The solar arrays make just what it uses, so the battery level stays put."),
    SUNLIGHT_BATTERY_HELPING("The satellite is in sunlight, but it uses more than the solar arrays make. The battery fills the gap."),
    SUNLIGHT_NOT_ENOUGH_POWER("The battery is empty and the solar arrays cannot run everything. Some equipment would have to switch off."),
    SHADOW_ON_BATTERY("The satellite is in Earth's shadow. The solar arrays make nothing, so the battery runs everything."),
    SHADOW_BATTERY_EMPTY("The satellite is in Earth's shadow and the battery is empty. Equipment would have to switch off until sunrise."),
    SHADOW_RESTING("The satellite is in Earth's shadow. Nothing is switched on, so the battery level stays put."),
}

/**
 * One moment of the run.
 *
 * @property minute minutes since the start.
 * @property orbitAngleDeg where the satellite is on its circle, 0..360: 0° is the middle of the
 *   sunlit side ("noon"), 180° the middle of the night side ("midnight").
 * @property generationW panel output right now: the panel power in sunlight, 0 in shadow.
 * @property loadW what the equipment asks for (the configured load).
 * @property batteryWh energy in the battery.
 * @property batteryFraction [batteryWh] as a share of the capacity, 0..1.
 * @property loadMet false when the battery is empty and the panels alone cannot supply the load.
 */
data class PowerSample(
    val minute: Double,
    val orbitAngleDeg: Double,
    val sunlit: Boolean,
    val generationW: Double,
    val loadW: Double,
    val batteryWh: Double,
    val batteryFraction: Double,
    val state: BatteryState,
    val loadMet: Boolean,
) {
    /** The key for the sentence that describes this moment. */
    val explanation: PowerExplanation
        get() = when {
            sunlit && state == BatteryState.CHARGING -> PowerExplanation.SUNLIGHT_CHARGING
            sunlit && state == BatteryState.FULL -> PowerExplanation.SUNLIGHT_BATTERY_FULL
            sunlit && state == BatteryState.DISCHARGING -> PowerExplanation.SUNLIGHT_BATTERY_HELPING
            sunlit && !loadMet -> PowerExplanation.SUNLIGHT_NOT_ENOUGH_POWER
            sunlit -> PowerExplanation.SUNLIGHT_STEADY
            state == BatteryState.DISCHARGING -> PowerExplanation.SHADOW_ON_BATTERY
            !loadMet -> PowerExplanation.SHADOW_BATTERY_EMPTY
            else -> PowerExplanation.SHADOW_RESTING
        }

    /** Default English explanation of this moment (no numbers). */
    fun explain(): String = explanation.english

    /**
     * This moment in words with its numbers, in whole watts and whole percent: where the satellite
     * is, how much power the solar arrays make, how much the satellite uses, and how full the
     * battery is. Example: "The satellite is in sunlight. The solar arrays make 100 watts. The
     * satellite uses 60 watts. The battery is 80 percent full."
     */
    fun describe(): String {
        val place = if (sunlit) "The satellite is in sunlight." else "The satellite is in Earth's shadow."
        val percent = (batteryFraction * 100.0).roundToInt()
        return "$place The solar arrays make ${watts(generationW)}. The satellite uses ${watts(loadW)}. " +
            "The battery is $percent percent full."
    }

    private fun watts(value: Double): String = value.roundToInt().let { if (it == 1) "1 watt" else "$it watts" }
}

/** Explanation keys for a whole power-lab run. */
enum class PowerOutcome(override val english: String) : LabExplanation {
    KEEPS_GOING("The solar arrays and battery keep everything running, orbit after orbit."),
    MET_SO_FAR_BUT_DRAINING("Everything ran this time, but each orbit uses more than the solar arrays make. The battery is slowly draining."),
    RAN_EMPTY_BATTERY_TOO_SMALL("The battery ran empty in Earth's shadow. A bigger battery, or using less power, would carry it through."),
    RAN_EMPTY_PANEL_TOO_SMALL("The battery ran empty. Each orbit uses more energy than the solar arrays make, so no battery could keep up."),
    RAN_EMPTY_STARTED_LOW("The battery ran empty because it started low. Once it has charged in sunlight, it can last through the shadow."),
}

/**
 * The whole run in a few numbers.
 *
 * @property periodMinutes time for one orbit.
 * @property eclipseFraction share of each orbit spent in Earth's shadow, 0..0.5.
 * @property eclipseMinutesPerOrbit [eclipseFraction] × [periodMinutes].
 * @property minBatteryFraction the lowest battery level reached at any instant of the run (not just
 *   at the sampled minutes).
 * @property minutesLoadNotMet total time during which the load could not be supplied.
 * @property orbitEnergyBalanceWh energy made minus energy used over one full orbit, ignoring the
 *   battery's limits: panel × sunlit time − load × period. Negative means the battery must drain.
 */
data class PowerSummary(
    val periodMinutes: Double,
    val eclipseFraction: Double,
    val eclipseMinutesPerOrbit: Double,
    val minBatteryFraction: Double,
    val minutesLoadNotMet: Double,
    val loadAlwaysMet: Boolean,
    val orbitEnergyBalanceWh: Double,
    val outcome: PowerOutcome,
) {
    /** Default English explanation of the run. */
    fun explain(): String = outcome.english
}

/**
 * POWER LAB. A conceptual satellite circles Earth, passing in and out of Earth's shadow. Its
 * solar panels make power only in sunlight; a battery carries it through the dark.
 *
 * **Orbit.** Circular, radius r = R + h with R = [LabConstants.EARTH_RADIUS_KM] = 6371.0 km, period
 * T = 2π·√(r³/μ) with μ = [LabConstants.EARTH_MU_KM3_S2] = 398600.4418 km³/s². The satellite moves
 * at a steady rate, starting at orbit angle 0° (the middle of the sunlit side).
 *
 * **Shadow.** Cylindrical: sunlight arrives as parallel rays, so Earth's shadow is a cylinder of
 * radius R pointing away from the Sun, with a sharp edge. With β the angle between the Sun's
 * direction and the orbit plane, the satellite at orbit angle θ is in shadow when it is on the night
 * side (cos θ < 0) and closer than R to the shadow's axis:
 *
 *     r²·(1 − cos²β·cos²θ) < R²
 *
 * so the shadow covers the angles within Δ of 180°, where cos Δ = √(1 − (R/r)²) / cos β, and the
 * eclipse fraction is Δ/π. For β = 0 that is asin(R/r)/π. There is no eclipse once
 * |β| ≥ asin(R/r) (the critical beta angle). Just touching the shadow's edge counts as sunlit.
 *
 * **Power.** Panels give a constant [PowerLabConfig.panelPowerW] in sunlight and 0 in shadow. The
 * load is constant. The battery is ideal: every watt-hour stored can be taken out again. Its energy
 * changes by (generation − load) × time and is held between 0 and the capacity. When it is empty and
 * the panels cannot supply the load, the load is "not met" and the battery stays at 0.
 *
 * The energy sums are exact: each time step is split at the instants the satellite crosses the
 * shadow's edge, so the answer does not depend on the step length. (A level within one part in a
 * billion of full or empty is set to exactly full or empty, to keep rounding out of the states.)
 */
object PowerLab {
    val altitudeRangeKm: ClosedFloatingPointRange<Double> = 100.0..40_000.0
    val panelPowerRangeW: ClosedFloatingPointRange<Double> = 0.0..10_000.0
    val loadRangeW: ClosedFloatingPointRange<Double> = 0.0..10_000.0
    val batteryCapacityRangeWh: ClosedFloatingPointRange<Double> = 1.0..100_000.0
    val chargeFractionRange: ClosedFloatingPointRange<Double> = 0.0..1.0
    val betaAngleRangeDeg: ClosedFloatingPointRange<Double> = -90.0..90.0
    val orbitsRange: ClosedFloatingPointRange<Double> = 0.1..20.0
    val stepRangeMinutes: ClosedFloatingPointRange<Double> = 0.1..60.0

    /** A run never returns more samples than this; the step is lengthened if it would. */
    const val MAX_SAMPLES: Int = 20_001

    private val DEFAULT = PowerLabConfig()

    /**
     * Ready-made satellites:
     *  - `default`: 500 km, 100 W panels, 60 W load, 50 Wh battery. About 36 of every 94 minutes
     *    are in shadow, and the battery copes.
     *  - `long-eclipse`: the height of geostationary satellites (35 786 km) with the Sun in the
     *    orbit plane, as happens around the equinoxes. Each pass through the shadow lasts about
     *    69 minutes, once a day, against about 36 minutes in the default: a higher orbit is slower,
     *    so although the shadow covers a smaller *share* of it (about 5% instead of 38%), crossing
     *    the shadow takes longer. The battery is 100 Wh so that it lasts; with the default 50 Wh
     *    it would run empty.
     *  - `small-battery`: the default with a 20 Wh battery, which runs empty in every eclipse.
     */
    val presets: Map<String, PowerLabConfig> = linkedMapOf(
        "default" to DEFAULT,
        "long-eclipse" to PowerLabConfig(altitudeKm = 35_786.0, batteryCapacityWh = 100.0),
        "small-battery" to PowerLabConfig(batteryCapacityWh = 20.0),
    )

    /** The configuration the lab will really use: every value clamped to its range; `NaN` → default. */
    fun sanitize(config: PowerLabConfig): PowerLabConfig = PowerLabConfig(
        altitudeKm = sanitize(config.altitudeKm, altitudeRangeKm, DEFAULT.altitudeKm),
        panelPowerW = sanitize(config.panelPowerW, panelPowerRangeW, DEFAULT.panelPowerW),
        loadW = sanitize(config.loadW, loadRangeW, DEFAULT.loadW),
        batteryCapacityWh = sanitize(config.batteryCapacityWh, batteryCapacityRangeWh, DEFAULT.batteryCapacityWh),
        startChargeFraction = sanitize(config.startChargeFraction, chargeFractionRange, DEFAULT.startChargeFraction),
        betaAngleDeg = sanitize(config.betaAngleDeg, betaAngleRangeDeg, DEFAULT.betaAngleDeg),
    )

    /** Period of the circular orbit at a height, minutes: T = 2π·√(r³/μ). */
    fun orbitPeriodMinutes(altitudeKm: Double): Double = periodSeconds(cleanAltitude(altitudeKm)) / 60.0

    /**
     * The beta angle (degrees) at and beyond which the orbit never enters the shadow:
     * asin(R/r). About 68° at 500 km.
     */
    fun criticalBetaAngleDeg(altitudeKm: Double): Double =
        asin(R_EARTH / (R_EARTH + cleanAltitude(altitudeKm))).toDeg()

    /**
     * Share of each orbit spent in Earth's cylindrical shadow, 0..0.5.
     * It is acos(√(1 − (R/r)²) / cos β) / π, and 0 when |β| is at or beyond the critical angle.
     * For β = 0 this equals asin(R/r)/π.
     */
    fun eclipseFraction(altitudeKm: Double, betaAngleDeg: Double = 0.0): Double =
        eclipseHalfAngleRad(cleanAltitude(altitudeKm), cleanBeta(betaAngleDeg)) / PI

    /**
     * Whether the satellite is in sunlight at [orbitAngleDeg] (0° = middle of the sunlit side,
     * 180° = the midnight point; any finite angle is accepted and folded into 0..360, `NaN` → 0°).
     */
    fun isSunlit(altitudeKm: Double, betaAngleDeg: Double, orbitAngleDeg: Double): Boolean {
        val halfDeg = eclipseHalfAngleRad(cleanAltitude(altitudeKm), cleanBeta(betaAngleDeg)).toDeg()
        return abs(normalizeDeg(orbitAngleDeg) - 180.0) >= halfDeg
    }

    /**
     * Runs the satellite for [orbits] orbits (clamped to [orbitsRange]) and reports a sample every
     * [stepMinutes] (clamped to [stepRangeMinutes], and lengthened if needed to stay within
     * [MAX_SAMPLES]). The first sample is the start; the last is exactly the end of the run.
     * Time is accelerated only on screen: the minutes here are real orbit minutes.
     */
    fun simulate(config: PowerLabConfig, orbits: Double = 3.0, stepMinutes: Double = 0.5): List<PowerSample> =
        run(config, orbits, stepMinutes).samples

    /**
     * For "move into sunlight" and "move into shadow" buttons: the index in [samples] of the start
     * of the next stretch of sunlight ([sunlit] = true) or of shadow ([sunlit] = false) after
     * [fromIndex]. If the satellite is already in that light at [fromIndex], the rest of the
     * present stretch is skipped first. Returns null when the run holds no such moment.
     */
    fun indexOfNext(samples: List<PowerSample>, fromIndex: Int, sunlit: Boolean): Int? {
        if (samples.isEmpty()) return null
        var i = fromIndex.coerceIn(0, samples.lastIndex)
        while (i <= samples.lastIndex && samples[i].sunlit == sunlit) i++
        while (i <= samples.lastIndex && samples[i].sunlit != sunlit) i++
        return if (i <= samples.lastIndex) i else null
    }

    /** The same run as [simulate], summed up in a few numbers and one explanation key. */
    fun summary(config: PowerLabConfig, orbits: Double = 3.0, stepMinutes: Double = 0.5): PowerSummary {
        val c = sanitize(config)
        val run = run(config, orbits, stepMinutes)
        val periodS = periodSeconds(c.altitudeKm)
        val fraction = eclipseHalfAngleRad(c.altitudeKm, c.betaAngleDeg) / PI
        val eclipseS = fraction * periodS
        val balanceWh = (c.panelPowerW * (periodS - eclipseS) - c.loadW * periodS) / 3600.0
        val drains = balanceWh < 0.0
        // Energy the battery must supply in one eclipse (the panels make nothing there).
        val eclipseNeedWh = c.loadW * eclipseS / 3600.0
        val alwaysMet = run.unmetSeconds <= 0.0
        val outcome = when {
            alwaysMet && drains -> PowerOutcome.MET_SO_FAR_BUT_DRAINING
            alwaysMet -> PowerOutcome.KEEPS_GOING
            drains -> PowerOutcome.RAN_EMPTY_PANEL_TOO_SMALL
            eclipseNeedWh > c.batteryCapacityWh -> PowerOutcome.RAN_EMPTY_BATTERY_TOO_SMALL
            else -> PowerOutcome.RAN_EMPTY_STARTED_LOW
        }
        return PowerSummary(
            periodMinutes = periodS / 60.0,
            eclipseFraction = fraction,
            eclipseMinutesPerOrbit = eclipseS / 60.0,
            minBatteryFraction = run.minBatteryWh / c.batteryCapacityWh,
            minutesLoadNotMet = run.unmetSeconds / 60.0,
            loadAlwaysMet = alwaysMet,
            orbitEnergyBalanceWh = balanceWh,
            outcome = outcome,
        )
    }

    /** What the model leaves out. Each line is safe to show beside the lab. */
    val limits: List<String> = listOf(
        "This is a conceptual satellite, not a real one. Its solar arrays, battery and equipment are made-up round numbers.",
        "Earth's shadow is drawn as a simple tube with a sharp edge. The real shadow narrows slightly with distance.",
        "There is no half-shadow. A real satellite dims gradually as it crosses the shadow's edge.",
        "The solar arrays give the same power all the time they are in sunlight.",
        "Real solar arrays change with how they point, how hot they are and how old they are.",
        "The battery is perfect here. A real battery loses some energy as heat and wears out.",
        "The equipment uses the same power all the time. Real satellites switch things on and off.",
        "Time is speeded up on screen. One real orbit at 500 km takes about 94 minutes.",
        "The Sun's direction stays fixed during a run. Over real weeks it slowly changes.",
        "Not all spacecraft use solar power. Some deep-space probes carry a nuclear power source instead.",
    )

    // ---- internals ------------------------------------------------------------------------

    private fun cleanAltitude(altitudeKm: Double) = sanitize(altitudeKm, altitudeRangeKm, DEFAULT.altitudeKm)
    private fun cleanBeta(betaDeg: Double) = sanitize(betaDeg, betaAngleRangeDeg, DEFAULT.betaAngleDeg)

    private fun periodSeconds(altitudeKm: Double): Double {
        val r = R_EARTH + altitudeKm
        return 2.0 * PI * sqrt(r * r * r / MU_EARTH)
    }

    /** Half-width Δ of the shadow arc around the midnight point, radians, 0..π/2. Inputs are clean. */
    private fun eclipseHalfAngleRad(altitudeKm: Double, betaDeg: Double): Double {
        val r = R_EARTH + altitudeKm
        // √(1 − (R/r)²) written as √(h·(2R + h))/r so it keeps its digits for a low orbit.
        val k = sqrt(altitudeKm * (2.0 * R_EARTH + altitudeKm)) / r
        val cosBeta = if (abs(betaDeg) >= 90.0) 0.0 else cos(betaDeg.toRad())
        if (cosBeta <= k) return 0.0
        return acos((k / cosBeta).coerceIn(0.0, 1.0))
    }

    /**
     * A level within one part in a billion of full or of empty is set to exactly full or empty, so
     * that "FULL" and "EMPTY" do not flicker with rounding when many small steps are added up.
     */
    private fun snap(batteryWh: Double, capacityWh: Double): Double = when {
        capacityWh - batteryWh <= SNAP_FRACTION * capacityWh -> capacityWh
        batteryWh <= SNAP_FRACTION * capacityWh -> 0.0
        else -> batteryWh
    }

    private const val SNAP_FRACTION = 1e-9

    private class Run(val samples: List<PowerSample>, val minBatteryWh: Double, val unmetSeconds: Double)

    private fun run(config: PowerLabConfig, orbits: Double, stepMinutes: Double): Run {
        val c = sanitize(config)
        val laps = sanitize(orbits, orbitsRange, 3.0)
        val periodS = periodSeconds(c.altitudeKm)
        val totalS = laps * periodS
        val stepS = max(sanitize(stepMinutes, stepRangeMinutes, 0.5) * 60.0, totalS / (MAX_SAMPLES - 1))
        val fraction = eclipseHalfAngleRad(c.altitudeKm, c.betaAngleDeg) / PI
        val shadowIn = periodS * (0.5 - fraction / 2.0)    // seconds into each orbit
        val shadowOut = periodS * (0.5 + fraction / 2.0)
        val capacity = c.batteryCapacityWh

        // Number of whole steps that fit, then one last (possibly shorter) step to the exact end.
        val wholeSteps = floor(totalS / stepS * (1.0 + 1e-12)).toInt()
        val needsTail = totalS - wholeSteps * stepS > totalS * 1e-12
        val steps = wholeSteps + if (needsTail) 1 else 0

        var battery = snap((c.startChargeFraction * capacity).coerceIn(0.0, capacity), capacity)
        var minBattery = battery
        var unmet = 0.0
        val samples = ArrayList<PowerSample>(steps + 1)
        samples += sampleAt(c, 0.0, periodS, battery)

        var t0 = 0.0
        for (k in 1..steps) {
            val t1 = if (k == steps) totalS else min(k * stepS, totalS)
            // Split [t0, t1] where the satellite crosses the shadow's edge.
            val cuts = ArrayList<Double>(4)
            cuts += t0
            if (fraction > 0.0) {
                val firstLap = floor(t0 / periodS).toInt()
                val lastLap = ceil(t1 / periodS).toInt()
                for (lap in firstLap..lastLap) {
                    val enter = lap * periodS + shadowIn
                    val leave = lap * periodS + shadowOut
                    if (enter > t0 && enter < t1) cuts += enter
                    if (leave > t0 && leave < t1) cuts += leave
                }
            }
            cuts += t1
            for (i in 0 until cuts.size - 1) {
                val a = cuts[i]
                val b = cuts[i + 1]
                val dt = b - a
                if (dt <= 0.0) continue
                val phase = ((a + b) / 2.0 / periodS).let { it - floor(it) }      // 0..1 round the orbit
                val inShadow = fraction > 0.0 && abs(phase - 0.5) < fraction / 2.0
                val netW = (if (inShadow) 0.0 else c.panelPowerW) - c.loadW
                if (netW < 0.0) {
                    val secondsToEmpty = battery * 3600.0 / -netW
                    if (dt > secondsToEmpty) unmet += dt - secondsToEmpty
                }
                battery = snap((battery + netW * dt / 3600.0).coerceIn(0.0, capacity), capacity)
                minBattery = min(minBattery, battery)
            }
            samples += sampleAt(c, t1, periodS, battery)
            t0 = t1
        }
        return Run(samples, minBattery, unmet)
    }

    private fun sampleAt(c: PowerLabConfig, seconds: Double, periodS: Double, batteryWh: Double): PowerSample {
        val phase = (seconds / periodS).let { it - floor(it) }
        val angle = normalizeDeg(phase * 360.0)
        val halfDeg = eclipseHalfAngleRad(c.altitudeKm, c.betaAngleDeg).toDeg()
        val sunlit = abs(angle - 180.0) >= halfDeg
        val generation = if (sunlit) c.panelPowerW else 0.0
        val net = generation - c.loadW
        val capacity = c.batteryCapacityWh
        val state = when {
            net > 0.0 -> if (batteryWh >= capacity) BatteryState.FULL else BatteryState.CHARGING
            net < 0.0 -> if (batteryWh <= 0.0) BatteryState.EMPTY else BatteryState.DISCHARGING
            batteryWh >= capacity -> BatteryState.FULL
            batteryWh <= 0.0 -> BatteryState.EMPTY
            else -> BatteryState.HOLDING
        }
        return PowerSample(
            minute = seconds / 60.0,
            orbitAngleDeg = angle,
            sunlit = sunlit,
            generationW = generation,
            loadW = c.loadW,
            batteryWh = batteryWh,
            batteryFraction = batteryWh / capacity,
            state = state,
            loadMet = !(net < 0.0 && batteryWh <= 0.0),
        )
    }
}
