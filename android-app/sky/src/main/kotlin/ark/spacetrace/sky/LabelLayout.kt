package ark.spacetrace.sky

import ark.spacetrace.pose.ScreenPoint
import ark.spacetrace.pose.ViewPort
import kotlin.math.hypot

/**
 * A label that would like a place next to a marker.
 *
 * @property key the caller's identifier (for example the catalogue number).
 * @property anchor centre of the marker the label belongs to [px].
 * @property widthPx label width [px], measured by the caller.
 * @property heightPx label height [px].
 * @property priority larger = placed earlier.
 * @property anchorRadiusPx radius of the marker [px]; the label keeps clear of it.
 */
data class LabelRequest(
    val key: Long,
    val anchor: ScreenPoint,
    val widthPx: Double,
    val heightPx: Double,
    val priority: Int,
    val anchorRadiusPx: Double = 0.0,
)

/** A label that got a place: [rect] is where to draw it, in view pixels. */
data class PlacedLabel(val key: Long, val rect: Rect)

/** Keeps labels from covering each other. */
object LabelLayout {
    /**
     * Greedy declutter: highest priority first (ties: request order); tries right, left, above,
     * below the anchor (offset by anchorRadiusPx + gapPx); a label is placed only if fully inside
     * the viewport and overlapping no placed label and no obstacle; at most maxLabels.
     * Deterministic.
     *
     * The four candidate rectangles for an anchor `(ax, ay)`, a label `w x h` and
     * `d = anchorRadiusPx + gapPx`:
     *
     *     right:  left = ax + d,       vertically centred on ay
     *     left:   right = ax - d,      vertically centred on ay
     *     above:  bottom = ay - d,     horizontally centred on ax
     *     below:  top = ay + d,        horizontally centred on ax
     *
     * The first candidate that fits wins; a label with no fitting candidate is left out (the
     * marker is still drawn by the caller). Rectangles that only touch do not overlap. A label
     * does not avoid other markers by itself: pass their rectangles as [obstacles].
     *
     * Left out without an error: requests with a non-finite number, a non-positive size or a
     * negative radius, and a second request with a key that already has a label.
     *
     * @return the placed labels in the order they were placed (priority order).
     */
    fun place(
        requests: List<LabelRequest>,
        viewPort: ViewPort,
        obstacles: List<Rect> = emptyList(),
        gapPx: Double = 6.0,
        maxLabels: Int = 12,
    ): List<PlacedLabel> {
        if (!viewPort.isValid || maxLabels <= 0) return emptyList()
        val gap = if (gapPx.isFinite() && gapPx > 0.0) gapPx else 0.0
        val view = Rect(0.0, 0.0, viewPort.widthPx, viewPort.heightPx)
        val blocked = obstacles.filter { it.left.isFinite() && it.top.isFinite() && it.right.isFinite() && it.bottom.isFinite() }
        val placed = ArrayList<PlacedLabel>()
        val usedKeys = HashSet<Long>()
        // sortedByDescending is a stable sort: equal priorities keep the request order
        for (r in requests.sortedByDescending { it.priority }) {
            if (placed.size >= maxLabels) break
            if (!usableRequest(r) || r.key in usedKeys) continue
            val rect = candidates(r, gap).firstOrNull { c ->
                inside(c, view) && placed.none { it.rect.intersects(c) } && blocked.none { it.intersects(c) }
            } ?: continue
            placed.add(PlacedLabel(r.key, rect))
            usedKeys.add(r.key)
        }
        return placed
    }

    private fun usableRequest(r: LabelRequest): Boolean =
        r.anchor.x.isFinite() && r.anchor.y.isFinite() && r.widthPx.isFinite() && r.heightPx.isFinite() &&
            r.widthPx > 0.0 && r.heightPx > 0.0 && r.anchorRadiusPx.isFinite() && r.anchorRadiusPx >= 0.0

    private fun candidates(r: LabelRequest, gap: Double): List<Rect> {
        val ax = r.anchor.x
        val ay = r.anchor.y
        val w = r.widthPx
        val h = r.heightPx
        val d = r.anchorRadiusPx + gap
        return listOf(
            Rect(ax + d, ay - h / 2.0, ax + d + w, ay + h / 2.0),
            Rect(ax - d - w, ay - h / 2.0, ax - d, ay + h / 2.0),
            Rect(ax - w / 2.0, ay - d - h, ax + w / 2.0, ay - d),
            Rect(ax - w / 2.0, ay + d, ax + w / 2.0, ay + d + h),
        )
    }

    private fun inside(r: Rect, view: Rect): Boolean =
        r.left >= view.left && r.top >= view.top && r.right <= view.right && r.bottom <= view.bottom
}

/** Which marker did a finger land on? */
object HitTest {
    /**
     * Keys of candidates within radiusPx of tap, nearest first.
     *
     * The distance is measured to the candidate's point (the marker centre) and the radius is
     * inclusive. Equal distances keep the order of [candidates]; a key listed more than once
     * appears once, at its nearest position. Candidates with non-finite coordinates are ignored;
     * a non-finite tap or a negative or non-finite radius gives the empty list.
     *
     * @param candidates (key, marker centre [px]) pairs.
     * @param tap the touched pixel.
     * @param radiusPx touch radius [px].
     */
    fun near(candidates: List<Pair<Long, ScreenPoint>>, tap: ScreenPoint, radiusPx: Double): List<Long> {
        if (!tap.x.isFinite() || !tap.y.isFinite() || !radiusPx.isFinite() || radiusPx < 0.0) return emptyList()
        return candidates
            .map { (key, p) -> Pair(key, hypot(p.x - tap.x, p.y - tap.y)) }
            .filter { it.second <= radiusPx } // false for NaN
            .sortedBy { it.second }           // stable
            .map { it.first }
            .distinct()
    }
}
