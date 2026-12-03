using System.Text.Json.Serialization;

namespace ArkSpaceTrace.Catalog;

// A port of android-app/catalog/src/main/kotlin/ark/spacetrace/catalog/Model.kt and the manifest types
// in Snapshot.kt. Field names, order, defaults and enum names are the app's contract: change them there
// first. Reading uses System.Text.Json (SnapshotJson); writing uses KotlinJson so that the bytes match
// what kotlinx.serialization writes.

/// <summary>Object type as the provider classifies it (SATCAT OBJECT_TYPE). Never guessed.</summary>
public enum ObjectType { Payload, RocketBody, Debris, Unknown, NotProvided }

/// <summary>Operational status as the provider reports it (SATCAT OPS_STATUS_CODE).</summary>
public enum OpsStatus
{
    Operational, Nonoperational, PartiallyOperational, Backup, Spare, ExtendedMission, Decayed, Unknown, NotProvided,
}

/// <summary>Whether the app may compute positions for an object, and if not, why not.</summary>
public enum Eligibility { Eligible, NoElements, Decayed, NotEarthOrbit, UnsupportedTheory, InvalidElements }

public enum SnapshotKind { Production, Demo, Fixture }

/// <summary>The serial names kotlinx.serialization uses (@SerialName in Model.kt / Snapshot.kt).</summary>
public static class SerialNames
{
    public static string Of(ObjectType t) => t switch
    {
        ObjectType.Payload => "payload",
        ObjectType.RocketBody => "rocket_body",
        ObjectType.Debris => "debris",
        ObjectType.Unknown => "unknown",
        ObjectType.NotProvided => "not_provided",
        _ => throw new ArgumentOutOfRangeException(nameof(t)),
    };

    public static string Of(OpsStatus s) => s switch
    {
        OpsStatus.Operational => "operational",
        OpsStatus.Nonoperational => "nonoperational",
        OpsStatus.PartiallyOperational => "partially_operational",
        OpsStatus.Backup => "backup",
        OpsStatus.Spare => "spare",
        OpsStatus.ExtendedMission => "extended_mission",
        OpsStatus.Decayed => "decayed",
        OpsStatus.Unknown => "unknown",
        OpsStatus.NotProvided => "not_provided",
        _ => throw new ArgumentOutOfRangeException(nameof(s)),
    };

    public static string Of(Eligibility e) => e switch
    {
        Eligibility.Eligible => "eligible",
        Eligibility.NoElements => "no_elements",
        Eligibility.Decayed => "decayed",
        Eligibility.NotEarthOrbit => "not_earth_orbit",
        Eligibility.UnsupportedTheory => "unsupported_theory",
        Eligibility.InvalidElements => "invalid_elements",
        _ => throw new ArgumentOutOfRangeException(nameof(e)),
    };

    public static string Of(SnapshotKind k) => k switch
    {
        SnapshotKind.Production => "production",
        SnapshotKind.Demo => "demo",
        SnapshotKind.Fixture => "fixture",
        _ => throw new ArgumentOutOfRangeException(nameof(k)),
    };

    /// <summary>CelesTrak SATCAT OBJECT_TYPE codes (ObjectType.fromSatcat).</summary>
    public static ObjectType ObjectTypeFromSatcat(string? code) =>
        code is null ? ObjectType.NotProvided : KotlinText.Trim(code).ToUpperInvariant() switch
        {
            "PAY" => ObjectType.Payload,
            "R/B" => ObjectType.RocketBody,
            "DEB" => ObjectType.Debris,
            "UNK" => ObjectType.Unknown,
            "" => ObjectType.NotProvided,
            _ => ObjectType.Unknown,
        };

    /// <summary>CelesTrak SATCAT OPS_STATUS_CODE (OpsStatus.fromSatcat).</summary>
    public static OpsStatus OpsStatusFromSatcat(string? code) =>
        code is null ? OpsStatus.NotProvided : KotlinText.Trim(code) switch
        {
            "+" => OpsStatus.Operational,
            "-" => OpsStatus.Nonoperational,
            "P" => OpsStatus.PartiallyOperational,
            "B" => OpsStatus.Backup,
            "S" => OpsStatus.Spare,
            "X" => OpsStatus.ExtendedMission,
            "D" => OpsStatus.Decayed,
            "?" => OpsStatus.Unknown,
            "" => OpsStatus.NotProvided,
            _ => OpsStatus.Unknown,
        };
}

/// <summary>One GP mean-element set, OMM keyword values exactly as CelesTrak sent them.</summary>
public sealed class GpRecord
{
    [JsonRequired] public long CatalogId { get; init; }
    public string? ObjectName { get; init; }
    public string? ObjectId { get; init; }
    [JsonRequired] public string Epoch { get; init; } = "";
    [JsonRequired] public double MeanMotion { get; init; }
    [JsonRequired] public double Eccentricity { get; init; }
    [JsonRequired] public double Inclination { get; init; }
    [JsonRequired] public double RaOfAscNode { get; init; }
    [JsonRequired] public double ArgOfPericenter { get; init; }
    [JsonRequired] public double MeanAnomaly { get; init; }
    [JsonRequired] public double Bstar { get; init; }
    [JsonRequired] public double MeanMotionDot { get; init; }
    [JsonRequired] public double MeanMotionDdot { get; init; }
    public int? EphemerisType { get; init; }
    public string? ClassificationType { get; init; }
    public long? ElementSetNo { get; init; }
    public long? RevAtEpoch { get; init; }
    public string CenterName { get; init; } = "EARTH";
    public string RefFrame { get; init; } = "TEME";
    public string TimeSystem { get; init; } = "UTC";
    public string MeanElementTheory { get; init; } = "SGP4";
}

/// <summary>One SATCAT record, provider values verbatim. Input only: never written to a snapshot.</summary>
public sealed class SatcatRecord
{
    public long CatalogId { get; init; }
    public string? ObjectName { get; init; }
    public string? ObjectId { get; init; }
    public string? ObjectType { get; init; }
    public string? OpsStatusCode { get; init; }
    public string? Owner { get; init; }
    public string? LaunchDate { get; init; }
    public string? LaunchSite { get; init; }
    public string? DecayDate { get; init; }
    public double? PeriodMinutes { get; init; }
    public double? InclinationDeg { get; init; }
    public double? ApogeeKm { get; init; }
    public double? PerigeeKm { get; init; }
    public double? RcsM2 { get; init; }
    public string? DataStatusCode { get; init; }
    public string? OrbitCenter { get; init; }
    public string? OrbitType { get; init; }
}

public sealed class SourcedValue
{
    [JsonRequired] public string Source { get; init; } = "";
    [JsonRequired] public string Value { get; init; } = "";
}

public sealed class FieldConflict
{
    [JsonRequired] public string Field { get; init; } = "";
    [JsonRequired] public IReadOnlyList<SourcedValue> Values { get; init; } = [];
}

/// <summary>Where an object's fields came from, as source ids listed in the manifest.</summary>
public sealed class Provenance
{
    /// <summary>Value used when no source provides a field and the app derived it.</summary>
    public const string Derived = "derived";

    public string? Record { get; init; }
    public string? Elements { get; init; }
    /// <summary>Insertion-ordered, like Kotlin's linkedMapOf: the order is part of the written bytes.</summary>
    public OrderedDictionary<string, string> Overrides { get; init; } = new();

    public string? SourceOf(string field) =>
        Overrides.TryGetValue(field, out var v) ? v : field == "elements" ? Elements : Record;

    /// <summary>Equal to Provenance() in Kotlin, so kotlinx leaves it out (encodeDefaults = false).</summary>
    [JsonIgnore] public bool IsDefault => Record is null && Elements is null && Overrides.Count == 0;
}

/// <summary>The normalized catalogue record the app works with.</summary>
public sealed class CatalogObject
{
    [JsonRequired] public long Id { get; init; }
    [JsonRequired] public string Name { get; init; } = "";
    public IReadOnlyList<string> AltNames { get; init; } = [];
    public string? IntlDes { get; init; }
    [JsonRequired] public ObjectType Type { get; init; }
    public string? ProviderType { get; init; }
    [JsonRequired] public OpsStatus OpsStatus { get; init; }
    public string? ProviderOpsStatus { get; init; }
    public string? Owner { get; init; }
    public string? LaunchDate { get; init; }
    public string? LaunchSite { get; init; }
    public string? DecayDate { get; init; }
    public double? RcsM2 { get; init; }
    public string? OrbitCenter { get; init; }
    public string? OrbitType { get; init; }
    public string? DataStatus { get; init; }
    public long? DockedTo { get; init; }
    public IReadOnlyList<string> Groups { get; init; } = [];
    public GpRecord? Elements { get; init; }
    [JsonRequired] public Eligibility Eligibility { get; init; }
    public Provenance Provenance { get; init; } = new();
    public IReadOnlyList<FieldConflict> Conflicts { get; init; } = [];
}

public static class SnapshotFormat
{
    public const string Format = "ark-space-trace-snapshot";
    /// <summary>Payload schema this code writes.</summary>
    public const int SchemaVersion = 1;
    public const int MinReadableSchema = 1;
    public const int MaxReadableSchema = 1;
    public const int MaxManifestBytes = 64 * 1024;
    public const long MaxPayloadCompressedBytes = 25L * 1024 * 1024;
    public const long MaxPayloadUncompressedBytes = 150L * 1024 * 1024;
    public const int MaxRecords = 200_000;
}

public sealed class SourceInfo
{
    [JsonRequired] public string Id { get; init; } = "";
    [JsonRequired] public string Name { get; init; } = "";
    [JsonRequired] public IReadOnlyList<string> Urls { get; init; } = [];
    [JsonRequired] public string RetrievedAt { get; init; } = "";
    [JsonRequired] public string Attribution { get; init; } = "";
    [JsonRequired] public string Terms { get; init; } = "";
    public IReadOnlyList<string> Groups { get; init; } = [];
    [JsonRequired] public int RecordCount { get; init; }
}

public sealed class PayloadFile
{
    [JsonRequired] public string Path { get; init; } = "";
    [JsonRequired] public string Sha256 { get; init; } = "";
    [JsonRequired] public long CompressedBytes { get; init; }
    [JsonRequired] public long UncompressedBytes { get; init; }
    [JsonRequired] public int RecordCount { get; init; }
    /// <summary>SHA-256 of the uncompressed JSON (optional in schema 1).</summary>
    public string? ContentSha256 { get; init; }
}

public sealed class SnapshotCounts
{
    [JsonRequired] public int Total { get; init; }
    [JsonRequired] public int Eligible { get; init; }
    [JsonRequired] public int Payloads { get; init; }
    [JsonRequired] public int RocketBodies { get; init; }
    [JsonRequired] public int Debris { get; init; }
    [JsonRequired] public int UnknownType { get; init; }
}

public sealed class SnapshotManifest
{
    public string Format { get; init; } = SnapshotFormat.Format;
    public int SchemaVersion { get; init; } = SnapshotFormat.SchemaVersion;
    [JsonRequired] public string SnapshotId { get; init; } = "";
    [JsonRequired] public SnapshotKind Kind { get; init; }
    /// <summary>UTC instant the job finished building the snapshot (Java Instant.toString form).</summary>
    [JsonRequired] public string GeneratedAt { get; init; } = "";
    /// <summary>Oldest app build (versionCode) that may install this snapshot.</summary>
    public int MinAppVersionCode { get; init; } = 1;
    [JsonRequired] public IReadOnlyList<SourceInfo> Sources { get; init; } = [];
    [JsonRequired] public string Attribution { get; init; } = "";
    [JsonRequired] public PayloadFile Payload { get; init; } = new();
    [JsonRequired] public SnapshotCounts Counts { get; init; } = new();
    public string? OldestElementEpoch { get; init; }
    public string? NewestElementEpoch { get; init; }
}

public sealed class CatalogPayload
{
    public int SchemaVersion { get; init; } = SnapshotFormat.SchemaVersion;
    [JsonRequired] public string SnapshotId { get; init; } = "";
    [JsonRequired] public IReadOnlyList<CatalogObject> Objects { get; init; } = [];
}
