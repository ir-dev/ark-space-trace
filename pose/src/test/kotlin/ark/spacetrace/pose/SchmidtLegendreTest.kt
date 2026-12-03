package ark.spacetrace.pose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * The recursions in [SchmidtLegendre] are checked against the *defining* equations of the WMM2025
 * report, evaluated here by a completely different route (explicit polynomial differentiation):
 *
 * * equation (5): `P^(n,m)(mu) = sqrt(2 (n-m)! / (n+m)!) P(n,m)(mu)` for m > 0, `= P(n,m)(mu)` for m = 0;
 * * `P(n,m)(mu) = (1 - mu^2)^(m/2) d^m/dmu^m P_n(mu)` (Heiskanen and Moritz 1967, eq. 1-60, the
 *   definition the report cites), which reproduces the report's sample functions (6);
 * * equation (16) for the derivative with respect to latitude.
 */
class SchmidtLegendreTest {

    /** Coefficients (ascending powers) of the Legendre polynomial P_n, by Bonnet's recursion. */
    private fun legendrePolynomial(n: Int): DoubleArray {
        var p0 = doubleArrayOf(1.0)
        if (n == 0) return p0
        var p1 = doubleArrayOf(0.0, 1.0)
        for (k in 2..n) {
            // k P_k = (2k-1) x P_{k-1} - (k-1) P_{k-2}
            val next = DoubleArray(k + 1)
            for (i in p1.indices) next[i + 1] += (2.0 * k - 1.0) * p1[i] / k
            for (i in p0.indices) next[i] -= (k - 1.0) * p0[i] / k
            p0 = p1
            p1 = next
        }
        return p1
    }

    private fun derivative(c: DoubleArray): DoubleArray =
        if (c.size <= 1) doubleArrayOf(0.0) else DoubleArray(c.size - 1) { (it + 1) * c[it + 1] }

    private fun evaluate(c: DoubleArray, x: Double): Double {
        var acc = 0.0
        for (i in c.indices.reversed()) acc = acc * x + c[i]
        return acc
    }

    private fun factorial(n: Int): Double = (1..n).fold(1.0) { acc, k -> acc * k }

    /** Equation (5) evaluated from the definition. */
    private fun schmidtFromDefinition(n: Int, m: Int, sinLat: Double, cosLat: Double): Double {
        var poly = legendrePolynomial(n)
        repeat(m) { poly = derivative(poly) }
        val pnm = cosLat.pow(m) * evaluate(poly, sinLat) // (1 - mu^2)^(m/2) = cos^m for |lat| <= 90
        return if (m == 0) pnm else sqrt(2.0 * factorial(n - m) / factorial(n + m)) * pnm
    }

    private val latitudes = doubleArrayOf(-89.9, -80.0, -63.4, -33.0, -1.0, 0.0, 0.5, 14.0, 45.0, 51.5, 72.0, 85.0, 89.0, 89.99)

    @Test
    fun sampleFunctionsOfEquation6() {
        // P(3,0) = 1/2 sin (5 sin^2 - 3);  P(3,1) = -3/2 cos (1 - 5 sin^2);
        // P(3,2) = 15 sin (1 - sin^2);     P(3,3) = 15 cos^3     (unnormalised P(n,m))
        for (latDeg in latitudes) {
            val s = sin(Math.toRadians(latDeg))
            val c = cos(Math.toRadians(latDeg))
            val l = SchmidtLegendre(s, c, 12)
            fun norm(n: Int, m: Int) = if (m == 0) 1.0 else sqrt(2.0 * factorial(n - m) / factorial(n + m))
            assertEquals(0.5 * s * (5 * s * s - 3), l.p[SchmidtLegendre.index(3, 0)], 1e-14)
            assertEquals(norm(3, 1) * (-1.5 * c * (1 - 5 * s * s)), l.p[SchmidtLegendre.index(3, 1)], 1e-14)
            assertEquals(norm(3, 2) * (15 * s * (1 - s * s)), l.p[SchmidtLegendre.index(3, 2)], 1e-14)
            assertEquals(norm(3, 3) * (15 * c * c * c), l.p[SchmidtLegendre.index(3, 3)], 1e-14)
        }
    }

    @Test
    fun valuesMatchTheDefinitionUpToDegree13() {
        var worst = 0.0
        for (latDeg in latitudes) {
            val s = sin(Math.toRadians(latDeg))
            val c = cos(Math.toRadians(latDeg))
            val l = SchmidtLegendre(s, c, 13)
            for (n in 0..13) for (m in 0..n) {
                val expected = schmidtFromDefinition(n, m, s, c)
                val actual = l.p[SchmidtLegendre.index(n, m)]
                worst = max(worst, abs(expected - actual))
                assertEquals("P($n,$m) at latitude $latDeg", expected, actual, 2e-12)
            }
        }
        println("Schmidt P(n,m) recursion vs definition (n <= 13): max |difference| = %.3g".format(worst))
        assertTrue(worst > 0.0) // two different computations, not the same code twice
    }

    @Test
    fun pOverCosIsPDividedByCosWhereThatIsDefined() {
        for (latDeg in latitudes) {
            val s = sin(Math.toRadians(latDeg))
            val c = cos(Math.toRadians(latDeg))
            val l = SchmidtLegendre(s, c, 12)
            for (n in 1..12) for (m in 1..n) {
                val k = SchmidtLegendre.index(n, m)
                assertEquals("P($n,$m)/cos at latitude $latDeg", l.p[k] / c, l.pOverCos[k], 1e-11 * max(1.0, abs(l.p[k] / c)))
            }
        }
    }

    @Test
    fun derivativeMatchesEquation16() {
        // dP(n,m)/dlat = (n+1) tan(lat) P(n,m) - sqrt((n+1)^2 - m^2) sec(lat) P(n+1,m)
        var worst = 0.0
        for (latDeg in latitudes) {
            val lat = Math.toRadians(latDeg)
            val s = sin(lat)
            val c = cos(lat)
            val l = SchmidtLegendre(s, c, 13)
            for (n in 0..12) for (m in 0..n) {
                val expected = (n + 1) * tan(lat) * l.p[SchmidtLegendre.index(n, m)] -
                    sqrt((n + 1.0) * (n + 1.0) - m.toDouble() * m) / c * l.p[SchmidtLegendre.index(n + 1, m)]
                val actual = l.dP[SchmidtLegendre.index(n, m)]
                // Equation (16) itself loses digits near the poles (it subtracts two terms of size
                // ~1/cos); allow for that loss, not for an error in the recursion.
                val tolerance = 1e-12 * (1.0 + (n + 1) * (abs(tan(lat)) + 1 / c))
                worst = max(worst, abs(expected - actual) / tolerance)
                assertEquals("dP($n,$m)/dlat at latitude $latDeg", expected, actual, tolerance)
            }
        }
        assertTrue(worst > 0.0)
    }

    @Test
    fun derivativeMatchesACentralDifference() {
        val h = 1e-6
        for (latDeg in doubleArrayOf(-70.0, -10.0, 0.0, 33.0, 60.0, 88.0)) {
            val lat = Math.toRadians(latDeg)
            val at = SchmidtLegendre(sin(lat), cos(lat), 12)
            val plus = SchmidtLegendre(sin(lat + h), cos(lat + h), 12)
            val minus = SchmidtLegendre(sin(lat - h), cos(lat - h), 12)
            for (n in 0..12) for (m in 0..n) {
                val k = SchmidtLegendre.index(n, m)
                assertEquals("dP($n,$m)/dlat at latitude $latDeg", (plus.p[k] - minus.p[k]) / (2 * h), at.dP[k], 2e-7)
            }
        }
    }

    @Test
    fun everythingIsFiniteAtThePoles() {
        for (s in doubleArrayOf(1.0, -1.0)) {
            val l = SchmidtLegendre(s, 0.0, 12)
            for (n in 0..12) for (m in 0..n) {
                val k = SchmidtLegendre.index(n, m)
                assertTrue(l.p[k].isFinite() && l.pOverCos[k].isFinite() && l.dP[k].isFinite())
                // At the pole only m = 0 survives in P, and only m = 1 in P/cos and dP/dlat.
                if (m >= 1) assertEquals("P($n,$m) at the pole", 0.0, l.p[k], 0.0)
                if (m >= 2) {
                    assertEquals(0.0, l.pOverCos[k], 0.0)
                    assertEquals(0.0, l.dP[k], 0.0)
                }
                if (m == 0) {
                    assertEquals("P_n(+-1) = (+-1)^n", s.pow(n), l.p[k], 1e-12)
                    assertEquals("dP(n,0)/dlat = 0 at the pole", 0.0, l.dP[k], 0.0)
                }
            }
            // P(1,1)/cos = 1 and dP(1,1)/dlat = -sin(lat) everywhere.
            assertEquals(1.0, l.pOverCos[SchmidtLegendre.index(1, 1)], 0.0)
            assertEquals(-s, l.dP[SchmidtLegendre.index(1, 1)], 0.0)
        }
    }

    @Test
    fun schmidtNormalisationHoldsOnTheSphere() {
        // Schmidt semi-normalisation means the mean square of P(n,m) cos(m lon) over the sphere is
        // 1 / (2n + 1) for every m. Integrate over latitude with the midpoint rule (the longitude
        // average of cos^2 is 1/2 for m > 0 and 1 for m = 0).
        val steps = 20_000
        val sums = DoubleArray(SchmidtLegendre.size(12))
        for (i in 0 until steps) {
            val lat = -Math.PI / 2 + (i + 0.5) * Math.PI / steps
            val l = SchmidtLegendre(sin(lat), cos(lat), 12)
            val weight = cos(lat) * (Math.PI / steps) / 2.0 // d(area) / (4 pi) after the longitude integral
            for (k in sums.indices) sums[k] += l.p[k] * l.p[k] * weight
        }
        for (n in 0..12) for (m in 0..n) {
            val meanSquare = sums[SchmidtLegendre.index(n, m)] * (if (m == 0) 1.0 else 0.5)
            assertEquals("mean square of harmonic ($n,$m)", 1.0 / (2 * n + 1), meanSquare, 1e-7)
        }
    }
}
