package ark.spacetrace.catalog

import java.time.LocalDate

/**
 * Joins GP element sets with SATCAT records into [CatalogObject]s.
 *
 * Rules (docs/data.md, "Normalization"):
 * - Catalogue number is the join key. Every record of either source becomes one object.
 * - Type and operational status come only from SATCAT codes. With no SATCAT record they are
 *   NOT_PROVIDED; they are never inferred from the name, the group or the element set.
 * - When both sources give a name or international designator and they differ, the SATCAT value is
 *   shown, the GP value is kept as an alternate name, and the disagreement is stored as a
 *   [FieldConflict]. Nothing is silently overwritten.
 * - Propagation eligibility: no element set → NO_ELEMENTS; SATCAT decay date on/before the snapshot
 *   date or status D → DECAYED; orbit centre other than Earth → NOT_EARTH_ORBIT; OMM header not
 *   SGP4/TEME/UTC/EARTH → UNSUPPORTED_THEORY; [elementCheck] failing → INVALID_ELEMENTS.
 */
class CatalogMerger(
    private val gpSource: String = SOURCE_GP,
    private val satcatSource: String = SOURCE_SATCAT,
    /** Returns null when the elements initialize and propagate at their epoch, or a reason when not. */
    private val elementCheck: (GpRecord) -> String? = { null },
) {
    data class Input(val gp: GpRecord?, val satcat: SatcatRecord?, val groups: Set<String>)

    fun merge(
        gp: Map<Long, Pair<GpRecord, Set<String>>>,
        satcat: Map<Long, Pair<SatcatRecord, Set<String>>>,
        snapshotDate: LocalDate,
    ): List<CatalogObject> {
        val ids = (gp.keys + satcat.keys).toSortedSet()
        return ids.map { id ->
            val g = gp[id]
            val s = satcat[id]
            mergeOne(id, g?.first, s?.first, (g?.second.orEmpty() + s?.second.orEmpty()), snapshotDate)
        }
    }

    fun mergeOne(id: Long, gp: GpRecord?, sat: SatcatRecord?, groups: Set<String>, snapshotDate: LocalDate): CatalogObject {
        // Catalogue-record fields come from SATCAT when there is a record; exceptions are listed.
        val recordSource = sat?.let { satcatSource }
        val overrides = linkedMapOf<String, String>()
        val conflicts = ArrayList<FieldConflict>()
        val altNames = LinkedHashSet<String>()
        if (sat == null && gp != null) overrides["id"] = gpSource

        val satName = sat?.objectName
        val gpName = gp?.objectName
        val name = when {
            satName != null -> satName
            gpName != null -> { overrides["name"] = gpSource; gpName }
            else -> { overrides["name"] = Provenance.DERIVED; "Catalogue object $id" }
        }
        if (satName != null && gpName != null && !satName.equals(gpName, ignoreCase = false)) {
            altNames += gpName
            conflicts += FieldConflict("name", listOf(SourcedValue(satcatSource, satName), SourcedValue(gpSource, gpName)))
        }

        val intlDes = sat?.objectId ?: gp?.objectId
        if (intlDes != null && sat?.objectId == null) overrides["intlDes"] = gpSource
        if (sat?.objectId != null && gp?.objectId != null && sat.objectId != gp.objectId) {
            conflicts += FieldConflict("intlDes", listOf(SourcedValue(satcatSource, sat.objectId), SourcedValue(gpSource, gp.objectId)))
        }

        val type = ObjectType.fromSatcat(sat?.objectType)
        val status = OpsStatus.fromSatcat(sat?.opsStatusCode)
        val provenance = Provenance(record = recordSource, elements = gp?.let { gpSource }, overrides = overrides)

        val dockedTo = sat?.orbitCenter?.takeIf { c -> c.isNotEmpty() && c.all { it in '0'..'9' } }?.toLongOrNull()
        val decayed = status == OpsStatus.DECAYED ||
            (sat?.decayDate?.let { runCatching { !LocalDate.parse(it).isAfter(snapshotDate) }.getOrDefault(false) } ?: false)
        val earthCentred = sat?.orbitCenter == null || sat.orbitCenter == "EA" || dockedTo != null

        val eligibility = when {
            gp == null -> if (decayed) Eligibility.DECAYED else Eligibility.NO_ELEMENTS
            decayed -> Eligibility.DECAYED
            !earthCentred -> Eligibility.NOT_EARTH_ORBIT
            gp.meanElementTheory != "SGP4" || gp.refFrame != "TEME" || gp.timeSystem != "UTC" || gp.centerName != "EARTH" ||
                (gp.ephemerisType != null && gp.ephemerisType != 0) -> Eligibility.UNSUPPORTED_THEORY
            elementCheck(gp) != null -> Eligibility.INVALID_ELEMENTS
            else -> Eligibility.ELIGIBLE
        }

        return CatalogObject(
            id = id,
            name = name,
            altNames = altNames.toList(),
            intlDes = intlDes,
            type = type,
            providerType = sat?.objectType,
            opsStatus = status,
            providerOpsStatus = sat?.opsStatusCode,
            owner = sat?.owner,
            launchDate = sat?.launchDate,
            launchSite = sat?.launchSite,
            decayDate = sat?.decayDate,
            rcsM2 = sat?.rcsM2,
            orbitCenter = sat?.orbitCenter,
            orbitType = sat?.orbitType,
            dataStatus = sat?.dataStatusCode,
            dockedTo = dockedTo,
            groups = groups.sorted(),
            elements = gp,
            eligibility = eligibility,
            provenance = provenance,
            conflicts = conflicts,
        )
    }

    companion object {
        const val SOURCE_GP = "celestrak-gp"
        const val SOURCE_SATCAT = "celestrak-satcat"
    }
}
