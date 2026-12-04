using System.IO.Compression;
using System.Net;
using System.Text.Json;
using System.Text.Json.Serialization;

namespace ArkSpaceTrace.Catalog;

/// <summary>What is downloaded from CelesTrak, and how politely (IngestConfig in Fetcher.kt).</summary>
public sealed class IngestOptions
{
    public string GpUrlTemplate { get; set; } = SnapshotJob.DefaultGpUrlTemplate;
    public string SatcatUrlTemplate { get; set; } = SnapshotJob.DefaultSatcatUrlTemplate;

    /// <summary>
    /// The groups fetched when none are configured. "stations" is left out: its members are in "active", and
    /// CelesTrak asks users not to download overlapping groups. "visual" adds bright rocket bodies; the debris
    /// groups add tracked fragments.
    /// </summary>
    public static readonly IReadOnlyList<string> DefaultGroups =
        ["active", "visual", "last-30-days", "cosmos-2251-debris", "iridium-33-debris", "fengyun-1c-debris"];

    /// <summary>
    /// CelesTrak GROUP names; empty means <see cref="DefaultGroups"/>. Empty by default on purpose: the
    /// configuration binder appends configured array items to an initialised array instead of replacing it,
    /// which would list every default group twice.
    /// </summary>
    public string[] Groups { get; set; } = [];

    private static readonly System.Text.RegularExpressions.Regex GroupName = new("^[a-z0-9][a-z0-9-]*\\z");

    /// <summary>The groups a run fetches: the configured ones (or the defaults), each once, in order.</summary>
    public IReadOnlyList<string> EffectiveGroups =>
        (Groups.Length > 0 ? Groups : DefaultGroups).Select(g => g.Trim()).Where(g => g.Length > 0)
            .Distinct(StringComparer.Ordinal).ToList();

    /// <summary>Configured names CelesTrak could not have: they would also end up in a file name and a URL.</summary>
    public IReadOnlyList<string> InvalidGroups => EffectiveGroups.Where(g => !GroupName.IsMatch(g)).ToList();

    /// <summary>CelesTrak updates GP data every 2 hours and enforces one download per update.</summary>
    public int GpMinIntervalMinutes { get; set; } = 120;

    /// <summary>SATCAT "updates manually once or twice a day".</summary>
    public int SatcatMinIntervalMinutes { get; set; } = 720;

    /// <summary>Generic, no personal details.</summary>
    public string UserAgent { get; set; } = "ArkSpaceTrace-catalog-server/1.0";

    public long MaxBytesPerFile { get; set; } = 60L * 1024 * 1024;

    /// <summary>Random delay before the first request, so runs do not all start at the top of the hour.</summary>
    public int StartJitterSeconds { get; set; } = 60;

    /// <summary>Time allowed for one download (the server's HTTP client; the Kotlin job has its own).</summary>
    public int TimeoutSeconds { get; set; } = 180;

    /// <summary><see cref="TimeoutSeconds"/>, kept between 10 seconds and 30 minutes.</summary>
    public int EffectiveTimeoutSeconds => Math.Clamp(TimeoutSeconds, 10, 1800);
}

public sealed class ResourceState
{
    public string Url { get; set; } = "";
    public string? LastFetchedAt { get; set; }
    public int? LastStatus { get; set; }
    public string? File { get; set; }
}

/// <summary>Kept in work/state.json between runs and restarts (same shape as the Kotlin job's).</summary>
public sealed class FetchState
{
    public Dictionary<string, ResourceState> Resources { get; set; } = new(StringComparer.Ordinal);
    /// <summary>No request at all before this instant (set after a network error, 5xx or 403).</summary>
    public string? BlockedUntil { get; set; }
    /// <summary>Set after an answer that retrying cannot fix (301, 404, ...): a person must look first.</summary>
    public string? NeedsHuman { get; set; }

    internal static readonly JsonSerializerOptions Json = new()
    {
        PropertyNamingPolicy = JsonNamingPolicy.CamelCase,
        WriteIndented = true,
        DefaultIgnoreCondition = JsonIgnoreCondition.Never,
    };

    public static FetchState Load(string path)
    {
        if (!System.IO.File.Exists(path)) return new FetchState();
        return JsonSerializer.Deserialize<FetchState>(System.IO.File.ReadAllBytes(path), Json) ?? new FetchState();
    }
}

public sealed record HttpGetResult(int Status, byte[]? Body);

/// <summary>One HTTPS GET. Injected so tests can drive every answer without a network.</summary>
public interface IHttpGetter
{
    Task<HttpGetResult> GetAsync(string url, string userAgent, long maxBytes, CancellationToken ct);
}

public sealed class StopQueryingException(string message) : Exception(message);

/// <summary>
/// Downloads the raw CSV files while honouring CelesTrak's usage policy (Fetcher.kt, same rules):
/// <list type="bullet">
/// <item>at most one download per file per update interval (GP 2 h, SATCAT 12 h), remembered on disk;</item>
/// <item>gzip transfer;</item>
/// <item>any answer other than HTTP 200 stops ALL further queries in this run: 5xx or a network error, no
/// requests for 15 minutes; 403, none for 2 hours; 301/404 and the rest, none until a person clears
/// needsHuman in the state file (retrying cannot fix them). So the server can never pile up the errors that
/// get an address blocked;</item>
/// <item>only one run at a time (an exclusive lock file), even across instances sharing the data folder.</item>
/// </list>
/// </summary>
public sealed class Fetcher(
    IngestOptions options,
    string workDir,
    IHttpGetter http,
    TimeProvider? time = null,
    Func<double>? random = null,
    Action<string>? log = null)
{
    public sealed record Fetched(string Kind, string Group, string FilePath, DateTimeOffset RetrievedAt, string Url, bool Fresh);

    private readonly TimeProvider _time = time ?? TimeProvider.System;
    private readonly Func<double> _random = random ?? Random.Shared.NextDouble;
    private readonly Action<string> _log = log ?? (_ => { });

    public string StatePath => Path.Combine(workDir, "state.json");

    public async Task<IReadOnlyList<Fetched>> FetchAllAsync(CancellationToken ct)
    {
        if (options.InvalidGroups is { Count: > 0 } bad)
        {
            throw new StopQueryingException($"Not a CelesTrak group name: {string.Join(", ", bad)} (Catalog:CelesTrak:Groups). No request sent.");
        }
        Directory.CreateDirectory(workDir);
        FileStream lockFile;
        try
        {
            lockFile = new FileStream(Path.Combine(workDir, ".lock"), FileMode.OpenOrCreate, FileAccess.ReadWrite, FileShare.None);
        }
        catch (IOException)
        {
            throw new StopQueryingException($"Another run holds the lock in {workDir}; not starting a second one.");
        }
        using (lockFile)
        {
            var state = FetchState.Load(StatePath);
            if (state.NeedsHuman is { } why)
            {
                throw new StopQueryingException($"Stopped earlier and needs a person to look first: {why} (clear needsHuman in {StatePath})");
            }
            if (state.BlockedUntil is { } until && JavaFormat.TryParseInstant(until, out var untilAt) && _time.GetUtcNow() < untilAt)
            {
                throw new StopQueryingException($"Backing off until {until} after an earlier error; no request sent.");
            }
            if (options.StartJitterSeconds > 0)
            {
                await Task.Delay(TimeSpan.FromMilliseconds(_random() * options.StartJitterSeconds * 1000), _time, ct);
            }

            var results = new List<Fetched>();
            foreach (var group in options.EffectiveGroups)
            {
                foreach (var (kind, template, minInterval) in new[]
                         {
                             ("gp", options.GpUrlTemplate, options.GpMinIntervalMinutes),
                             ("satcat", options.SatcatUrlTemplate, options.SatcatMinIntervalMinutes),
                         })
                {
                    var url = template.Replace("{group}", group, StringComparison.Ordinal);
                    var key = $"{kind}:{group}";
                    state.Resources.TryGetValue(key, out var prev);
                    var prevFile = prev?.File is { } rel ? Path.Combine(workDir, rel) : null;
                    DateTimeOffset prevAt = default;
                    var hasPrevAt = prev?.LastFetchedAt is { } at0 && JavaFormat.TryParseInstant(at0, out prevAt);
                    if (hasPrevAt && prevFile is not null && File.Exists(prevFile) &&
                        _time.GetUtcNow() - prevAt < TimeSpan.FromMinutes(minInterval))
                    {
                        _log($"reuse  {key} (fetched {prev!.LastFetchedAt}, interval {minInterval}m)");
                        results.Add(new Fetched(kind, group, prevFile, prevAt, url, Fresh: false));
                        continue;
                    }

                    var at = _time.GetUtcNow();
                    HttpGetResult r;
                    try
                    {
                        r = await http.GetAsync(url, options.UserAgent, options.MaxBytesPerFile, ct);
                    }
                    catch (Exception e) when (!ct.IsCancellationRequested && e is IOException or HttpRequestException or TaskCanceledException)
                    {
                        state.BlockedUntil = JavaFormat.Instant(at.AddMinutes(15));
                        Save(state);
                        throw new StopQueryingException($"Network error for {url}: {e.Message}. Stopped; next attempt after {state.BlockedUntil}.");
                    }
                    if (r.Status != 200 || r.Body is null)
                    {
                        if (r.Status is >= 500 and <= 599) state.BlockedUntil = JavaFormat.Instant(at.AddMinutes(15));
                        else if (r.Status == 403) state.BlockedUntil = JavaFormat.Instant(at.AddHours(2));
                        else state.NeedsHuman = $"HTTP {r.Status} for {url} at {JavaFormat.Instant(at)}";
                        state.Resources[key] = new ResourceState { Url = url, LastFetchedAt = prev?.LastFetchedAt, LastStatus = r.Status, File = prev?.File };
                        Save(state);
                        throw new StopQueryingException($"HTTP {r.Status} for {url}. All queries stopped for this run (CelesTrak policy). State: {StatePath}");
                    }
                    var relPath = $"raw/{kind}-{group}.csv";
                    var file = Path.Combine(workDir, relPath);
                    Directory.CreateDirectory(Path.GetDirectoryName(file)!);
                    SnapshotPublisher.WriteAtomically(file, r.Body);
                    state.Resources[key] = new ResourceState { Url = url, LastFetchedAt = JavaFormat.Instant(at), LastStatus = 200, File = relPath };
                    Save(state);
                    _log($"fetch  {key} {r.Body.Length} bytes");
                    results.Add(new Fetched(kind, group, file, at, url, Fresh: true));
                }
            }
            return results;
        }
    }

    private void Save(FetchState s) => SnapshotPublisher.WriteAtomically(StatePath, JsonSerializer.SerializeToUtf8Bytes(s, FetchState.Json));
}

/// <summary>
/// HTTPS GET with gzip transfer, no redirects (a 301 is reported, not followed), a size cap and a check that
/// the whole body arrived (UrlHttp in Fetcher.kt).
/// </summary>
public sealed class HttpClientGetter(Func<HttpClient> client) : IHttpGetter
{
    /// <summary>The handler this getter expects: no automatic redirects or decompression.</summary>
    public static SocketsHttpHandler CreateHandler() => new()
    {
        AllowAutoRedirect = false,
        AutomaticDecompression = DecompressionMethods.None,
        ConnectTimeout = TimeSpan.FromSeconds(30),
        PooledConnectionLifetime = TimeSpan.FromMinutes(10),
        UseCookies = false,
    };

    public async Task<HttpGetResult> GetAsync(string url, string userAgent, long maxBytes, CancellationToken ct)
    {
        var uri = new Uri(url);
        if (uri.Scheme != Uri.UriSchemeHttps) throw new ArgumentException($"only https URLs are fetched: {url}");
        using var request = new HttpRequestMessage(HttpMethod.Get, uri);
        request.Headers.TryAddWithoutValidation("User-Agent", userAgent);
        request.Headers.TryAddWithoutValidation("Accept-Encoding", "gzip");
        using var response = await client().SendAsync(request, HttpCompletionOption.ResponseHeadersRead, ct);
        var status = (int)response.StatusCode;
        if (status != 200) return new HttpGetResult(status, null);
        var declared = response.Content.Headers.ContentLength;
        await using var stream = await response.Content.ReadAsStreamAsync(ct);
        var raw = await ReadLimited(stream, maxBytes + 1, ct);
        if (declared is { } d && raw.LongLength != d) throw new IOException($"incomplete body: {raw.Length} of {d} bytes");
        var gzip = response.Content.Headers.ContentEncoding.Any(e => string.Equals(e, "gzip", StringComparison.OrdinalIgnoreCase));
        var body = gzip ? await ReadLimited(new GZipStream(new MemoryStream(raw), CompressionMode.Decompress), maxBytes + 1, ct) : raw;
        if (body.LongLength > maxBytes) throw new IOException($"body larger than {maxBytes} bytes");
        return new HttpGetResult(200, body);
    }

    private static async Task<byte[]> ReadLimited(Stream s, long limit, CancellationToken ct)
    {
        using var ms = new MemoryStream();
        var buffer = new byte[81920];
        int n;
        while ((n = await s.ReadAsync(buffer, ct)) > 0)
        {
            ms.Write(buffer, 0, n);
            if (ms.Length >= limit) break;
        }
        return ms.ToArray();
    }
}
