using System.Text;
using System.Text.Json;
using System.Text.Json.Serialization;

namespace ArkSpaceTrace.Catalog;

/// <summary>
/// Writes snapshots the way kotlinx.serialization writes them (Snapshot.kt) and reads them back.
/// <list type="bullet">
/// <item>Payload: compact, explicitNulls = false, encodeDefaults = false. A property equal to its Kotlin
/// default (empty list, Provenance(), "EARTH", schemaVersion 1, ...) is left out, as is every null.</item>
/// <item>Manifest: pretty, encodeDefaults = true, explicitNulls = false. Defaults are written, nulls are not.</item>
/// </list>
/// Property order is the declaration order of the Kotlin data classes.
/// </summary>
public static class SnapshotJson
{
    private static readonly JsonSerializerOptions ReadOptions = new()
    {
        PropertyNamingPolicy = JsonNamingPolicy.CamelCase,
        Converters = { new JsonStringEnumConverter(JsonNamingPolicy.SnakeCaseLower, allowIntegerValues: false) },
        AllowTrailingCommas = false,
        ReadCommentHandling = JsonCommentHandling.Disallow,
    };

    // ---- writing ---------------------------------------------------------------------------------

    public static byte[] EncodeManifest(SnapshotManifest m)
    {
        var w = new KotlinJson(pretty: true).BeginObject()
            .Prop("format", m.Format)
            .Prop("schemaVersion", m.SchemaVersion)
            .Prop("snapshotId", m.SnapshotId)
            .Prop("kind", SerialNames.Of(m.Kind))
            .Prop("generatedAt", m.GeneratedAt)
            .Prop("minAppVersionCode", m.MinAppVersionCode);
        w.Name("sources").BeginArray();
        foreach (var s in m.Sources)
        {
            w.BeginObject()
                .Prop("id", s.Id)
                .Prop("name", s.Name)
                .StringArray("urls", s.Urls)
                .Prop("retrievedAt", s.RetrievedAt)
                .Prop("attribution", s.Attribution)
                .Prop("terms", s.Terms)
                .StringArray("groups", s.Groups)
                .Prop("recordCount", s.RecordCount)
                .EndObject();
        }
        w.EndArray();
        w.Prop("attribution", m.Attribution);
        w.Name("payload").BeginObject()
            .Prop("path", m.Payload.Path)
            .Prop("sha256", m.Payload.Sha256)
            .Prop("compressedBytes", m.Payload.CompressedBytes)
            .Prop("uncompressedBytes", m.Payload.UncompressedBytes)
            .Prop("recordCount", m.Payload.RecordCount)
            .PropIfNotNull("contentSha256", m.Payload.ContentSha256)
            .EndObject();
        w.Name("counts").BeginObject()
            .Prop("total", m.Counts.Total)
            .Prop("eligible", m.Counts.Eligible)
            .Prop("payloads", m.Counts.Payloads)
            .Prop("rocketBodies", m.Counts.RocketBodies)
            .Prop("debris", m.Counts.Debris)
            .Prop("unknownType", m.Counts.UnknownType)
            .EndObject();
        w.PropIfNotNull("oldestElementEpoch", m.OldestElementEpoch)
            .PropIfNotNull("newestElementEpoch", m.NewestElementEpoch)
            .EndObject();
        return w.ToUtf8();
    }

    public static byte[] EncodePayloadJson(CatalogPayload p)
    {
        var w = new KotlinJson(pretty: false).BeginObject();
        if (p.SchemaVersion != SnapshotFormat.SchemaVersion) w.Prop("schemaVersion", p.SchemaVersion);
        w.Prop("snapshotId", p.SnapshotId);
        w.Name("objects").BeginArray();
        foreach (var o in p.Objects) WriteObject(w, o);
        w.EndArray().EndObject();
        return w.ToUtf8();
    }

    private static void WriteObject(KotlinJson w, CatalogObject o)
    {
        w.BeginObject()
            .Prop("id", o.Id)
            .Prop("name", o.Name);
        if (o.AltNames.Count > 0) w.StringArray("altNames", o.AltNames);
        w.PropIfNotNull("intlDes", o.IntlDes)
            .Prop("type", SerialNames.Of(o.Type))
            .PropIfNotNull("providerType", o.ProviderType)
            .Prop("opsStatus", SerialNames.Of(o.OpsStatus))
            .PropIfNotNull("providerOpsStatus", o.ProviderOpsStatus)
            .PropIfNotNull("owner", o.Owner)
            .PropIfNotNull("launchDate", o.LaunchDate)
            .PropIfNotNull("launchSite", o.LaunchSite)
            .PropIfNotNull("decayDate", o.DecayDate)
            .PropIfNotNull("rcsM2", o.RcsM2)
            .PropIfNotNull("orbitCenter", o.OrbitCenter)
            .PropIfNotNull("orbitType", o.OrbitType)
            .PropIfNotNull("dataStatus", o.DataStatus)
            .PropIfNotNull("dockedTo", o.DockedTo);
        if (o.Groups.Count > 0) w.StringArray("groups", o.Groups);
        if (o.Elements is { } e)
        {
            w.Name("elements");
            WriteElements(w, e);
        }
        w.Prop("eligibility", SerialNames.Of(o.Eligibility));
        if (!o.Provenance.IsDefault)
        {
            w.Name("provenance").BeginObject()
                .PropIfNotNull("record", o.Provenance.Record)
                .PropIfNotNull("elements", o.Provenance.Elements);
            if (o.Provenance.Overrides.Count > 0)
            {
                w.Name("overrides").BeginObject();
                foreach (var (k, v) in o.Provenance.Overrides) w.Prop(k, v);
                w.EndObject();
            }
            w.EndObject();
        }
        if (o.Conflicts.Count > 0)
        {
            w.Name("conflicts").BeginArray();
            foreach (var c in o.Conflicts)
            {
                w.BeginObject().Prop("field", c.Field).Name("values").BeginArray();
                foreach (var v in c.Values) w.BeginObject().Prop("source", v.Source).Prop("value", v.Value).EndObject();
                w.EndArray().EndObject();
            }
            w.EndArray();
        }
        w.EndObject();
    }

    private static void WriteElements(KotlinJson w, GpRecord e)
    {
        w.BeginObject()
            .Prop("catalogId", e.CatalogId)
            .PropIfNotNull("objectName", e.ObjectName)
            .PropIfNotNull("objectId", e.ObjectId)
            .Prop("epoch", e.Epoch)
            .Prop("meanMotion", e.MeanMotion)
            .Prop("eccentricity", e.Eccentricity)
            .Prop("inclination", e.Inclination)
            .Prop("raOfAscNode", e.RaOfAscNode)
            .Prop("argOfPericenter", e.ArgOfPericenter)
            .Prop("meanAnomaly", e.MeanAnomaly)
            .Prop("bstar", e.Bstar)
            .Prop("meanMotionDot", e.MeanMotionDot)
            .Prop("meanMotionDdot", e.MeanMotionDdot)
            .PropIfNotNull("ephemerisType", e.EphemerisType)
            .PropIfNotNull("classificationType", e.ClassificationType)
            .PropIfNotNull("elementSetNo", e.ElementSetNo)
            .PropIfNotNull("revAtEpoch", e.RevAtEpoch);
        if (e.CenterName != "EARTH") w.Prop("centerName", e.CenterName);
        if (e.RefFrame != "TEME") w.Prop("refFrame", e.RefFrame);
        if (e.TimeSystem != "UTC") w.Prop("timeSystem", e.TimeSystem);
        if (e.MeanElementTheory != "SGP4") w.Prop("meanElementTheory", e.MeanElementTheory);
        w.EndObject();
    }

    // ---- reading ---------------------------------------------------------------------------------

    public static SnapshotManifest DecodeManifest(byte[] bytes)
    {
        if (bytes.Length > SnapshotFormat.MaxManifestBytes)
        {
            throw new SnapshotException(SnapshotProblem.TooLarge("The manifest", bytes.Length, SnapshotFormat.MaxManifestBytes));
        }
        try
        {
            return JsonSerializer.Deserialize<SnapshotManifest>(bytes, ReadOptions) ?? throw new JsonException("null");
        }
        catch (Exception e) when (e is JsonException or NotSupportedException or ArgumentException)
        {
            throw new SnapshotException(SnapshotProblem.Malformed("manifest: " + Short(e.Message)));
        }
    }

    public static CatalogPayload DecodePayloadJson(byte[] json)
    {
        try
        {
            return JsonSerializer.Deserialize<CatalogPayload>(json, ReadOptions) ?? throw new JsonException("null");
        }
        catch (Exception e) when (e is JsonException or NotSupportedException or ArgumentException)
        {
            throw new SnapshotException(SnapshotProblem.Malformed("payload: " + Short(e.Message)));
        }
    }

    private static string Short(string s) => s.Length > 200 ? s[..200] : s;

    internal static string Utf8(byte[] b) => Encoding.UTF8.GetString(b);
}
