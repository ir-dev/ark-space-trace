package ark.spacetrace.catalog

import java.text.Normalizer

/**
 * In-memory search over the catalogue: names, alternate names, catalogue number and
 * international designator. Built once per snapshot; a query never touches the network.
 *
 * Ranking: exact catalogue number, exact name, name starts with the query, a word of the name starts
 * with it, international designator prefix, then any other substring. Ties go to objects with
 * usable elements, then to objects that are not docked to another (the ISS before its modules),
 * then to active payloads, then by name.
 */
class CatalogSearch(objects: List<CatalogObject>) {

    private class Entry(val obj: CatalogObject, val names: List<String>, val words: List<String>, val intlDes: String)

    private val entries: List<Entry> = objects.map { o ->
        val names = (listOf(o.name) + o.altNames).map(::normalize).distinct()
        Entry(o, names, names.flatMap { it.split(' ') }.filter { it.isNotEmpty() }.distinct(), normalize(o.intlDes ?: ""))
    }
    private val byId: Map<Long, CatalogObject> = objects.associateBy { it.id }

    fun byId(id: Long): CatalogObject? = byId[id]

    fun search(query: String, limit: Int = 50, filter: (CatalogObject) -> Boolean = { true }): List<CatalogObject> {
        val q = normalize(query)
        if (q.isEmpty()) return emptyList()
        val digits = q.filter { it.isDigit() }
        val idQuery = if (digits.length == q.replace(" ", "").length && digits.length in 1..9) digits.toLong() else null
        val scored = ArrayList<Pair<Int, Entry>>()
        for (e in entries) {
            if (!filter(e.obj)) continue
            val score = when {
                idQuery != null && e.obj.id == idQuery -> 0
                e.names.any { it == q } -> 1
                e.names.any { it.startsWith(q) } -> 2
                e.words.any { it.startsWith(q) } -> 3
                e.intlDes.isNotEmpty() && e.intlDes.startsWith(q) -> 4
                e.names.any { it.contains(q) } -> 5
                idQuery != null && e.obj.id.toString().startsWith(digits) -> 6
                else -> continue
            }
            scored += score to e
        }
        return scored.sortedWith(
            compareBy<Pair<Int, Entry>> { it.first }
                .thenBy { if (it.second.obj.eligibility == Eligibility.ELIGIBLE) 0 else 1 }
                .thenBy { if (it.second.obj.dockedTo == null) 0 else 1 }
                .thenBy { if (it.second.obj.type == ObjectType.PAYLOAD && it.second.obj.opsStatus.isActive) 0 else 1 }
                .thenBy { it.second.obj.name }
        ).take(limit).map { it.second.obj }
    }

    companion object {
        private val MARKS = Regex("\\p{Mn}+")

        /**
         * Lower-case letters and digits, accents removed, every other run of characters turned into
         * one space. Runs for every name when an index is built, so it avoids regular expressions
         * for plain ASCII text (almost every catalogue name) and compiles its one pattern once.
         */
        fun normalize(s: String): String {
            val base = if (s.all { it.code < 128 }) s else MARKS.replace(Normalizer.normalize(s, Normalizer.Form.NFD), "")
            val out = StringBuilder(base.length)
            var gap = false
            for (ch in base) {
                val c = ch.lowercaseChar()
                if (c in 'a'..'z' || c in '0'..'9') {
                    if (gap && out.isNotEmpty()) out.append(' ')
                    gap = false
                    out.append(c)
                } else {
                    gap = true
                }
            }
            return out.toString()
        }
    }
}
