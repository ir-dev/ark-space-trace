package ark.spacetrace.app.feature.parent

import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlin.random.Random

/**
 * The adult gate (docs/privacy.md, "Adult gate"). A grown-up sets a 4–6 digit PIN on this device;
 * setting or resetting it first needs a sum written in words, answered in digits ("forty-seven
 * plus twenty-eight"), which needs fluent reading and two-digit addition. It is a usability
 * boundary that keeps young children out of settings, exports and links. It is NOT verified
 * parental consent and not a security control against a determined older child.
 */
object AdultGateLogic {

    data class Challenge(val words: String, val answer: Int)

    private val ones = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine",
        "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen")
    private val tens = listOf("", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")

    fun numberWords(n: Int): String {
        require(n in 0..199) { "only 0..199 supported" }
        if (n >= 100) return "one hundred" + if (n > 100) " and " + numberWords(n - 100) else ""
        if (n < 20) return ones[n]
        return tens[n / 10] + if (n % 10 != 0) "-" + ones[n % 10] else ""
    }

    /** Two two-digit numbers whose ones digits carry, so the sum cannot be guessed from the words alone. */
    fun newChallenge(random: Random = Random(SecureRandom().nextLong())): Challenge {
        while (true) {
            val a = random.nextInt(21, 89)
            val b = random.nextInt(21, 89)
            if ((a % 10) + (b % 10) >= 10 && a % 10 != 0 && b % 10 != 0) {
                return Challenge("${numberWords(a)} plus ${numberWords(b)}", a + b)
            }
        }
    }

    fun isValidPin(pin: String) = pin.length in 4..6 && pin.all { it in '0'..'9' } && pin.toSet().size > 1

    fun newSalt(): String = ByteArray(16).also { SecureRandom().nextBytes(it) }.toHex()

    /** PBKDF2-HMAC-SHA256, 20 000 iterations: the PIN itself is never stored. */
    fun hash(pin: String, saltHex: String): String {
        val spec = PBEKeySpec(pin.toCharArray(), saltHex.fromHex(), 20_000, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded.toHex()
    }

    fun verify(pin: String, saltHex: String?, hashHex: String?): Boolean {
        if (saltHex == null || hashHex == null) return false
        val a = hash(pin, saltHex)
        // constant-time compare
        if (a.length != hashHex.length) return false
        var diff = 0
        for (i in a.indices) diff = diff or (a[i].code xor hashHex[i].code)
        return diff == 0
    }

    /** After 5 wrong PINs, wait 60 s before the next try. */
    fun lockoutMillis(failures: Int): Long = if (failures >= 5) 60_000L else 0L

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
    private fun String.fromHex() = ByteArray(length / 2) { substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}
