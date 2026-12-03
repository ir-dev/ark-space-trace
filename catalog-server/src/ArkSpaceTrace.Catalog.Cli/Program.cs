using System.Text;
using System.Text.RegularExpressions;
using ArkSpaceTrace.Catalog;

// ark-catalog: the C# twin of the Kotlin job's `build` command (android-app/tools/catalog-ingestion, Main.kt),
// with the same options, so that tools/compare-with-kotlin.sh can run both on the same files.
//
//   build --input DIR --out DIR --kind production|demo|fixture [--id ID] [--generated-at ISO] [--retrieved-at ISO]
//
// Exit codes as the Kotlin job: 0 ok, 2 usage, 4 build refused.

const string Usage = """
ark-catalog: builds Ark Space Trace catalogue snapshots from local CelesTrak CSV files.

  build  --input DIR --out DIR --kind production|demo|fixture [--id ID] [--generated-at ISO] [--retrieved-at ISO]
         reads gp-<group>.csv / satcat-<group>.csv; demo/fixture replace the folder's snapshot,
         production is published like the server publishes (payload first, then the manifest).
""";

if (args.Length == 0 || args[0] != "build")
{
    Console.Error.WriteLine(Usage);
    return 2;
}
var opts = new Dictionary<string, string>(StringComparer.Ordinal);
for (var i = 1; i + 1 < args.Length; i += 2)
{
    if (args[i].StartsWith("--", StringComparison.Ordinal)) opts[args[i][2..]] = args[i + 1];
}
string Need(string key) => opts.TryGetValue(key, out var v) ? v : throw new ArgumentException($"--{key} is required");

try
{
    var input = Need("input");
    var output = Need("out");
    var kind = Need("kind") switch
    {
        "production" => SnapshotKind.Production,
        "demo" => SnapshotKind.Demo,
        "fixture" => SnapshotKind.Fixture,
        _ => throw new ArgumentException("--kind must be production, demo or fixture"),
    };
    var pattern = new Regex(@"^(gp|satcat)-[a-z0-9-]+\.csv\z");
    var files = Directory.GetFiles(input).Where(f => pattern.IsMatch(Path.GetFileName(f)))
        .Order(StringComparer.Ordinal).ToList();
    if (files.Count == 0) throw new ArgumentException($"no gp-<group>.csv / satcat-<group>.csv files in {input}");
    DateTimeOffset? retrieved = opts.TryGetValue("retrieved-at", out var ra) ? ParseInstant(ra) : null;
    var inputs = files.Select(f =>
    {
        var parts = Path.GetFileNameWithoutExtension(f).Split('-', 2);
        var url = (parts[0] == "gp" ? SnapshotJob.DefaultGpUrlTemplate : SnapshotJob.DefaultSatcatUrlTemplate)
            .Replace("{group}", parts[1], StringComparison.Ordinal);
        // As the Kotlin job: --retrieved-at, else the file's modification time in milliseconds.
        var mtime = DateTimeOffset.FromUnixTimeMilliseconds(new DateTimeOffset(File.GetLastWriteTimeUtc(f)).ToUnixTimeMilliseconds());
        return new RawInput(parts[0], parts[1], Encoding.UTF8.GetString(File.ReadAllBytes(f)), url, retrieved ?? mtime);
    }).ToList();
    var generatedAt = opts.TryGetValue("generated-at", out var ga) ? ParseInstant(ga) : DateTimeOffset.UtcNow;
    var (manifest, payload) = new SnapshotJob(EligibilityCheck.Check, Console.WriteLine)
        .Build(inputs, kind, generatedAt, opts.GetValueOrDefault("id"));
    if (kind == SnapshotKind.Production)
    {
        new SnapshotPublisher(output, log: Console.WriteLine).Publish(manifest, payload);
    }
    else
    {
        Directory.CreateDirectory(output);
        foreach (var f in Directory.GetFiles(output).Where(f => Path.GetFileName(f) == "manifest.json" || f.EndsWith(".json.gz", StringComparison.Ordinal)))
        {
            File.Delete(f);
        }
        File.WriteAllBytes(Path.Combine(output, manifest.Payload.Path), payload);
        File.WriteAllBytes(Path.Combine(output, "manifest.json"), SnapshotJson.EncodeManifest(manifest));
        Console.WriteLine($"wrote {manifest.SnapshotId} ({manifest.Kind.ToString().ToUpperInvariant()}) to {output}");
    }
    Console.WriteLine($"gzip: {Gzip.Implementation}");
    return 0;
}
catch (BuildRefusedException e)
{
    Console.Error.WriteLine($"REFUSED: {e.Message}");
    return 4;
}
catch (ArgumentException e)
{
    Console.Error.WriteLine($"USAGE: {e.Message}\n{Usage}");
    return 2;
}

static DateTimeOffset ParseInstant(string text) =>
    JavaFormat.TryParseInstant(text, out var v) ? v : throw new ArgumentException($"not an ISO instant: {text}");
