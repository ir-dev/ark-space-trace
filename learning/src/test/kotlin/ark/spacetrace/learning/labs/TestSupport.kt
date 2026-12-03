package ark.spacetrace.learning.labs

import org.junit.Assert.assertTrue
import kotlin.math.hypot
import kotlin.math.sqrt

/** Constants restated here on purpose, so a typo in the main code cannot hide in the tests. */
internal const val TEST_R = 6371.0
internal const val TEST_MU = 398600.4418

internal fun assertFinite(name: String, value: Double?) {
    if (value != null) assertTrue("$name must be finite but was $value", value.isFinite())
}

internal fun assertFinite(name: String, p: P2?) {
    if (p != null) { assertFinite("$name.x", p.x); assertFinite("$name.y", p.y) }
}

internal fun P2.radius(): Double = hypot(x, y)
internal fun dist(a: P2, b: P2): Double = hypot(a.x - b.x, a.y - b.y)

/** Sentences of a text, split after ., ! or ? */
internal fun sentences(text: String): List<String> =
    text.trim().split(Regex("(?<=[.!?])\\s+")).filter { it.isNotBlank() }

internal fun wordCount(sentence: String): Int = sentence.trim().split(Regex("\\s+")).count { it.isNotBlank() }

/** Every sentence at most 20 words, and the text ends like a sentence. */
internal fun assertChildFriendly(text: String) {
    assertTrue("blank text", text.isNotBlank())
    assertTrue("should end with a full stop: \"$text\"", text.trim().last() in ".!?")
    for (s in sentences(text)) {
        assertTrue("sentence has ${wordCount(s)} words (max 20): \"$s\"", wordCount(s) <= 20)
    }
    val shaming = listOf("wrong", "fail", "failed", "failure", "stupid", "silly", "bad", "mistake", "oops", "lost", "lose", "loser", "dumb", "should have")
    for (w in shaming) {
        assertTrue("unkind word \"$w\" in \"$text\"", !Regex("\\b" + Regex.escape(w) + "\\b").containsMatchIn(text.lowercase()))
    }
}

/**
 * An independent classical Runge–Kutta (RK4) integrator for the two-body problem
 * r'' = −μ·r/|r|³, used only to cross-check the lab's analytic paths.
 */
internal class Rk4(var x: Double, var y: Double, var vx: Double, var vy: Double) {
    var t = 0.0

    private fun ax(px: Double, py: Double): Double { val r = sqrt(px * px + py * py); return -TEST_MU * px / (r * r * r) }
    private fun ay(px: Double, py: Double): Double { val r = sqrt(px * px + py * py); return -TEST_MU * py / (r * r * r) }

    fun step(dt: Double) {
        val k1x = vx; val k1y = vy; val k1vx = ax(x, y); val k1vy = ay(x, y)
        val x2 = x + 0.5 * dt * k1x; val y2 = y + 0.5 * dt * k1y
        val k2x = vx + 0.5 * dt * k1vx; val k2y = vy + 0.5 * dt * k1vy; val k2vx = ax(x2, y2); val k2vy = ay(x2, y2)
        val x3 = x + 0.5 * dt * k2x; val y3 = y + 0.5 * dt * k2y
        val k3x = vx + 0.5 * dt * k2vx; val k3y = vy + 0.5 * dt * k2vy; val k3vx = ax(x3, y3); val k3vy = ay(x3, y3)
        val x4 = x + dt * k3x; val y4 = y + dt * k3y
        val k4x = vx + dt * k3vx; val k4y = vy + dt * k3vy; val k4vx = ax(x4, y4); val k4vy = ay(x4, y4)
        x += dt / 6.0 * (k1x + 2 * k2x + 2 * k3x + k4x)
        y += dt / 6.0 * (k1y + 2 * k2y + 2 * k3y + k4y)
        vx += dt / 6.0 * (k1vx + 2 * k2vx + 2 * k3vx + k4vx)
        vy += dt / 6.0 * (k1vy + 2 * k2vy + 2 * k3vy + k4vy)
        t += dt
    }

    /** Advance to exactly [target] seconds using equal steps no longer than [maxDt]. */
    fun advanceTo(target: Double, maxDt: Double) {
        val span = target - t
        if (span <= 0.0) return
        val n = kotlin.math.ceil(span / maxDt).toInt().coerceAtLeast(1)
        val dt = span / n
        repeat(n) { step(dt) }
        t = target
    }
}
