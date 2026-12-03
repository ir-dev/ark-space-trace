package ark.spacetrace.sky

import ark.spacetrace.catalog.CatalogObject
import ark.spacetrace.catalog.GpRecord
import ark.spacetrace.orbit.EpochSpan
import ark.spacetrace.orbit.Geodetic
import ark.spacetrace.orbit.GpElements
import ark.spacetrace.orbit.OrbitSummary
import ark.spacetrace.orbit.Pass
import ark.spacetrace.orbit.PassSearchResult
import ark.spacetrace.pose.ScreenPoint
import ark.spacetrace.pose.ViewBasis
import ark.spacetrace.pose.ViewPort
import ark.spacetrace.pose.VirtualCamera
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.time.Instant

/**
 * The API the Sky screen is written against, called in every shape the agreed signatures allow:
 * all arguments by position, defaults left out, and the cancellation check as a trailing lambda.
 * Most of this test is its compilation; a renamed, reordered or retyped member breaks the build.
 */
class ContractTest {
    @Test
    fun `the agreed names, parameter orders, defaults and types`() {
        val objects: List<CatalogObject> = Demo.objects
        val record: GpRecord = Demo.record(Demo.ISS)
        val elements: GpElements? = GpConvert.toElements(record)
        assertNotNull(elements)

        assertEquals(listOf("NOT_ELIGIBLE", "NO_ELEMENTS", "BAD_EPOCH", "REJECTED_ELEMENTS"), SkySkipReason.entries.map { it.name })
        assertEquals(listOf("OUT_OF_BOUNDS", "PROPAGATION_FAILED"), SkyFailure.entries.map { it.name })
        assertEquals(
            listOf("BELOW_HORIZON", "POTENTIALLY_VISIBLE", "ABOVE_HORIZON_BRIGHT_SKY", "ABOVE_HORIZON_LOW", "NOT_SUNLIT", "UNKNOWN"),
            SkyVisibility.entries.map { it.name },
        )
        assertEquals(listOf("DAY", "TWILIGHT", "DARK"), SkyLight.entries.map { it.name })
        assertEquals(listOf("LEFT", "RIGHT", "UP", "DOWN", "TURN_AROUND"), TurnHint.entries.map { it.name })
        assertEquals(listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW"), CompassPoint.entries.map { it.name })

        val defaults = SkyConfig()
        assertEquals(10.0, defaults.visibleMinElevationDeg, 0.0)
        assertEquals(-6.0, defaults.darkSunElevationDeg, 0.0)
        assertEquals(0.0, defaults.horizonDeg, 0.0)
        val config = SkyConfig(15.0, -9.0, 2.0)

        val at: Instant = Demo.generatedAt
        val observer: Geodetic = Cities.LONDON
        val engine = SkyEngine(objects, config)
        val plain = SkyEngine(objects)
        assertEquals(config, engine.config)
        assertEquals(defaults, plain.config)
        val ids: Set<Long> = engine.ids
        val skipped: Map<Long, SkySkipReason> = engine.skipped
        val has: Boolean = engine.has(Demo.ISS)
        assertEquals(980, ids.size + skipped.size)
        assertEquals(true, has)

        val snapshot: SkySnapshot = engine.snapshot(at, observer)
        val some: SkySnapshot = engine.snapshot(at, observer, listOf(Demo.ISS))
        val state: SkyObjectState = SkyObjectState(
            some.objects[0].id, some.objects[0].at, some.objects[0].azimuthDeg, some.objects[0].elevationDeg, some.objects[0].rangeKm,
            some.objects[0].rangeRateKmS, some.objects[0].altitudeKm, some.objects[0].inertialSpeedKmS, some.objects[0].visibility,
            some.objects[0].sunlit, some.objects[0].span,
        )
        assertEquals(some.objects[0], state)
        val rebuilt = SkySnapshot(snapshot.at, snapshot.observer, snapshot.objects, snapshot.failed, snapshot.sunElevationDeg, snapshot.light, snapshot.moon, snapshot.stars)
        assertEquals(snapshot, rebuilt)
        val moon: MoonInSky = MoonInSky(snapshot.moon!!.azimuthDeg, snapshot.moon!!.elevationDeg, snapshot.moon!!.illuminatedFraction, snapshot.moon!!.waxing)
        assertEquals(snapshot.moon, moon)
        val star: StarInSky = StarInSky(snapshot.stars[0].name, snapshot.stars[0].vMag, snapshot.stars[0].azimuthDeg, snapshot.stars[0].elevationDeg)
        assertEquals(snapshot.stars[0], star)
        val failed: Map<Long, SkyFailure> = snapshot.failed
        assertEquals(engine.ids.size, snapshot.objects.size + failed.size)

        val track: List<TrackPoint> = engine.track(Demo.ISS, observer, at, at.plusSeconds(60))
        val track2: List<TrackPoint> = engine.track(Demo.ISS, observer, at, at.plusSeconds(60), 30.0)
        val point = TrackPoint(track[0].at, track[0].azimuthDeg, track[0].elevationDeg, track[0].sunlit)
        assertEquals(track[0], point)
        assertEquals(track.first(), track2.first())

        val passes: PassSearchResult? = engine.passes(Demo.ISS, observer, at)
        val passes2: PassSearchResult? = engine.passes(Demo.ISS, observer, at, 12.0)
        val passes3: PassSearchResult? = engine.passes(Demo.ISS, observer, at, 12.0, { false })
        val passes4: PassSearchResult? = engine.passes(Demo.ISS, observer, at) { false }
        assertNotNull(passes)
        assertNotNull(passes2)
        assertEquals(passes2, passes3)
        assertEquals(passes, passes4)

        val pt: PassTrack? = engine.passTrack(Demo.ISS, observer, at)
        val pt2: PassTrack? = engine.passTrack(Demo.ISS, observer, at, 24.0, 3.0, 10.0, { false })
        val pt3: PassTrack? = engine.passTrack(Demo.ISS, observer, at, 24.0, 3.0, 10.0) { false }
        val pt4: PassTrack? = engine.passTrack(Demo.ISS, observer, at) { false }
        assertEquals(pt, pt2)
        assertEquals(pt, pt3)
        assertEquals(pt, pt4)
        val pass: Pass = pt!!.pass
        val points: List<TrackPoint> = pt.points
        assertEquals(pt, PassTrack(pass, points).copy(inProgress = pt.inProgress))

        val span: EpochSpan? = engine.span(Demo.ISS, at)
        val summary: OrbitSummary? = engine.orbitSummary(Demo.ISS)
        val epoch: Instant? = engine.elementEpoch(Demo.ISS)
        val fraction: Double = engine.supportedFraction(at)
        assertNotNull(span)
        assertNotNull(summary)
        assertNotNull(epoch)
        assertEquals(426.0 / 429.0, fraction, 1.0e-12)

        val basis: ViewBasis = VirtualCamera.basis(0.0, 0.0)
        val view = ViewPort(1080.0, 1920.0, 60.0)
        val ground: List<ScreenPoint> = SkyChart.groundPolygon(basis, view)
        val horizon: Pair<ScreenPoint, ScreenPoint>? = SkyChart.horizonSegment(basis, view)
        val circle: List<List<ScreenPoint>> = SkyChart.elevationCircle(30.0, basis, view)
        val circle2: List<List<ScreenPoint>> = SkyChart.elevationCircle(30.0, basis, view, 2.0)
        val line: List<List<ScreenPoint>> = SkyChart.polyline(listOf(0.0 to 0.0, 1.0 to 1.0), basis, view)
        val line2: List<List<ScreenPoint>> = SkyChart.polyline(listOf(0.0 to 0.0, 1.0 to 1.0), basis, view, 10.0)
        val on: Boolean = SkyChart.onScreen(ScreenPoint(1.0, 1.0), view)
        val on2: Boolean = SkyChart.onScreen(ScreenPoint(1.0, 1.0), view, 0.0)
        val hint: EdgeHint? = SkyChart.edgeHint(90.0, 0.0, basis, view, 24.0)
        assertEquals(4, ground.size)
        assertNotNull(horizon)
        assertEquals(circle, circle2)
        assertEquals(line, line2)
        assertEquals(on, on2)
        val arrow = EdgeHint(hint!!.x, hint.y, hint.screenBearingDeg, hint.offAxisDeg, hint.turn)
        assertEquals(hint, arrow)

        val rect = Rect(1.0, 2.0, 3.0, 4.0)
        assertEquals(listOf(1.0, 2.0, 3.0, 4.0), listOf(rect.left, rect.top, rect.right, rect.bottom))
        val request = LabelRequest(5L, ScreenPoint(100.0, 100.0), 80.0, 30.0, 1)
        val request2 = LabelRequest(5L, ScreenPoint(100.0, 100.0), 80.0, 30.0, 1, 0.0)
        assertEquals(request, request2)
        val labels: List<PlacedLabel> = LabelLayout.place(listOf(request), view)
        val labels2: List<PlacedLabel> = LabelLayout.place(listOf(request), view, emptyList(), 6.0, 12)
        assertEquals(labels, labels2)
        assertEquals(PlacedLabel(5L, Rect(106.0, 85.0, 186.0, 115.0)), labels.single())
        val hits: List<Long> = HitTest.near(listOf(5L to ScreenPoint(100.0, 100.0)), ScreenPoint(101.0, 100.0), 48.0)
        assertEquals(listOf(5L), hits)
        val compass: CompassPoint = Compass.point(90.0)
        assertEquals("E", compass.short)
        assertEquals("East", compass.words)
    }
}
