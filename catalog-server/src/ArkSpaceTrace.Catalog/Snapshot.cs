using System.Security.Cryptography;
using System.Text.RegularExpressions;

namespace ArkSpaceTrace.Catalog;

/// <summary>Why a snapshot was refused (SnapshotProblem in Snapshot.kt; same wording).</summary>
public sealed class SnapshotProblem
{
    public string Message { get; }
    private SnapshotProblem(string message) => Message = message;

    public static SnapshotProblem Malformed(string detail) => new($"The data file could not be read: {detail}");
    public static SnapshotProblem WrongFormat(string found) => new($"Not an Ark Space Trace snapshot (format '{found}').");
    public static SnapshotProblem UnsupportedSchema(int found) => new($"Snapshot schema {found} is not supported by this app version.");
    public static SnapshotProblem AppTooOld(int required) => new($"This snapshot needs a newer app (version code {required}).");
    public static SnapshotProblem TooLarge(string what, long bytes, long limit) => new($"{what} is {bytes} bytes, above the limit of {limit}.");
    public static SnapshotProblem ChecksumMismatch(string expected, string actual) =>
        new($"Checksum mismatch (expected {expected}, got {actual}): the download is damaged or incomplete.");
    public static SnapshotProblem Inconsistent(string detail) => new($"The snapshot is inconsistent: {detail}");
}

public sealed class SnapshotException(SnapshotProblem problem) : Exception(problem.Message)
{
    public SnapshotProblem Problem { get; } = problem;
}

public static class SnapshotCodec
{
    public static string Sha256Hex(ReadOnlySpan<byte> bytes) => Convert.ToHexStringLower(SHA256.HashData(bytes));

    public static string Sha256Hex(Stream stream) => Convert.ToHexStringLower(SHA256.HashData(stream));

    /// <summary>gzip(JSON), deterministic for the same payload (Gzip: no time in the header).</summary>
    public static byte[] EncodePayload(CatalogPayload p) => Gzip.Compress(SnapshotJson.EncodePayloadJson(p));

    public static CatalogPayload DecodePayload(byte[] compressed) => SnapshotJson.DecodePayloadJson(Gzip.Decompress(compressed));
}

/// <summary>
/// Checks a manifest + payload pair before anything is published (SnapshotValidator in Snapshot.kt). The
/// app runs the same checks before it replaces its last good snapshot, so a snapshot this accepts, the
/// app accepts.
/// </summary>
public static partial class SnapshotValidator
{
    [GeneratedRegex(@"^[A-Za-z0-9._-]{1,80}\z")] private static partial Regex SafeId();
    [GeneratedRegex(@"^[A-Za-z0-9._-]{1,120}\.json\.gz\z")] private static partial Regex SafePath();
    [GeneratedRegex(@"^[0-9a-f]{64}\z")] private static partial Regex Hex64();

    /// <summary>Validates the manifest alone (before the payload is read).</summary>
    public static void CheckManifest(SnapshotManifest m, int appVersionCode)
    {
        if (m.Format != SnapshotFormat.Format) throw new SnapshotException(SnapshotProblem.WrongFormat(m.Format));
        if (m.SchemaVersion is < SnapshotFormat.MinReadableSchema or > SnapshotFormat.MaxReadableSchema)
        {
            throw new SnapshotException(SnapshotProblem.UnsupportedSchema(m.SchemaVersion));
        }
        if (m.MinAppVersionCode > appVersionCode) throw new SnapshotException(SnapshotProblem.AppTooOld(m.MinAppVersionCode));
        if (!SafeId().IsMatch(m.SnapshotId)) throw Inconsistent($"snapshot id '{m.SnapshotId}' has unexpected characters");
        if (!SafePath().IsMatch(m.Payload.Path)) throw Inconsistent($"payload path '{m.Payload.Path}' is not a plain file name");
        if (!Hex64().IsMatch(m.Payload.Sha256)) throw Inconsistent("payload sha256 is not 64 hex digits");
        if (m.Payload.ContentSha256 is { } c && !Hex64().IsMatch(c)) throw Inconsistent("payload contentSha256 is not 64 hex digits");
        if (m.Payload.CompressedBytes is < 1 or > SnapshotFormat.MaxPayloadCompressedBytes)
        {
            throw new SnapshotException(SnapshotProblem.TooLarge("The catalogue download", m.Payload.CompressedBytes, SnapshotFormat.MaxPayloadCompressedBytes));
        }
        if (m.Payload.UncompressedBytes > SnapshotFormat.MaxPayloadUncompressedBytes)
        {
            throw new SnapshotException(SnapshotProblem.TooLarge("The uncompressed catalogue", m.Payload.UncompressedBytes, SnapshotFormat.MaxPayloadUncompressedBytes));
        }
        if (m.Payload.RecordCount is < 0 or > SnapshotFormat.MaxRecords) throw Inconsistent($"record count {m.Payload.RecordCount} out of range");
        if (m.Sources.Count == 0) throw Inconsistent("no sources listed");
        if (KotlinText.IsBlank(m.Attribution)) throw Inconsistent("no attribution");
        if (!JavaFormat.TryParseInstant(m.GeneratedAt, out _)) throw Inconsistent($"generatedAt '{m.GeneratedAt}' is not an ISO instant");
    }

    /// <summary>Validates payload bytes against a manifest and returns the decoded payload.</summary>
    public static CatalogPayload CheckPayload(SnapshotManifest m, byte[] compressed)
    {
        if (compressed.LongLength != m.Payload.CompressedBytes)
        {
            throw Inconsistent($"download has {compressed.Length} bytes, manifest says {m.Payload.CompressedBytes} (incomplete download?)");
        }
        var actual = SnapshotCodec.Sha256Hex(compressed);
        if (actual != m.Payload.Sha256) throw new SnapshotException(SnapshotProblem.ChecksumMismatch(m.Payload.Sha256, actual));
        return CheckPayloadJson(m, Gzip.Decompress(compressed));
    }

    /// <summary>Validates an already-unpacked payload.</summary>
    public static CatalogPayload CheckPayloadJson(SnapshotManifest m, byte[] json)
    {
        if (json.LongLength != m.Payload.UncompressedBytes)
        {
            throw Inconsistent($"payload has {json.Length} bytes unpacked, manifest says {m.Payload.UncompressedBytes}");
        }
        var actual = SnapshotCodec.Sha256Hex(json);
        if (m.Payload.ContentSha256 is { } expected && actual != expected)
        {
            throw new SnapshotException(SnapshotProblem.ChecksumMismatch(expected, actual));
        }
        var payload = SnapshotJson.DecodePayloadJson(json);
        CheckPayloadContent(m, payload);
        return payload;
    }

    public static void CheckPayloadContent(SnapshotManifest m, CatalogPayload p)
    {
        if (p.SchemaVersion is < SnapshotFormat.MinReadableSchema or > SnapshotFormat.MaxReadableSchema)
        {
            throw new SnapshotException(SnapshotProblem.UnsupportedSchema(p.SchemaVersion));
        }
        if (p.SnapshotId != m.SnapshotId) throw Inconsistent($"payload belongs to snapshot {p.SnapshotId}, manifest to {m.SnapshotId}");
        if (p.Objects.Count != m.Payload.RecordCount) throw Inconsistent($"payload has {p.Objects.Count} records, manifest says {m.Payload.RecordCount}");
        var known = m.Sources.Select(s => s.Id).Append(Provenance.Derived).ToHashSet(StringComparer.Ordinal);
        var seen = new HashSet<long>(p.Objects.Count * 2);
        foreach (var o in p.Objects)
        {
            if (o.Id <= 0 || o.Id > CelestrakCsv.MaxCatalogId) throw Inconsistent($"catalogue number {o.Id} out of range");
            if (!seen.Add(o.Id)) throw Inconsistent($"catalogue number {o.Id} appears twice");
            if (KotlinText.IsBlank(o.Name)) throw Inconsistent($"object {o.Id} has no name");
            if (o.Eligibility == Eligibility.Eligible && o.Elements is null) throw Inconsistent($"object {o.Id} is marked eligible without elements");
            if (o.Elements is { } e)
            {
                if (e.CatalogId != o.Id) throw Inconsistent($"object {o.Id} carries elements of {e.CatalogId}");
                double[] numbers = [e.MeanMotion, e.Eccentricity, e.Inclination, e.RaOfAscNode, e.ArgOfPericenter, e.MeanAnomaly, e.Bstar, e.MeanMotionDot, e.MeanMotionDdot];
                if (numbers.Any(n => !double.IsFinite(n))) throw Inconsistent($"object {o.Id} has non-finite elements");
            }
            var cited = new[] { o.Provenance.Record, o.Provenance.Elements }.OfType<string>().Concat(o.Provenance.Overrides.Values);
            var unknown = cited.FirstOrDefault(c => !known.Contains(c));
            if (unknown is not null) throw Inconsistent($"object {o.Id} cites an unknown source '{unknown}'");
            if (o.Provenance.SourceOf("name") is null) throw Inconsistent($"object {o.Id} does not say where its name came from");
            if (o.Elements is not null && o.Provenance.Elements is null) throw Inconsistent($"object {o.Id} has elements without a source");
        }
        var c = m.Counts;
        if (c.Total != p.Objects.Count || c.Eligible != p.Objects.Count(o => o.Eligibility == Eligibility.Eligible))
        {
            throw Inconsistent("counts in the manifest do not match the payload");
        }
    }

    private static SnapshotException Inconsistent(string detail) => new(SnapshotProblem.Inconsistent(detail));
}

/// <summary>Builds a manifest + payload pair (SnapshotBuilder in Snapshot.kt).</summary>
public static class SnapshotBuilder
{
    public static (SnapshotManifest Manifest, byte[] Payload) Build(
        string snapshotId,
        SnapshotKind kind,
        DateTimeOffset generatedAt,
        IReadOnlyList<SourceInfo> sources,
        string attribution,
        IReadOnlyList<CatalogObject> objects,
        int minAppVersionCode = 1)
    {
        var payload = new CatalogPayload { SnapshotId = snapshotId, Objects = objects };
        var json = SnapshotJson.EncodePayloadJson(payload);
        var bytes = Gzip.Compress(json);
        var sha = SnapshotCodec.Sha256Hex(bytes);
        var epochs = objects.Where(o => o.Elements is not null).Select(o => o.Elements!.Epoch).Order(StringComparer.Ordinal).ToList();
        var manifest = new SnapshotManifest
        {
            SnapshotId = snapshotId,
            Kind = kind,
            GeneratedAt = JavaFormat.Instant(generatedAt),
            MinAppVersionCode = minAppVersionCode,
            Sources = sources,
            Attribution = attribution,
            Payload = new PayloadFile
            {
                Path = $"catalog-{sha[..16]}.json.gz",
                Sha256 = sha,
                CompressedBytes = bytes.LongLength,
                UncompressedBytes = json.LongLength,
                RecordCount = objects.Count,
                ContentSha256 = SnapshotCodec.Sha256Hex(json),
            },
            Counts = new SnapshotCounts
            {
                Total = objects.Count,
                Eligible = objects.Count(o => o.Eligibility == Eligibility.Eligible),
                Payloads = objects.Count(o => o.Type == ObjectType.Payload),
                RocketBodies = objects.Count(o => o.Type == ObjectType.RocketBody),
                Debris = objects.Count(o => o.Type == ObjectType.Debris),
                UnknownType = objects.Count(o => o.Type is ObjectType.Unknown or ObjectType.NotProvided),
            },
            OldestElementEpoch = epochs.Count > 0 ? epochs[0] : null,
            NewestElementEpoch = epochs.Count > 0 ? epochs[^1] : null,
        };
        return (manifest, bytes);
    }
}
