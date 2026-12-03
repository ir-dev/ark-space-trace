package ark.spacetrace.app

/** Navigation routes. Arguments are plain ids; no personal data travels in a route. */
object Routes {
    const val HOME = "home"
    const val TOUR = "tour"
    const val CITY = "city"
    const val SKY = "sky?object={objectId}"
    fun sky(objectId: Long? = null) = if (objectId == null) "sky" else "sky?object=$objectId"
    const val EXPLORE = "explore?object={objectId}"
    fun explore(objectId: Long? = null) = if (objectId == null) "explore" else "explore?object=$objectId"
    const val LEARN = "learn"
    const val LESSON = "lesson/{lessonId}"
    fun lesson(id: String) = "lesson/$id"
    const val LAB = "lab/{labId}?preset={preset}"
    fun lab(id: String, preset: String? = null) = if (preset == null) "lab/$id" else "lab/$id?preset=$preset"
    const val GLOSSARY = "glossary"
    const val JOURNAL = "journal"
    const val SEARCH = "search"
    const val OBJECT = "object/{objectId}"
    fun obj(id: Long) = "object/$id"
    const val PASSES = "passes/{objectId}"
    fun passes(id: Long) = "passes/$id"
    const val PARENT = "parent"
}
