package ark.spacetrace.catalog

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Object type as the provider classifies it. Kept separate from [OpsStatus]: a payload that stopped
 * working is still a PAYLOAD in the catalogue, even though a lesson may call it space debris.
 * Provider codes are preserved verbatim in [CatalogObject.providerType]; nothing is guessed.
 */
@Serializable
enum class ObjectType {
    @SerialName("payload") PAYLOAD,
    @SerialName("rocket_body") ROCKET_BODY,
    @SerialName("debris") DEBRIS,
    /** The provider says "unknown" (SATCAT code UNK). */
    @SerialName("unknown") UNKNOWN,
    /** The provider gave no type at all (e.g. an object that has elements but no catalogue record). */
    @SerialName("not_provided") NOT_PROVIDED;

    companion object {
        /** CelesTrak SATCAT OBJECT_TYPE codes (satcat-format.php, read 2026-12-02). */
        fun fromSatcat(code: String?): ObjectType = when (code?.trim()?.uppercase()) {
            "PAY" -> PAYLOAD
            "R/B" -> ROCKET_BODY
            "DEB" -> DEBRIS
            "UNK" -> UNKNOWN
            null, "" -> NOT_PROVIDED
            else -> UNKNOWN
        }
    }
}

/**
 * Operational status as the provider reports it (CelesTrak satcat/status.php, read 2026-12-02).
 * Never inferred from the object type or from the mere existence of an element set.
 */
@Serializable
enum class OpsStatus {
    @SerialName("operational") OPERATIONAL,
    @SerialName("nonoperational") NONOPERATIONAL,
    @SerialName("partially_operational") PARTIALLY_OPERATIONAL,
    @SerialName("backup") BACKUP,
    @SerialName("spare") SPARE,
    @SerialName("extended_mission") EXTENDED_MISSION,
    @SerialName("decayed") DECAYED,
    @SerialName("unknown") UNKNOWN,
    @SerialName("not_provided") NOT_PROVIDED;

    /** CelesTrak: "Active is any satellite with an operational status of +, P, B, S, or X." */
    val isActive: Boolean
        get() = this == OPERATIONAL || this == PARTIALLY_OPERATIONAL || this == BACKUP ||
            this == SPARE || this == EXTENDED_MISSION

    companion object {
        fun fromSatcat(code: String?): OpsStatus = when (code?.trim()) {
            "+" -> OPERATIONAL
            "-" -> NONOPERATIONAL
            "P" -> PARTIALLY_OPERATIONAL
            "B" -> BACKUP
            "S" -> SPARE
            "X" -> EXTENDED_MISSION
            "D" -> DECAYED
            "?" -> UNKNOWN
            null, "" -> NOT_PROVIDED
            else -> UNKNOWN
        }
    }
}

/**
 * One GP (general perturbations) mean-element set, with the OMM keyword values exactly as the
 * provider sent them. Units are the OMM ones: mean motion rev/day, angles degrees, BSTAR 1/earth
 * radii, MEAN_MOTION_DOT rev/day² (the TLE "ndot/2" field), MEAN_MOTION_DDOT rev/day³ ("nddot/6").
 * [epoch] is the provider's UTC epoch text (ISO-8601, no zone, microseconds) and is kept as text so
 * no precision is lost; :orbit-core parses it. There is no TLE anywhere on this path.
 */
@Serializable
data class GpRecord(
    val catalogId: Long,
    val objectName: String? = null,
    val objectId: String? = null,
    val epoch: String,
    val meanMotion: Double,
    val eccentricity: Double,
    val inclination: Double,
    val raOfAscNode: Double,
    val argOfPericenter: Double,
    val meanAnomaly: Double,
    val bstar: Double,
    val meanMotionDot: Double,
    val meanMotionDdot: Double,
    val ephemerisType: Int? = null,
    val classificationType: String? = null,
    val elementSetNo: Long? = null,
    val revAtEpoch: Long? = null,
    /** OMM header values. CelesTrak's CSV omits them; its documentation states they are always
     *  CENTER_NAME=EARTH, REF_FRAME=TEME, TIME_SYSTEM=UTC, MEAN_ELEMENT_THEORY=SGP4. */
    val centerName: String = "EARTH",
    val refFrame: String = "TEME",
    val timeSystem: String = "UTC",
    val meanElementTheory: String = "SGP4",
)

/** One SATCAT (satellite catalogue) record, provider values verbatim. */
@Serializable
data class SatcatRecord(
    val catalogId: Long,
    val objectName: String? = null,
    val objectId: String? = null,
    val objectType: String? = null,
    val opsStatusCode: String? = null,
    val owner: String? = null,
    val launchDate: String? = null,
    val launchSite: String? = null,
    val decayDate: String? = null,
    val periodMinutes: Double? = null,
    val inclinationDeg: Double? = null,
    val apogeeKm: Double? = null,
    val perigeeKm: Double? = null,
    /** Radar cross-section [m²]. A radar measure, NOT a physical size. */
    val rcsM2: Double? = null,
    val dataStatusCode: String? = null,
    val orbitCenter: String? = null,
    val orbitType: String? = null,
)

/** Whether the app may compute positions for an object, and if not, why not. */
@Serializable
enum class Eligibility {
    @SerialName("eligible") ELIGIBLE,
    @SerialName("no_elements") NO_ELEMENTS,
    @SerialName("decayed") DECAYED,
    @SerialName("not_earth_orbit") NOT_EARTH_ORBIT,
    @SerialName("unsupported_theory") UNSUPPORTED_THEORY,
    @SerialName("invalid_elements") INVALID_ELEMENTS,
}

/** Two providers disagree about a field: both values are kept, nothing is silently overwritten. */
@Serializable
data class FieldConflict(val field: String, val values: List<SourcedValue>)

@Serializable
data class SourcedValue(val source: String, val value: String)

/**
 * Where an object's fields came from, as source ids listed in the manifest. Compact on purpose
 * (it is repeated for every object): fields of the catalogue record come from [record], the
 * orbital elements from [elements], and any field taken from somewhere else is listed in
 * [overrides] (for example the name, taken from the element set when there is no catalogue
 * record, or "derived" when no source names the object).
 */
@Serializable
data class Provenance(
    val record: String? = null,
    val elements: String? = null,
    val overrides: Map<String, String> = emptyMap(),
) {
    /** Source id of a field (id, name, intlDes, type, opsStatus, owner, launchDate, ..., elements), or null when no source gave it. */
    fun sourceOf(field: String): String? = overrides[field] ?: if (field == "elements") elements else record

    companion object {
        /** Value used when no source provides a field and the app derived it (e.g. "Catalogue object 12345"). */
        const val DERIVED = "derived"
    }
}

/**
 * The normalized catalogue record the app works with. Every field says where it came from through
 * [provenance]. Unknown values stay null; the UI says "We do not have that detail" instead of
 * inventing one.
 */
@Serializable
data class CatalogObject(
    /** Canonical catalogue number (NORAD/USSF), 1–9 digits. */
    val id: Long,
    val name: String,
    val altNames: List<String> = emptyList(),
    /** International designator, YYYY-NNNAAA. */
    val intlDes: String? = null,
    val type: ObjectType,
    val providerType: String? = null,
    val opsStatus: OpsStatus,
    val providerOpsStatus: String? = null,
    val owner: String? = null,
    val launchDate: String? = null,
    val launchSite: String? = null,
    val decayDate: String? = null,
    val rcsM2: Double? = null,
    /** SATCAT ORBIT_CENTER: "EA" Earth, or the catalogue number of the object this one is docked to. */
    val orbitCenter: String? = null,
    /** SATCAT ORBIT_TYPE: ORB, LAN, IMP, DOC, R/T. */
    val orbitType: String? = null,
    val dataStatus: String? = null,
    /** Catalogue number of the object this one is docked to, when the provider says so. */
    val dockedTo: Long? = null,
    /** The provider groups this record was downloaded from (e.g. "active", "visual"). */
    val groups: List<String> = emptyList(),
    val elements: GpRecord? = null,
    val eligibility: Eligibility,
    val provenance: Provenance = Provenance(),
    val conflicts: List<FieldConflict> = emptyList(),
)
