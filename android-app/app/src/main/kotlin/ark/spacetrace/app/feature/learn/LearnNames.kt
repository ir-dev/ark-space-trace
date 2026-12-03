package ark.spacetrace.app.feature.learn

/** Child-facing names of the six labs (ids from ark.spacetrace.learning.Labs). */
object LabNames {
    val titles = linkedMapOf(
        "orbit" to ("Orbit lab" to "Launch faster or slower and see what happens."),
        "power" to ("Power lab" to "Sunlight, shadow and batteries."),
        "signal" to ("Signal lab" to "Send messages to a satellite and back."),
        "navigation" to ("Finding-the-way lab" to "How satellites help find a place."),
        "distance" to ("Distance lab" to "Why a satellite overhead is closer."),
        "clean-space" to ("Clean space lab" to "How long do old satellites stay up?"),
    )
    fun title(id: String) = titles[id]?.first ?: "Lab"
}
