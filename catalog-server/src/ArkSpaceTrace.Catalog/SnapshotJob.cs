using System.Globalization;

namespace ArkSpaceTrace.Catalog;

/// <summary>One raw input file and where it came from.</summary>
public sealed record RawInput(string Kind, string Group, string Text, string Url, DateTimeOffset RetrievedAt);

/// <summary>The build refused to produce a snapshot; the last published one stays.</summary>
public sealed class BuildRefusedException(string message) : Exception(message);

/// <summary>
/// Turns raw GP + SATCAT CSV files into a validated snapshot (SnapshotJob in Builder.kt, same rules and
/// texts). Refuses when a file has missing columns or too many unreadable rows.
/// </summary>
public sealed class SnapshotJob(
    Func<GpRecord, string?> elementCheck,
    Action<string>? log = null,
    double maxBadRowFraction = 0.01,
    int minAppVersionCode = 1)
{
    public const string Attribution =
        "Orbital data: CelesTrak (celestrak.org), from US Space Force data published via Space-Track.org. " +
        "Positions are predictions from these data, not live tracking.";

    // Verbatim from the Kotlin job (it is part of every manifest it writes, including the bundled demo).
    public const string Terms =
        "Space-Track.org gives blanket approval to redistribute basic SSA data (GP/OMM elements, SATCAT) with " +
        "appropriate citation; CelesTrak states no separate licence. Read 2026-12-02; see docs/data.md.";

    public const string SourceAttribution = "CelesTrak (celestrak.org); data originate from the US Space Force via Space-Track.org";

    public const string DefaultGpUrlTemplate = "https://celestrak.org/NORAD/elements/gp.php?GROUP={group}&FORMAT=csv";
    public const string DefaultSatcatUrlTemplate = "https://celestrak.org/satcat/records.php?GROUP={group}&FORMAT=csv";

    private readonly Action<string> _log = log ?? (_ => { });

    private sealed class Entry<T>(T record, HashSet<string> groups)
    {
        public T Record { get; set; } = record;
        public HashSet<string> Groups { get; } = groups;
    }

    public (SnapshotManifest Manifest, byte[] Payload) Build(
        IReadOnlyList<RawInput> inputs, SnapshotKind kind, DateTimeOffset generatedAt, string? snapshotId = null)
    {
        if (!inputs.Any(i => i.Kind == "gp")) throw new BuildRefusedException("no GP input files");
        var gp = new Dictionary<long, Entry<GpRecord>>();
        var sat = new Dictionary<long, Entry<SatcatRecord>>();
        foreach (var input in inputs.OrderBy(i => i.Kind, StringComparer.Ordinal).ThenBy(i => i.Group, StringComparer.Ordinal))
        {
            var source = $"{input.Kind}-{input.Group}";
            switch (input.Kind)
            {
                case "gp":
                {
                    var r = CelestrakCsv.ParseGp(input.Text, source);
                    CheckProblems(input, r.Records.Count, r.Problems);
                    foreach (var rec in r.Records)
                    {
                        if (!gp.TryGetValue(rec.CatalogId, out var existing))
                        {
                            gp[rec.CatalogId] = new(rec, new HashSet<string>(StringComparer.Ordinal) { input.Group });
                        }
                        else
                        {
                            // Same object in two groups: keep the newer element set, remember both groups.
                            existing.Groups.Add(input.Group);
                            if (string.CompareOrdinal(rec.Epoch, existing.Record.Epoch) > 0) existing.Record = rec;
                        }
                    }
                    break;
                }
                case "satcat":
                {
                    var r = CelestrakCsv.ParseSatcat(input.Text, source);
                    CheckProblems(input, r.Records.Count, r.Problems);
                    foreach (var rec in r.Records)
                    {
                        if (!sat.TryGetValue(rec.CatalogId, out var existing))
                        {
                            sat[rec.CatalogId] = new(rec, new HashSet<string>(StringComparer.Ordinal) { input.Group });
                        }
                        else existing.Groups.Add(input.Group);
                    }
                    break;
                }
                default:
                    throw new BuildRefusedException($"unknown input kind {input.Kind}");
            }
        }

        var date = DateOnly.FromDateTime(generatedAt.UtcDateTime);
        var objects = new CatalogMerger(elementCheck: elementCheck).Merge(
            gp.ToDictionary(kv => kv.Key, kv => (kv.Value.Record, (IReadOnlySet<string>)kv.Value.Groups)),
            sat.ToDictionary(kv => kv.Key, kv => (kv.Value.Record, (IReadOnlySet<string>)kv.Value.Groups)),
            date);

        var sources = new List<SourceInfo>();
        foreach (var (k, name) in new[] { ("gp", "CelesTrak GP (OMM CSV)"), ("satcat", "CelesTrak SATCAT (CSV)") })
        {
            var files = inputs.Where(i => i.Kind == k).ToList();
            if (files.Count == 0) continue;
            sources.Add(new SourceInfo
            {
                Id = k == "gp" ? CatalogMerger.SourceGp : CatalogMerger.SourceSatcat,
                Name = name,
                Urls = files.Select(f => f.Url).Order(StringComparer.Ordinal).ToList(),
                RetrievedAt = JavaFormat.Instant(files.Max(f => f.RetrievedAt)),
                Attribution = SourceAttribution,
                Terms = Terms,
                Groups = files.Select(f => f.Group).Order(StringComparer.Ordinal).ToList(),
                RecordCount = k == "gp" ? gp.Count : sat.Count,
            });
        }

        var id = snapshotId ?? generatedAt.UtcDateTime.ToString("yyyyMMdd'T'HHmm'Z'", CultureInfo.InvariantCulture) + "-" + SerialNames.Of(kind);
        var built = SnapshotBuilder.Build(id, kind, generatedAt, sources, Attribution, objects, minAppVersionCode);
        // Validate exactly what will be published, the same way the app will.
        SnapshotValidator.CheckManifest(built.Manifest, appVersionCode: int.MaxValue);
        SnapshotValidator.CheckPayload(built.Manifest, built.Payload);
        var c = built.Manifest.Counts;
        _log($"built {built.Manifest.SnapshotId}: SnapshotCounts(total={c.Total}, eligible={c.Eligible}, payloads={c.Payloads}, " +
             $"rocketBodies={c.RocketBodies}, debris={c.Debris}, unknownType={c.UnknownType}) ({built.Payload.Length} bytes gzip)");
        return built;
    }

    private void CheckProblems(RawInput input, int good, IReadOnlyList<RowProblem> problems)
    {
        var bad = problems.Count;
        var examples = "[" + string.Join(", ", problems.Take(5)) + "]";
        if (good == 0 && bad > 0) throw new BuildRefusedException($"{input.Kind}-{input.Group}: no readable rows: {examples}");
        if (good + bad > 0 && (double)bad / (good + bad) > maxBadRowFraction)
        {
            throw new BuildRefusedException(
                $"{input.Kind}-{input.Group}: {bad} of {good + bad} rows unreadable (limit {JavaFormat.Double(maxBadRowFraction * 100)}%): {examples}");
        }
        if (bad > 0) _log($"warning {input.Kind}-{input.Group}: skipped {bad} unreadable rows, e.g. {examples}");
    }
}
