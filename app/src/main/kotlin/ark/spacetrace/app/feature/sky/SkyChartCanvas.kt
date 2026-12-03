package ark.spacetrace.app.feature.sky

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ark.spacetrace.app.ui.theme.SpacePalette
import ark.spacetrace.catalog.CatalogObject
import ark.spacetrace.catalog.ObjectType
import ark.spacetrace.pose.Alignment
import ark.spacetrace.pose.DisplayRotation
import ark.spacetrace.pose.ScreenPoint
import ark.spacetrace.pose.SkyProjector
import ark.spacetrace.pose.ViewBasis
import ark.spacetrace.pose.ViewPort
import ark.spacetrace.pose.VirtualCamera
import ark.spacetrace.sky.HitTest
import ark.spacetrace.sky.LabelLayout
import ark.spacetrace.sky.LabelRequest
import ark.spacetrace.sky.PassTrack
import ark.spacetrace.sky.SkyChart
import ark.spacetrace.sky.SkyLight
import ark.spacetrace.sky.SkyObjectState
import ark.spacetrace.sky.SkyVisibility
import ark.spacetrace.sky.TurnHint
import java.time.ZoneId

/** Where the chart looks. Decided at draw time, so sensor samples only redraw. */
sealed interface SkyViewSource {
    /** Follows the phone (true north, manual alignment and display rotation applied). */
    class Phone(val pose: SkyPoseState, val declinationDeg: Double, val alignment: Alignment, val rotation: DisplayRotation) : SkyViewSource
    /** Moved by touch and buttons; level horizon. */
    data class Touch(val azimuthDeg: Double, val elevationDeg: Double) : SkyViewSource
}

/** What the chart should show besides the sky itself. */
data class SkyChartOptions(
    val camera: Boolean,
    val types: Set<String>,
    val favouritesOnly: Boolean,
    val favourites: Set<Long>,
    val labels: Boolean,
    val moreDetail: Boolean,
    val selectedId: Long?,
    val track: PassTrack?,
    val zone: ZoneId,
    val reticle: Boolean,
    /** Highlights the Moon (key [MOON_KEY]) or a star (by name) while lining up. */
    val highlightMoon: Boolean = false,
    val highlightStar: String? = null,
    /** Heights [px] of the controls drawn over the top and bottom of the chart: names stay out from under them. */
    val labelKeepOutTopPx: Int = 0,
    val labelKeepOutBottomPx: Int = 0,
    /** The observing city is south of the equator: the Moon's lit side is drawn mirrored. */
    val southern: Boolean = false,
)

/**
 * What the last frame drew, for things that happen outside drawing: tap selection, the "you found
 * it" moment, the spoken summary and lining up. A plain holder, not Compose state: it is written in
 * the draw phase and read by input handlers and slow polling effects on the same (main) thread.
 */
class SkyChartProbe {
    var basis: ViewBasis? = null
    var viewPort: ViewPort? = null
    val positions = ArrayList<Pair<Long, ScreenPoint>>()
    var selectedOnScreen = false
    var selectedOffAxisDeg: Double? = null
    var turn: TurnHint? = null
    var waitingForSensor = false
}

const val MOON_KEY = -1L

@Composable
fun SkyChartCanvas(
    frame: SkyFrame?,
    objects: Map<Long, CatalogObject>,
    source: SkyViewSource,
    hfovDeg: Double,
    options: SkyChartOptions,
    palette: SpacePalette,
    probe: SkyChartProbe,
    description: String,
    onTap: (List<Long>) -> Unit,
    onPan: ((dxPx: Float, dyPx: Float, degPerPx: Double) -> Unit)?,
    onZoom: ((factor: Float) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val tap by rememberUpdatedState(onTap)
    val pan by rememberUpdatedState(onPan)
    val zoomBy by rememberUpdatedState(onZoom)
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val density = LocalDensity.current
    val labelCache = remember(density) { HashMap<String, TextLayoutResult>() }
    val tapRadiusPx = with(density) { 30.dp.toPx() }.toDouble()
    val styles = remember(density) {
        ChartText(
            label = TextStyle(color = Color(0xFFFFF4E0), fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
            cardinal = TextStyle(color = Color(0xFFFFF4E0), fontSize = 22.sp, fontWeight = FontWeight.ExtraBold),
            small = TextStyle(color = Color(0xFFE6DCC8), fontSize = 13.sp),
            hint = TextStyle(color = Color(0xFF1A1400), fontSize = 17.sp, fontWeight = FontWeight.Bold),
        )
    }

    var gestures = Modifier.pointerInput(Unit) {
        detectTapGestures { pos ->
            tap(HitTest.near(probe.positions.toList(), ScreenPoint(pos.x.toDouble(), pos.y.toDouble()), tapRadiusPx))
        }
    }
    if (onPan != null || onZoom != null) {
        gestures = gestures.pointerInput(onPan != null, onZoom != null) {
            detectTransformGestures { _, delta, zoom, _ ->
                val vp = probe.viewPort
                if (vp != null && (delta.x != 0f || delta.y != 0f)) pan?.invoke(delta.x, delta.y, 1.0 / vp.focalLengthPx * 57.29577951308232)
                if (zoom != 1f) zoomBy?.invoke(zoom)
            }
        }
    }

    Canvas(modifier.then(gestures).semantics { contentDescription = description }) {
        val d = ChartDraw(this, measurer, labelCache, styles, palette, options, objects, probe)
        d.draw(frame, source, hfovDeg)
    }
}

private data class ChartText(val label: TextStyle, val cardinal: TextStyle, val small: TextStyle, val hint: TextStyle)

/** One frame of drawing. Kept in a class so the steps read in order. */
private class ChartDraw(
    val s: DrawScope,
    val measurer: TextMeasurer,
    val cache: HashMap<String, TextLayoutResult>,
    val text: ChartText,
    val p: SpacePalette,
    val o: SkyChartOptions,
    val objects: Map<Long, CatalogObject>,
    val probe: SkyChartProbe,
) {
    private val dp = s.density
    private fun px(v: Float) = v * dp

    /** How high the Sun is for the sky being drawn; a dark sky until the first one is worked out. */
    private var sunDeg = SkyColours.UNKNOWN_SUN_DEG
    private fun themed(c: Color): Color = if (p.isNight) SkyColours.dimmed(c) else c

    fun draw(frame: SkyFrame?, source: SkyViewSource, hfovDeg: Double) {
        probe.positions.clear()
        probe.selectedOnScreen = false
        probe.selectedOffAxisDeg = null
        probe.turn = null
        val basis: ViewBasis? = when (source) {
            is SkyViewSource.Phone -> source.pose.basis(source.declinationDeg, source.alignment, source.rotation)
            is SkyViewSource.Touch -> VirtualCamera.basis(source.azimuthDeg, source.elevationDeg, 0.0)
        }
        val vp = ViewPort(s.size.width.toDouble(), s.size.height.toDouble(), hfovDeg)
        probe.viewPort = vp
        probe.basis = basis
        probe.waitingForSensor = basis == null
        sunDeg = frame?.sunElevationDeg ?: SkyColours.UNKNOWN_SUN_DEG
        background(basis, vp)
        if (basis == null || !vp.isValid) return
        ground(basis, vp)
        grid(basis, vp)
        cardinals(basis, vp)
        val labels = ArrayList<LabelRequest>()
        val labelText = HashMap<Long, String>()
        if (frame != null) {
            stars(frame, basis, vp, labels, labelText)
            moon(frame, basis, vp, labels, labelText)
            track(basis, vp, labels, labelText)
            satellites(frame, basis, vp, labels, labelText)
        }
        placeLabels(labels, labelText, vp)
        if (frame != null) edgeArrow(frame, basis, vp, source is SkyViewSource.Phone)
        if (o.reticle) reticle(vp)
    }

    // ------------------------------------------------------------------------------ background

    private fun background(basis: ViewBasis?, vp: ViewPort) {
        if (o.camera) {
            // A light veil keeps markers readable on a bright camera picture; the picture stays visible.
            s.drawRect(Color.Black.copy(alpha = 0.18f))
            return
        }
        // The colours follow the Sun's real height and the height above the horizon of each part
        // of the picture: darkest straight up, lightest in the thick air low down.
        val brush = if (basis != null && vp.isValid) alongUp(basis, vp) { el -> themed(SkyColours.at(sunDeg, el)) }
        else Brush.verticalGradient(listOf(themed(SkyColours.zenith(sunDeg)), themed(SkyColours.horizon(sunDeg))))
        s.drawRect(brush)
    }

    /**
     * A gradient that runs across the screen in the direction in which the sky gets higher, with
     * the colour that [colourAt] gives for the elevation [deg] of each step. It follows the phone
     * when it is tilted or rolled, and is exact along the line through the middle of the screen.
     */
    private fun alongUp(basis: ViewBasis, vp: ViewPort, colourAt: (Double) -> Color): Brush {
        var gx = basis.right.z
        var gy = -basis.up.z
        val len = kotlin.math.sqrt(gx * gx + gy * gy)
        if (len < 1e-6) { gx = 0.0; gy = -1.0 } else { gx /= len; gy /= len }
        val reach = kotlin.math.abs(gx) * vp.widthPx / 2 + kotlin.math.abs(gy) * vp.heightPx / 2
        val f = vp.focalLengthPx
        val colours = ArrayList<Color>(GRADIENT_STEPS + 1)
        for (i in 0..GRADIENT_STEPS) {
            val t = -reach + 2 * reach * i / GRADIENT_STEPS
            // The direction seen at this step: forward, plus t pixels along the "higher" direction.
            val z = f * basis.forward.z + t * (gx * basis.right.z - gy * basis.up.z)
            val n = kotlin.math.sqrt(f * f + t * t)
            colours += colourAt(Math.toDegrees(kotlin.math.asin((z / n).coerceIn(-1.0, 1.0))))
        }
        val cx = vp.widthPx / 2
        val cy = vp.heightPx / 2
        return Brush.linearGradient(
            colours,
            start = Offset((cx - gx * reach).toFloat(), (cy - gy * reach).toFloat()),
            end = Offset((cx + gx * reach).toFloat(), (cy + gy * reach).toFloat()),
        )
    }

    private fun ground(basis: ViewBasis, vp: ViewPort) {
        val poly = SkyChart.groundPolygon(basis, vp)
        if (poly.size >= 3) {
            val path = Path().apply {
                moveTo(poly[0].x.toFloat(), poly[0].y.toFloat())
                for (i in 1 until poly.size) lineTo(poly[i].x.toFloat(), poly[i].y.toFloat())
                close()
            }
            if (o.camera) s.drawPath(path, p.ground.copy(alpha = 0.45f))
            else {
                // Plain ground, a little lighter beside the horizon. It is a flat stand-in: the app
                // does not know the hills, trees or buildings around the observer, and draws none.
                val near = themed(SkyColours.groundNear(sunDeg))
                val far = themed(SkyColours.groundFar(sunDeg))
                s.drawPath(path, alongUp(basis, vp) { el -> lerp(near, far, (-el / GROUND_FADE_DEG).coerceIn(0.0, 1.0).toFloat()) })
            }
        }
        SkyChart.horizonSegment(basis, vp)?.let { (a, b) ->
            s.drawLine(p.accent2, Offset(a.x.toFloat(), a.y.toFloat()), Offset(b.x.toFloat(), b.y.toFloat()), strokeWidth = px(2.5f))
        }
    }

    private fun grid(basis: ViewBasis, vp: ViewPort) {
        val dash = PathEffect.dashPathEffect(floatArrayOf(px(6f), px(8f)))
        for (el in doubleArrayOf(30.0, 60.0)) {
            for (seg in SkyChart.elevationCircle(el, basis, vp)) polyline(seg, p.textMuted.copy(alpha = 0.35f), px(1.5f), dash)
            if (o.moreDetail) {
                SkyProjector.project(basis.forwardAzimuth(), el, basis, vp)?.let { pt ->
                    smallText("${el.toInt()}° up", pt.x.toFloat() + px(6f), pt.y.toFloat() - px(18f))
                }
            }
        }
        SkyProjector.project(0.0, 90.0, basis, vp)?.let { z ->
            val c = Offset(z.x.toFloat(), z.y.toFloat())
            s.drawCircle(p.textMuted.copy(alpha = 0.7f), px(5f), c, style = Stroke(px(2f)))
            smallText("Straight up", c.x + px(10f), c.y - px(8f))
        }
    }

    private fun cardinals(basis: ViewBasis, vp: ViewPort) {
        for (i in 0 until 8) {
            val az = i * 45.0
            val pt = SkyProjector.project(az, 1.5, basis, vp) ?: continue
            if (!SkyChart.onScreen(pt, vp, px(40f).toDouble())) continue
            val major = i % 2 == 0
            val name = ark.spacetrace.sky.Compass.point(az)
            val layout = measure(if (major) name.short else name.short, if (major) text.cardinal else text.label)
            val x = pt.x.toFloat() - layout.size.width / 2f
            val y = pt.y.toFloat() - layout.size.height - px(4f)
            backdrop(x, y, layout.size.width.toFloat(), layout.size.height.toFloat())
            s.drawText(layout, topLeft = Offset(x, y))
            if (major) {
                val word = measure(name.words, text.small)
                s.drawText(word, topLeft = Offset(pt.x.toFloat() - word.size.width / 2f, pt.y.toFloat() + px(6f)))
            }
        }
    }

    // --------------------------------------------------------------------------- sky contents

    private fun stars(frame: SkyFrame, basis: ViewBasis, vp: ViewPort, labels: MutableList<LabelRequest>, names: MutableMap<Long, String>) {
        frame.stars.forEachIndexed { i, star ->
            if (star.elevationDeg <= 0.0) return@forEachIndexed
            val pt = SkyProjector.project(star.azimuthDeg, star.elevationDeg, basis, vp) ?: return@forEachIndexed
            if (!SkyChart.onScreen(pt, vp)) return@forEachIndexed
            val r = px((3.4f - 0.55f * star.vMag.toFloat()).coerceIn(1.3f, 3.6f))
            val highlighted = o.highlightStar == star.name
            val c = Offset(pt.x.toFloat(), pt.y.toFloat())
            // Stars fade as the sky gets bright, as real ones do; one being lined up stays clear.
            val strength = if (o.camera || highlighted) 1f else SkyColours.starStrength(sunDeg)
            if (star.vMag < 1.5) {
                // The brightest stars get a soft glow, and the very brightest a small sparkle.
                s.drawCircle(STAR.copy(alpha = 0.10f * strength), r * 3.0f, c)
                s.drawCircle(STAR.copy(alpha = 0.18f * strength), r * 1.9f, c)
            }
            if (star.vMag < 0.3) {
                val arm = r * 3.4f
                val glint = STAR.copy(alpha = 0.55f * strength)
                s.drawLine(glint, Offset(c.x - arm, c.y), Offset(c.x + arm, c.y), px(1f), StrokeCap.Round)
                s.drawLine(glint, Offset(c.x, c.y - arm), Offset(c.x, c.y + arm), px(1f), StrokeCap.Round)
            }
            s.drawCircle(STAR.copy(alpha = strength.coerceAtLeast(0.45f)), r, c)
            if (highlighted) s.drawCircle(p.accent, px(14f), Offset(pt.x.toFloat(), pt.y.toFloat()), style = Stroke(px(3f)))
            if ((o.labels && star.vMag < 0.9) || highlighted) {
                val key = STAR_KEY_BASE - i
                names[key] = star.name
                labels += request(key, pt, star.name, text.small, if (highlighted) 95 else 5, r.toDouble())
            }
        }
    }

    private fun moon(frame: SkyFrame, basis: ViewBasis, vp: ViewPort, labels: MutableList<LabelRequest>, names: MutableMap<Long, String>) {
        val m = frame.moon ?: return
        if (m.elevationDeg <= -0.5) return
        val pt = SkyProjector.project(m.azimuthDeg, m.elevationDeg, basis, vp) ?: return
        if (!SkyChart.onScreen(pt, vp, px(20f).toDouble())) return
        val c = Offset(pt.x.toFloat(), pt.y.toFloat())
        val r = px(14f) // enlarged; the real Moon is about half a degree across
        val lit = m.illuminatedFraction.coerceIn(0.0, 1.0).toFloat()
        if (!o.camera && sunDeg < 0.0) {
            // Moonlight: a soft glow that grows with the lit part.
            s.drawCircle(MOON_LIT.copy(alpha = 0.05f + 0.07f * lit), r * 2.3f, c)
            s.drawCircle(MOON_LIT.copy(alpha = 0.07f + 0.10f * lit), r * 1.55f, c)
        }
        // The whole disc, dim, then today's lit part on top: the real phase for this day.
        s.drawCircle(MOON_DARK, r, c)
        val shape = MoonShape.of(m.illuminatedFraction, m.waxing, o.southern)
        val half = r * kotlin.math.abs(shape.terminator)
        val litPath = Path().apply {
            moveTo(c.x, c.y - r)
            arcTo(androidx.compose.ui.geometry.Rect(c.x - r, c.y - r, c.x + r, c.y + r), -90f, 180f, false)
            if (half < 0.5f) lineTo(c.x, c.y - r)
            else arcTo(androidx.compose.ui.geometry.Rect(c.x - half, c.y - r, c.x + half, c.y + r), 90f, if (shape.terminator > 0) -180f else 180f, false)
            close()
        }
        s.scale(if (shape.litOnRight) 1f else -1f, 1f, c) { drawPath(litPath, MOON_LIT) }
        s.drawCircle(Color(0xFF6E6A5E), r, c, style = Stroke(px(1.5f)))
        if (o.highlightMoon) s.drawCircle(p.accent, r + px(8f), c, style = Stroke(px(3f)))
        names[MOON_KEY] = "Moon"
        labels += request(MOON_KEY, pt, "Moon", text.label, if (o.highlightMoon) 95 else 60, r.toDouble())
    }

    private fun track(basis: ViewBasis, vp: ViewPort, labels: MutableList<LabelRequest>, names: MutableMap<Long, String>) {
        val t = o.track ?: return
        if (t.points.size < 2) return
        val segs = SkyChart.polyline(t.points.map { it.azimuthDeg to it.elevationDeg }, basis, vp)
        val dash = PathEffect.dashPathEffect(floatArrayOf(px(10f), px(7f)))
        for (seg in segs) {
            polyline(seg, Color.Black.copy(alpha = 0.45f), px(6f), null)
            polyline(seg, p.accent, px(3f), dash)
        }
        // A small dot every minute shows how fast it moves.
        t.points.forEachIndexed { i, tp ->
            if (i % 6 != 0) return@forEachIndexed
            val pt = SkyProjector.project(tp.azimuthDeg, tp.elevationDeg, basis, vp) ?: return@forEachIndexed
            s.drawCircle(p.accent, px(2.5f), Offset(pt.x.toFloat(), pt.y.toFloat()))
        }
        val marks = listOfNotNull(
            t.pass.rise?.let { Triple(TRACK_KEY_RISE, it, "Comes up ${SkyTimeText.time(it.at, o.zone)}") },
            Triple(TRACK_KEY_TOP, t.pass.culmination, "Highest ${SkyTimeText.time(t.pass.culmination.at, o.zone)}"),
            t.pass.set?.let { Triple(TRACK_KEY_SET, it, "Goes down ${SkyTimeText.time(it.at, o.zone)}") },
        )
        for ((key, point, words) in marks) {
            val pt = SkyProjector.project(point.azimuthDeg, point.elevationDeg, basis, vp) ?: continue
            if (!SkyChart.onScreen(pt, vp)) continue
            s.drawCircle(p.accent, px(5f), Offset(pt.x.toFloat(), pt.y.toFloat()))
            names[key] = words
            labels += request(key, pt, words, text.small, 40, px(5f).toDouble())
        }
    }

    private fun satellites(frame: SkyFrame, basis: ViewBasis, vp: ViewPort, labels: MutableList<LabelRequest>, names: MutableMap<Long, String>) {
        val r = px(7f)
        for (st in frame.above) {
            val obj = objects[st.id] ?: continue
            val selected = st.id == o.selectedId
            val fav = st.id in o.favourites
            if (!selected) {
                if (SkyWords.filterKey(obj.type) !in o.types) continue
                if (o.favouritesOnly && !fav) continue
            }
            val pt = SkyProjector.project(st.azimuthDeg, st.elevationDeg, basis, vp) ?: continue
            if (!SkyChart.onScreen(pt, vp, r.toDouble())) continue
            probe.positions += st.id to pt
            val c = Offset(pt.x.toFloat(), pt.y.toFloat())
            if (st.visibility == SkyVisibility.POTENTIALLY_VISIBLE) {
                // In sunlight under a dark sky: it glows, with a ring so the sign is not colour alone.
                s.drawCircle(p.accent.copy(alpha = 0.14f), r * 2.8f, c)
                s.drawCircle(p.accent.copy(alpha = 0.22f), r * 1.9f, c)
                s.drawCircle(p.accent.copy(alpha = 0.9f), r * 1.9f, c, style = Stroke(px(2f)))
            }
            marker(obj.type, c, r, typeColour(obj.type), filled = st.sunlit == true)
            if (selected) {
                probe.selectedOnScreen = true
                s.drawCircle(Color.Black.copy(alpha = 0.5f), r * 2.8f, c, style = Stroke(px(6f)))
                s.drawCircle(p.text, r * 2.8f, c, style = Stroke(px(3f)))
            }
            val priority = when {
                selected -> 100
                fav -> 80
                "stations" in obj.groups || st.id == SkyWords.ISS_ID -> 70
                st.visibility == SkyVisibility.POTENTIALLY_VISIBLE -> 50
                "visual" in obj.groups -> 20
                else -> 0
            }
            if (selected || (o.labels && priority > 0)) {
                val name = shortName(obj)
                names[st.id] = name
                labels += request(st.id, pt, name, text.label, priority, (r * 2f).toDouble())
            }
        }
        frame.selected?.let { probe.selectedOffAxisDeg = SkyProjector.offAxis(it.azimuthDeg, it.elevationDeg, basis).angleDeg.takeIf { _ -> it.elevationDeg > 0 } }
    }

    private fun edgeArrow(frame: SkyFrame, basis: ViewBasis, vp: ViewPort, phone: Boolean) {
        val sel = frame.selected ?: return
        if (sel.elevationDeg <= 0.0 || probe.selectedOnScreen) return
        val hint = SkyChart.edgeHint(sel.azimuthDeg, sel.elevationDeg, basis, vp, px(56f).toDouble()) ?: return
        probe.turn = hint.turn
        val c = Offset(hint.x.toFloat(), hint.y.toFloat())
        val size = px(22f)
        s.rotate(hint.screenBearingDeg.toFloat(), c) {
            val arrow = Path().apply {
                moveTo(c.x, c.y - size)
                lineTo(c.x + size * 0.8f, c.y + size * 0.6f)
                lineTo(c.x, c.y + size * 0.2f)
                lineTo(c.x - size * 0.8f, c.y + size * 0.6f)
                close()
            }
            drawPath(arrow, Color.Black.copy(alpha = 0.5f), style = Stroke(px(6f)))
            drawPath(arrow, p.accent)
        }
        val words = if (phone) when (hint.turn) {
            TurnHint.LEFT -> "Turn left"
            TurnHint.RIGHT -> "Turn right"
            TurnHint.UP -> "Look up"
            TurnHint.DOWN -> "Look lower"
            TurnHint.TURN_AROUND -> "Turn around"
        } else "This way"
        val layout = measure(words, text.hint)
        val w = layout.size.width.toFloat()
        val h = layout.size.height.toFloat()
        // Put the words on the inner side of the arrow, inside the screen.
        val dirX = (s.size.width / 2f - c.x).let { if (it == 0f) 0f else it / kotlin.math.abs(it) }
        val dirY = (s.size.height / 2f - c.y).let { if (it == 0f) 0f else it / kotlin.math.abs(it) }
        val x = (c.x + dirX * (size + px(8f)) - if (dirX < 0) w else if (dirX == 0f) w / 2 else 0f).coerceIn(px(4f), s.size.width - w - px(4f))
        val y = (c.y + dirY * (size + px(8f)) - if (dirY < 0) h else if (dirY == 0f) h / 2 else 0f).coerceIn(px(4f), s.size.height - h - px(4f))
        s.drawRoundRect(p.accent, Offset(x - px(8f), y - px(3f)), Size(w + px(16f), h + px(6f)), CornerRadius(px(10f)))
        s.drawText(layout, topLeft = Offset(x, y))
    }

    private fun reticle(vp: ViewPort) {
        val c = Offset((vp.widthPx / 2).toFloat(), (vp.heightPx / 2).toFloat())
        val found = (probe.selectedOffAxisDeg ?: 99.0) <= FOUND_DEG
        val col = if (found) p.good else p.text.copy(alpha = 0.85f)
        val r = px(30f)
        s.drawCircle(Color.Black.copy(alpha = 0.45f), r, c, style = Stroke(px(6f)))
        s.drawCircle(col, r, c, style = Stroke(px(3f)))
        for (k in 0 until 4) {
            val a = Math.toRadians(k * 90.0)
            val dx = kotlin.math.sin(a).toFloat()
            val dy = -kotlin.math.cos(a).toFloat()
            s.drawLine(col, Offset(c.x + dx * r * 0.55f, c.y + dy * r * 0.55f), Offset(c.x + dx * r * 0.85f, c.y + dy * r * 0.85f), px(3f), StrokeCap.Round)
        }
    }

    // ---------------------------------------------------------------------------------- labels

    private fun request(key: Long, at: ScreenPoint, words: String, style: TextStyle, priority: Int, radius: Double): LabelRequest {
        val l = measure(words, style)
        return LabelRequest(key, at, l.size.width + px(12f).toDouble(), l.size.height + px(6f).toDouble(), priority, radius)
    }

    private fun placeLabels(requests: List<LabelRequest>, names: Map<Long, String>, vp: ViewPort) {
        if (requests.isEmpty()) return
        val maxLabels = if (vp.widthPx < px(500f)) 9 else 14
        val keepOut = buildList {
            if (o.labelKeepOutTopPx > 0) add(ark.spacetrace.sky.Rect(0.0, 0.0, vp.widthPx, o.labelKeepOutTopPx.toDouble()))
            if (o.labelKeepOutBottomPx > 0) add(ark.spacetrace.sky.Rect(0.0, vp.heightPx - o.labelKeepOutBottomPx, vp.widthPx, vp.heightPx))
            if (o.reticle) {
                // The aiming circle stays readable: no name is written across it.
                val half = px(34f).toDouble()
                add(ark.spacetrace.sky.Rect(vp.widthPx / 2 - half, vp.heightPx / 2 - half, vp.widthPx / 2 + half, vp.heightPx / 2 + half))
            }
        }
        for (placed in LabelLayout.place(requests, vp, obstacles = keepOut, maxLabels = maxLabels)) {
            val words = names[placed.key] ?: continue
            val style = when {
                placed.key <= STAR_KEY_BASE || placed.key in TRACK_KEYS -> text.small
                else -> text.label
            }
            val layout = measure(words, style)
            val r = placed.rect
            s.drawRoundRect(Color(0xCC0B1630), Offset(r.left.toFloat(), r.top.toFloat()), Size((r.right - r.left).toFloat(), (r.bottom - r.top).toFloat()), CornerRadius(px(8f)))
            if (placed.key == o.selectedId) {
                s.drawRoundRect(p.text, Offset(r.left.toFloat(), r.top.toFloat()), Size((r.right - r.left).toFloat(), (r.bottom - r.top).toFloat()), CornerRadius(px(8f)), style = Stroke(px(2f)))
            }
            s.drawText(layout, topLeft = Offset(r.left.toFloat() + px(6f), r.top.toFloat() + px(3f)))
        }
    }

    // ---------------------------------------------------------------------------------- helpers

    private fun measure(words: String, style: TextStyle): TextLayoutResult {
        val key = "${style.fontSize.value}|${style.fontWeight?.weight}|$words"
        return cache.getOrPut(key) { measurer.measure(words, style) }.also { if (cache.size > 400) cache.clear() }
    }

    private fun smallText(words: String, x: Float, y: Float) {
        val l = measure(words, text.small)
        backdrop(x, y, l.size.width.toFloat(), l.size.height.toFloat())
        s.drawText(l, topLeft = Offset(x, y))
    }

    private fun backdrop(x: Float, y: Float, w: Float, h: Float) {
        s.drawRoundRect(Color(0x990B1630), Offset(x - px(4f), y - px(1f)), Size(w + px(8f), h + px(2f)), CornerRadius(px(6f)))
    }

    private fun polyline(points: List<ScreenPoint>, colour: Color, width: Float, effect: PathEffect?) {
        if (points.size < 2) return
        val path = Path().apply {
            moveTo(points[0].x.toFloat(), points[0].y.toFloat())
            for (i in 1 until points.size) lineTo(points[i].x.toFloat(), points[i].y.toFloat())
        }
        s.drawPath(path, colour, style = Stroke(width, cap = StrokeCap.Round, pathEffect = effect))
    }

    private fun typeColour(t: ObjectType): Color = when (t) {
        ObjectType.PAYLOAD -> p.accent2
        ObjectType.ROCKET_BODY -> p.accent3
        ObjectType.DEBRIS -> p.accent4
        ObjectType.UNKNOWN, ObjectType.NOT_PROVIDED -> p.textMuted
    }

    /** Shape by type (never colour alone, brief §4): square = satellite, triangle = rocket part, diamond = debris, circle = unknown. Filled = sunlit, hollow = in Earth's shadow or unknown. */
    private fun marker(t: ObjectType, c: Offset, r: Float, colour: Color, filled: Boolean) {
        val outline = Stroke(px(4.5f))
        val line = Stroke(px(2.2f))
        val path = shapePath(t, c, r)
        s.drawPath(path, Color.Black.copy(alpha = 0.55f), style = outline)
        if (filled) s.drawPath(path, colour) else s.drawPath(path, colour, style = line)
        if (t == ObjectType.PAYLOAD) {
            s.drawLine(colour, Offset(c.x - r * 1.9f, c.y), Offset(c.x - r * 1.1f, c.y), px(2.2f))
            s.drawLine(colour, Offset(c.x + r * 1.1f, c.y), Offset(c.x + r * 1.9f, c.y), px(2.2f))
        }
    }

    private fun shapePath(t: ObjectType, c: Offset, r: Float): Path = Path().apply {
        when (t) {
            ObjectType.PAYLOAD -> { addRect(androidx.compose.ui.geometry.Rect(c.x - r * 0.85f, c.y - r * 0.85f, c.x + r * 0.85f, c.y + r * 0.85f)) }
            ObjectType.ROCKET_BODY -> { moveTo(c.x, c.y - r * 1.15f); lineTo(c.x + r, c.y + r * 0.8f); lineTo(c.x - r, c.y + r * 0.8f); close() }
            ObjectType.DEBRIS -> { moveTo(c.x, c.y - r * 1.1f); lineTo(c.x + r, c.y); lineTo(c.x, c.y + r * 1.1f); lineTo(c.x - r, c.y); close() }
            ObjectType.UNKNOWN, ObjectType.NOT_PROVIDED -> addOval(androidx.compose.ui.geometry.Rect(c.x - r, c.y - r, c.x + r, c.y + r))
        }
    }

    companion object {
        const val STAR_KEY_BASE = -1_000L
        const val TRACK_KEY_RISE = -10L
        const val TRACK_KEY_TOP = -11L
        const val TRACK_KEY_SET = -12L
        val TRACK_KEYS = setOf(TRACK_KEY_RISE, TRACK_KEY_TOP, TRACK_KEY_SET)
        const val GRADIENT_STEPS = 10
        /** The ground reaches its darkest this far [deg] below the horizon. */
        const val GROUND_FADE_DEG = 35.0
        val STAR = Color(0xFFFFF1D6)
        val MOON_LIT = Color(0xFFF3ECD8)
        val MOON_DARK = Color(0xFF2A303C)
    }
}

/** Within this angle of the view centre the selected object counts as "in the ring". */
const val FOUND_DEG = 4.0

/** A short, readable label: "ISS (ZARYA)" → "ISS". Full names are on the card. */
fun shortName(o: CatalogObject): String {
    val n = o.name.trim()
    val cut = n.indexOf(" (")
    val base = if (cut in 3..24) n.substring(0, cut) else n
    return if (base.length > 22) base.take(21) + "…" else base
}

private fun ViewBasis.forwardAzimuth(): Double = ark.spacetrace.pose.SkyDirections.toAzEl(forward).first
