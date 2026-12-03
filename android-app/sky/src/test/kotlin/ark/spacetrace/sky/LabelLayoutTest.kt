package ark.spacetrace.sky

import ark.spacetrace.pose.ScreenPoint
import ark.spacetrace.pose.ViewPort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class LabelLayoutTest {
    private val view = ViewPort(1080.0, 1920.0, 60.0)

    private fun request(key: Long, x: Double, y: Double, priority: Int = 0, w: Double = 120.0, h: Double = 40.0, radius: Double = 10.0) =
        LabelRequest(key, ScreenPoint(x, y), w, h, priority, radius)

    /** The four places of the documented rule, in the order they are tried. */
    private fun candidates(r: LabelRequest, gap: Double): List<Rect> {
        val d = r.anchorRadiusPx + gap
        val (ax, ay) = r.anchor.x to r.anchor.y
        return listOf(
            Rect(ax + d, ay - r.heightPx / 2, ax + d + r.widthPx, ay + r.heightPx / 2),
            Rect(ax - d - r.widthPx, ay - r.heightPx / 2, ax - d, ay + r.heightPx / 2),
            Rect(ax - r.widthPx / 2, ay - d - r.heightPx, ax + r.widthPx / 2, ay - d),
            Rect(ax - r.widthPx / 2, ay + d, ax + r.widthPx / 2, ay + d + r.heightPx),
        )
    }

    private fun fits(c: Rect, taken: List<Rect>) =
        c.left >= 0.0 && c.top >= 0.0 && c.right <= view.widthPx && c.bottom <= view.heightPx && taken.none { it.intersects(c) }

    @Test
    fun `a lone label goes to the right of its marker, clear of it`() {
        val placed = LabelLayout.place(listOf(request(7, 500.0, 900.0)), view)
        assertEquals(listOf(PlacedLabel(7, Rect(516.0, 880.0, 636.0, 920.0))), placed)
        // a wider gap moves it out
        assertEquals(Rect(530.0, 880.0, 650.0, 920.0), LabelLayout.place(listOf(request(7, 500.0, 900.0)), view, gapPx = 20.0).single().rect)
    }

    @Test
    fun `right, then left, then above, then below`() {
        // at the right edge there is no room on the right
        assertEquals(Rect(934.0, 880.0, 1054.0, 920.0), LabelLayout.place(listOf(request(1, 1070.0, 900.0)), view).single().rect)
        // an obstacle on both sides sends it above
        val sides = listOf(Rect(570.0, 870.0, 700.0, 930.0), Rect(300.0, 870.0, 430.0, 930.0))
        assertEquals(Rect(440.0, 844.0, 560.0, 884.0), LabelLayout.place(listOf(request(1, 500.0, 900.0)), view, sides).single().rect)
        // and with that taken too, below
        val three = sides + Rect(440.0, 800.0, 560.0, 880.0)
        assertEquals(Rect(440.0, 916.0, 560.0, 956.0), LabelLayout.place(listOf(request(1, 500.0, 900.0)), view, three).single().rect)
        // nowhere to go: the label is left out
        val four = three + Rect(440.0, 920.0, 560.0, 1000.0)
        assertTrue(LabelLayout.place(listOf(request(1, 500.0, 900.0)), view, four).isEmpty())
        // at the left edge, level with the top: the label on the right just fits
        assertEquals(Rect(16.0, 0.0, 136.0, 40.0), LabelLayout.place(listOf(request(1, 0.0, 20.0)), view).single().rect)
        // rectangles that only touch are not in each other's way
        val touching = listOf(Rect(636.0, 0.0, 700.0, 1920.0))
        assertEquals(Rect(516.0, 880.0, 636.0, 920.0), LabelLayout.place(listOf(request(1, 500.0, 900.0)), view, touching).single().rect)
    }

    @Test
    fun `the higher priority gets the contested place, whatever the request order`() {
        // two markers 30 px apart: both want the same place on the right
        val a = request(1, 500.0, 900.0, priority = 1)
        val b = request(2, 530.0, 900.0, priority = 9)
        for (requests in listOf(listOf(a, b), listOf(b, a))) {
            val placed = LabelLayout.place(requests, view)
            assertEquals(listOf(2L, 1L), placed.map { it.key })
            assertEquals(Rect(546.0, 880.0, 666.0, 920.0), placed[0].rect) // b, on its right
            assertEquals(Rect(364.0, 880.0, 484.0, 920.0), placed[1].rect) // a had to go left
        }
        // equal priority: the earlier request wins
        val first = LabelLayout.place(listOf(a.copy(priority = 5), b.copy(priority = 5)), view)
        assertEquals(listOf(1L, 2L), first.map { it.key })
        assertEquals(Rect(516.0, 880.0, 636.0, 920.0), first[0].rect)
        // with room for one label only, it is the important one that is shown
        assertEquals(listOf(2L), LabelLayout.place(listOf(a, b), view, maxLabels = 1).map { it.key })
    }

    @Test
    fun `crowded random scenes are decluttered without overlap, inside the view, deterministically`() {
        val r = Random(4242L)
        var placedTotal = 0
        var leftOut = 0
        for (scene in 0 until 200) {
            val count = 5 + r.nextInt(80)
            val gap = listOf(0.0, 6.0, 15.0)[r.nextInt(3)]
            val cap = listOf(3, 12, 1000)[r.nextInt(3)]
            val requests = List(count) {
                // clustered around a few spots, as satellites near the horizon are; some outside the view
                val cx = r.nextDouble() * 1300.0 - 110.0
                val cy = r.nextDouble() * 2100.0 - 90.0
                request(it.toLong(), cx + r.nextGaussian() * 40.0, cy + r.nextGaussian() * 40.0, r.nextInt(4), 60.0 + r.nextInt(200), 30.0 + r.nextInt(30), r.nextInt(20).toDouble())
            }
            val obstacles = List(r.nextInt(4)) {
                val x = r.nextDouble() * 900.0
                val y = r.nextDouble() * 1700.0
                Rect(x, y, x + 50.0 + r.nextInt(200), y + 50.0 + r.nextInt(200))
            }
            val placed = LabelLayout.place(requests, view, obstacles, gap, cap)
            assertEquals(placed, LabelLayout.place(requests.toList(), view, obstacles.toList(), gap, cap))
            assertTrue(placed.size <= cap)
            assertEquals(placed.size, placed.map { it.key }.toSet().size)

            val byKey = requests.associateBy { it.key }
            for ((i, label) in placed.withIndex()) {
                val request = byKey.getValue(label.key)
                assertTrue(label.rect.left >= 0.0 && label.rect.top >= 0.0 && label.rect.right <= view.widthPx && label.rect.bottom <= view.heightPx)
                assertEquals(request.widthPx, label.rect.width, 1.0e-9)
                assertEquals(request.heightPx, label.rect.height, 1.0e-9)
                assertTrue(obstacles.none { it.intersects(label.rect) })
                for (j in 0 until i) assertFalse("labels ${placed[j].key} and ${label.key} overlap", placed[j].rect.intersects(label.rect))
                // it sits at the first of the four places that was free when its turn came
                val before = placed.subList(0, i).map { it.rect } + obstacles
                assertEquals(candidates(request, gap).first { fits(it, before) }, label.rect)
                if (i > 0) {
                    // placed in priority order, request order within a priority
                    val previous = byKey.getValue(placed[i - 1].key)
                    assertTrue(previous.priority > request.priority || (previous.priority == request.priority && previous.key < request.key))
                }
            }
            placedTotal += placed.size

            // nobody was left out who could have been placed: replaying the turns, every request
            // without a label had no free place when its turn came (unless the cap was reached)
            val taken = ArrayList<Rect>(obstacles)
            var shown = 0
            val placedByKey = placed.associateBy { it.key }
            for (request in requests.sortedWith(compareByDescending<LabelRequest> { it.priority }.thenBy { it.key })) {
                if (shown == cap) {
                    assertFalse(placedByKey.containsKey(request.key))
                    continue
                }
                val label = placedByKey[request.key]
                if (label != null) {
                    taken.add(label.rect)
                    shown++
                } else {
                    leftOut++
                    assertTrue(candidates(request, gap).none { fits(it, taken) })
                }
            }
        }
        println("label layout: $placedTotal labels placed, $leftOut left out for lack of room, in 200 random scenes")
        assertTrue(placedTotal > 1000 && leftOut > 500)
    }

    @Test
    fun `the cap and unusable requests`() {
        val row = List(30) { request(it.toLong(), 100.0, 50.0 + 60.0 * it) }
        assertEquals(12, LabelLayout.place(row, view).size)
        assertEquals((0L until 12L).toList(), LabelLayout.place(row, view).map { it.key })
        assertEquals(5, LabelLayout.place(row, view, maxLabels = 5).size)
        assertTrue(LabelLayout.place(row, view, maxLabels = 0).isEmpty())
        assertTrue(LabelLayout.place(row, view, maxLabels = -3).isEmpty())
        assertTrue(LabelLayout.place(row, ViewPort(0.0, 0.0, 60.0)).isEmpty())
        assertTrue(LabelLayout.place(emptyList(), view).isEmpty())

        val bad = listOf(
            request(1, Double.NaN, 100.0), request(2, 100.0, Double.POSITIVE_INFINITY), request(3, 500.0, 500.0, w = 0.0),
            request(4, 500.0, 500.0, h = -4.0), request(5, 500.0, 500.0, radius = -1.0), request(6, 500.0, 500.0, w = Double.NaN),
            request(7, 500.0, 500.0, w = 5000.0), // wider than the view: fits nowhere
            request(8, 500.0, 900.0), request(8, 800.0, 1500.0), // one key, two requests: one label
        )
        assertEquals(listOf(PlacedLabel(8, Rect(516.0, 880.0, 636.0, 920.0))), LabelLayout.place(bad, view))
        // a negative or NaN gap counts as no gap; a NaN obstacle is ignored
        assertEquals(Rect(510.0, 880.0, 630.0, 920.0), LabelLayout.place(listOf(request(1, 500.0, 900.0)), view, gapPx = -8.0).single().rect)
        assertEquals(Rect(510.0, 880.0, 630.0, 920.0), LabelLayout.place(listOf(request(1, 500.0, 900.0)), view, listOf(Rect(Double.NaN, 0.0, 9999.0, 9999.0)), Double.NaN).single().rect)
    }
}
