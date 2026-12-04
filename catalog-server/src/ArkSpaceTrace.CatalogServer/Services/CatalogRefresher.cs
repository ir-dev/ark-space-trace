using System.Text;
using System.Text.RegularExpressions;
using ArkSpaceTrace.Catalog;
using Microsoft.Extensions.Options;

namespace ArkSpaceTrace.CatalogServer.Services;

/// <summary>What a source returns: the input files, and whether any of them is new since the last build.</summary>
public sealed record SourceResult(bool AnyFresh, IReadOnlyList<RawInput> Inputs);

public interface ICatalogSource
{
    string Description { get; }
    Task<SourceResult> GetInputsAsync(CancellationToken ct);
}

/// <summary>Live CelesTrak, through the policy-keeping Fetcher.</summary>
public sealed class CelestrakSource(IOptions<CatalogOptions> options, CatalogPaths paths, IHttpGetter http,
    TimeProvider time, ILogger<CelestrakSource> logger) : ICatalogSource
{
    public string Description => $"CelesTrak, groups {string.Join(", ", options.Value.CelesTrak.EffectiveGroups)}";

    public async Task<SourceResult> GetInputsAsync(CancellationToken ct)
    {
        var fetcher = new Fetcher(options.Value.CelesTrak, paths.Work, http, time, log: m => logger.LogInformation("{Line}", m));
        var fetched = await fetcher.FetchAllAsync(ct);
        var inputs = fetched.Select(f => new RawInput(f.Kind, f.Group, Encoding.UTF8.GetString(File.ReadAllBytes(f.FilePath)), f.Url, f.RetrievedAt)).ToList();
        return new SourceResult(fetched.Any(f => f.Fresh), inputs);
    }
}

/// <summary>
/// Local CSV files (gp-&lt;group&gt;.csv, satcat-&lt;group&gt;.csv), for development and tests. Never touches the
/// network. New when nothing is served yet, or when a file changed after the snapshot being served was built.
/// </summary>
public sealed partial class FolderSource(CatalogPaths paths, SnapshotHost host) : ICatalogSource
{
    [GeneratedRegex(@"^(gp|satcat)-[a-z0-9-]+\.csv\z")]
    private static partial Regex InputName();

    public string Description => $"local folder {paths.SourceFolder}";

    public Task<SourceResult> GetInputsAsync(CancellationToken ct)
    {
        var folder = paths.SourceFolder ?? throw new StopQueryingException("Catalog:SourceFolder is not set.");
        if (!Directory.Exists(folder)) throw new StopQueryingException($"Catalog:SourceFolder {folder} does not exist.");
        var files = Directory.GetFiles(folder).Where(f => InputName().IsMatch(Path.GetFileName(f))).Order(StringComparer.Ordinal).ToList();
        var inputs = files.Select(f =>
        {
            var parts = Path.GetFileNameWithoutExtension(f).Split('-', 2);
            var url = (parts[0] == "gp" ? SnapshotJob.DefaultGpUrlTemplate : SnapshotJob.DefaultSatcatUrlTemplate)
                .Replace("{group}", parts[1], StringComparison.Ordinal);
            var mtime = DateTimeOffset.FromUnixTimeMilliseconds(new DateTimeOffset(File.GetLastWriteTimeUtc(f)).ToUnixTimeMilliseconds());
            return new RawInput(parts[0], parts[1], Encoding.UTF8.GetString(File.ReadAllBytes(f)), url, mtime);
        }).ToList();
        var current = host.Current;
        var builtAt = current is not null && JavaFormat.TryParseInstant(current.Manifest.GeneratedAt, out var g) ? g : (DateTimeOffset?)null;
        var fresh = builtAt is null || inputs.Any(i => i.RetrievedAt > builtAt);
        return Task.FromResult(new SourceResult(fresh, inputs));
    }
}

/// <summary>The last run, for the status page. Kept in memory; fetch history survives restarts in state.json.</summary>
public sealed class RefreshStatus
{
    private readonly Lock _gate = new();

    public DateTimeOffset? LastStartedAt { get; private set; }
    public DateTimeOffset? LastFinishedAt { get; private set; }
    /// <summary>published, unchanged, stopped, refused or failed.</summary>
    public string? Outcome { get; private set; }
    public string? Message { get; private set; }
    public DateTimeOffset? NextRunAt { get; set; }

    public void Started(DateTimeOffset at) { lock (_gate) { LastStartedAt = at; } }

    public void Finished(DateTimeOffset at, string outcome, string message)
    {
        lock (_gate) { LastFinishedAt = at; Outcome = outcome; Message = message; }
    }
}

/// <summary>
/// One refresh: get the inputs, and only if something is new, build, validate, publish and switch the served
/// snapshot. Any failure leaves the last good snapshot in place.
/// </summary>
public sealed class CatalogRefresher(
    ICatalogSource source,
    SnapshotHost host,
    CatalogPaths paths,
    RefreshStatus status,
    IOptions<CatalogOptions> options,
    TimeProvider time,
    ILogger<CatalogRefresher> logger)
{
    private readonly SemaphoreSlim _gate = new(1, 1);

    public async Task RunOnceAsync(CancellationToken ct)
    {
        if (!await _gate.WaitAsync(0, ct))
        {
            logger.LogInformation("A refresh is already running; this one is skipped.");
            return;
        }
        try
        {
            status.Started(time.GetUtcNow());
            var o = options.Value;
            var result = await source.GetInputsAsync(ct);
            if (!result.AnyFresh)
            {
                Finish("unchanged", host.ReloadIfChanged()
                    ? $"Nothing new to fetch; took {host.Current!.Manifest.SnapshotId}, published into the data folder meanwhile."
                    : "Nothing new since the last run; the snapshot was left as it is.");
                return;
            }
            // Whole seconds: the manifest reads "2026-12-04T10:00:00Z", like a scheduled job's.
            var now = time.GetUtcNow();
            var generatedAt = new DateTimeOffset(now.Ticks - now.Ticks % TimeSpan.TicksPerSecond, TimeSpan.Zero);
            var job = new SnapshotJob(EligibilityCheck.Check, m => logger.LogInformation("{Line}", m), o.MaxBadRowFraction, o.MinAppVersionCode);
            var (manifest, payload) = job.Build(result.Inputs, SnapshotKind.Production, generatedAt);
            new SnapshotPublisher(paths.Public, o.KeepPayloads, m => logger.LogInformation("{Line}", m))
                .Publish(manifest, payload, o.MinRecordFractionOfPrevious);
            if (!host.LoadFromDisk()) throw new InvalidOperationException($"The snapshot just published did not load: {host.LastLoadProblem}");
            Finish("published", $"Published {manifest.SnapshotId}: {manifest.Payload.RecordCount} objects, {manifest.Counts.Eligible} with orbits.");
        }
        catch (StopQueryingException e)
        {
            logger.LogWarning("Fetch stopped: {Reason}", e.Message);
            Finish("stopped", e.Message);
        }
        catch (BuildRefusedException e)
        {
            logger.LogWarning("Build refused, last good snapshot kept: {Reason}", e.Message);
            Finish("refused", e.Message);
        }
        catch (OperationCanceledException) when (ct.IsCancellationRequested)
        {
            throw;
        }
        catch (Exception e)
        {
            logger.LogError(e, "Refresh failed; last good snapshot kept");
            Finish("failed", e.Message);
        }
        finally
        {
            _gate.Release();
        }
    }

    private void Finish(string outcome, string message)
    {
        status.Finished(time.GetUtcNow(), outcome, message);
        logger.LogInformation("Refresh {Outcome}: {Message}", outcome, message);
    }
}

/// <summary>Runs <see cref="CatalogRefresher"/> after start-up and then on the configured interval.</summary>
public sealed class CatalogRefreshService(
    CatalogRefresher refresher,
    RefreshStatus status,
    IOptions<CatalogOptions> options,
    TimeProvider time,
    ILogger<CatalogRefreshService> logger) : BackgroundService
{
    protected override async Task ExecuteAsync(CancellationToken stoppingToken)
    {
        var o = options.Value;
        if (!o.Enabled)
        {
            logger.LogInformation("Background refresh is off (Catalog:Enabled = false).");
            return;
        }
        var interval = TimeSpan.FromMinutes(o.EffectiveRefreshIntervalMinutes);
        status.NextRunAt = time.GetUtcNow().AddSeconds(o.EffectiveStartDelaySeconds);
        try
        {
            await Task.Delay(TimeSpan.FromSeconds(o.EffectiveStartDelaySeconds), time, stoppingToken);
            while (!stoppingToken.IsCancellationRequested)
            {
                await refresher.RunOnceAsync(stoppingToken);
                status.NextRunAt = time.GetUtcNow().Add(interval);
                await Task.Delay(interval, time, stoppingToken);
            }
        }
        catch (OperationCanceledException) when (stoppingToken.IsCancellationRequested)
        {
            // shutting down
        }
    }
}
