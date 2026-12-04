using System.Text;
using ArkSpaceTrace.Catalog;

namespace ArkSpaceTrace.Catalog.Tests;

/// <summary>
/// The C# port against the Kotlin job. Fixtures/kotlin-demo was written by the Kotlin job from the sample
/// CSVs with `build --kind demo --id demo-20261202T1640Z --generated-at 2026-12-02T16:45:00Z
/// --retrieved-at 2026-12-02T16:40:00Z` (that command reproduces it byte for byte); it is the demo the app
/// bundles. Building the same here must give the same bytes. tools/compare-with-kotlin.sh runs the Kotlin job
/// itself as well, when the Android project is at hand.
/// </summary>
public sealed class KotlinEquivalenceTests
{
    private static (SnapshotManifest Manifest, byte[] Payload) BuildDemo() =>
        new SnapshotJob(EligibilityCheck.Check).Build(
            Repo.SampleInputs(Repo.Instant("2026-12-02T16:40:00Z")),
            SnapshotKind.Demo,
            Repo.Instant("2026-12-02T16:45:00Z"),
            "demo-20261202T1640Z");

    [Fact]
    public void Unpacked_payload_is_byte_identical_to_the_Kotlin_job()
    {
        var kotlinManifest = SnapshotJson.DecodeManifest(File.ReadAllBytes(Path.Combine(Repo.KotlinDemo, "manifest.json")));
        var kotlinJson = Gzip.Decompress(File.ReadAllBytes(Path.Combine(Repo.KotlinDemo, kotlinManifest.Payload.Path)));
        var (manifest, payload) = BuildDemo();
        var json = Gzip.Decompress(payload);

        Assert.Equal(kotlinJson.Length, json.Length);
        Assert.True(kotlinJson.AsSpan().SequenceEqual(json), FirstDifference(kotlinJson, json));
        Assert.Equal(kotlinManifest.Payload.ContentSha256, manifest.Payload.ContentSha256);
        Assert.Equal(kotlinManifest.Payload.UncompressedBytes, manifest.Payload.UncompressedBytes);
    }

    [Fact]
    public void Manifest_and_gzip_are_byte_identical_with_classic_zlib()
    {
        var kotlinManifestBytes = File.ReadAllBytes(Path.Combine(Repo.KotlinDemo, "manifest.json"));
        var kotlinManifest = SnapshotJson.DecodeManifest(kotlinManifestBytes);
        var (manifest, payload) = BuildDemo();
        var manifestBytes = SnapshotJson.EncodeManifest(manifest);

        if (Gzip.IsJavaCompatible)
        {
            Assert.Equal(Encoding.UTF8.GetString(kotlinManifestBytes), Encoding.UTF8.GetString(manifestBytes));
            Assert.Equal(File.ReadAllBytes(Path.Combine(Repo.KotlinDemo, kotlinManifest.Payload.Path)), payload);
        }
        else
        {
            // Without the system's classic zlib only the compressed bytes may differ, and with them the three
            // fields derived from them. Everything else must still match exactly.
            static string Blank(byte[] b) => System.Text.RegularExpressions.Regex.Replace(Encoding.UTF8.GetString(b),
                "\"(path|sha256|compressedBytes)\": [^,\\n]+", "\"$1\": _");
            Assert.Equal(Blank(kotlinManifestBytes), Blank(manifestBytes));
        }
    }

    [Fact]
    public void Reading_and_writing_the_Kotlin_payload_gives_the_same_bytes()
    {
        // The reader and the writer agree with each other on every field the demo uses.
        var kotlinManifest = SnapshotJson.DecodeManifest(File.ReadAllBytes(Path.Combine(Repo.KotlinDemo, "manifest.json")));
        var kotlinJson = Gzip.Decompress(File.ReadAllBytes(Path.Combine(Repo.KotlinDemo, kotlinManifest.Payload.Path)));
        var decoded = SnapshotJson.DecodePayloadJson(kotlinJson);
        Assert.Equal(kotlinJson, SnapshotJson.EncodePayloadJson(decoded));
        Assert.Equal(File.ReadAllBytes(Path.Combine(Repo.KotlinDemo, "manifest.json")), SnapshotJson.EncodeManifest(kotlinManifest));
    }

    [Fact]
    public void The_bundled_demo_passes_the_validator()
    {
        var manifest = SnapshotJson.DecodeManifest(File.ReadAllBytes(Path.Combine(Repo.KotlinDemo, "manifest.json")));
        SnapshotValidator.CheckManifest(manifest, appVersionCode: 1);
        var payload = SnapshotValidator.CheckPayload(manifest, File.ReadAllBytes(Path.Combine(Repo.KotlinDemo, manifest.Payload.Path)));
        Assert.Equal(980, payload.Objects.Count);
    }

    private static string FirstDifference(byte[] a, byte[] b)
    {
        var n = Math.Min(a.Length, b.Length);
        for (var i = 0; i < n; i++)
        {
            if (a[i] == b[i]) continue;
            var from = Math.Max(0, i - 80);
            return $"first difference at byte {i}:\nkotlin: {Encoding.UTF8.GetString(a, from, Math.Min(160, a.Length - from))}\n" +
                   $"csharp: {Encoding.UTF8.GetString(b, from, Math.Min(160, b.Length - from))}";
        }
        return $"lengths differ: {a.Length} vs {b.Length}";
    }
}
