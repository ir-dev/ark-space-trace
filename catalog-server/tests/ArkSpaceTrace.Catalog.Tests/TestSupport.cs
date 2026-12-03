using System.Text;
using ArkSpaceTrace.Catalog;

namespace ArkSpaceTrace.Catalog.Tests;

internal static class Repo
{
    /// <summary>The repository root: the folder that holds both android-app/ and catalog-server/.</summary>
    public static string Root { get; } = FindRoot();

    public static string SampleInput => Path.Combine(Root, "android-app", "tools", "catalog-ingestion", "sample-input", "celestrak-2026-12-02T1640Z");

    /// <summary>The demo snapshot bundled in the app, built by the Kotlin job from <see cref="SampleInput"/>.</summary>
    public static string DemoSnapshot => Path.Combine(Root, "android-app", "content", "demo");

    private static string FindRoot()
    {
        for (var dir = new DirectoryInfo(AppContext.BaseDirectory); dir is not null; dir = dir.Parent)
        {
            if (Directory.Exists(Path.Combine(dir.FullName, "android-app")) && Directory.Exists(Path.Combine(dir.FullName, "catalog-server")))
            {
                return dir.FullName;
            }
        }
        throw new InvalidOperationException("These tests run inside the ark-space-trace repository (android-app/ beside catalog-server/).");
    }

    /// <summary>The sample CSVs as the Kotlin job's `build` reads them, all with one retrieval time.</summary>
    public static List<RawInput> SampleInputs(DateTimeOffset retrievedAt) =>
        Directory.GetFiles(SampleInput, "*.csv").Order(StringComparer.Ordinal).Select(f =>
        {
            var parts = Path.GetFileNameWithoutExtension(f).Split('-', 2);
            var url = (parts[0] == "gp" ? SnapshotJob.DefaultGpUrlTemplate : SnapshotJob.DefaultSatcatUrlTemplate).Replace("{group}", parts[1]);
            return new RawInput(parts[0], parts[1], Encoding.UTF8.GetString(File.ReadAllBytes(f)), url, retrievedAt);
        }).ToList();

    public static DateTimeOffset Instant(string iso) =>
        JavaFormat.TryParseInstant(iso, out var v) ? v : throw new ArgumentException(iso);
}

/// <summary>A temporary folder, removed afterwards.</summary>
internal sealed class TempDir : IDisposable
{
    public string Path { get; } = System.IO.Path.Combine(System.IO.Path.GetTempPath(), "ark-catalog-tests-" + Guid.NewGuid().ToString("N"));

    public TempDir() => Directory.CreateDirectory(Path);

    public string Sub(string name) => System.IO.Path.Combine(Path, name);

    public void Dispose()
    {
        try { Directory.Delete(Path, recursive: true); } catch (IOException) { } catch (UnauthorizedAccessException) { }
    }
}

/// <summary>A clock the test moves by hand.</summary>
internal sealed class ManualTime(DateTimeOffset start) : TimeProvider
{
    public DateTimeOffset Now { get; set; } = start;
    public override DateTimeOffset GetUtcNow() => Now;
}

/// <summary>Answers from a script and records every request, so a test sees exactly what would be sent.</summary>
internal sealed class ScriptedHttp(Func<string, HttpGetResult> answer) : IHttpGetter
{
    public List<string> Requests { get; } = [];

    public Task<HttpGetResult> GetAsync(string url, string userAgent, long maxBytes, CancellationToken ct)
    {
        Requests.Add(url);
        return Task.FromResult(answer(url));
    }
}
