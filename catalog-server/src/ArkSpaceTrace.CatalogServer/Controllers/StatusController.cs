using ArkSpaceTrace.Catalog;
using ArkSpaceTrace.CatalogServer.Services;
using Microsoft.AspNetCore.Mvc;
using Microsoft.AspNetCore.RateLimiting;
using Microsoft.Extensions.Options;

namespace ArkSpaceTrace.CatalogServer.Controllers;

/// <summary>
/// The public, read-only status page of the catalogue, at /catalog (the base address the app downloads from).
/// The website itself is static, in wwwroot, with its landing page at /. No forms, no actions, no cookies.
/// Server:StatusPage turns it off, or hides the diagnostics (configuration, data folder, error text).
/// </summary>
public sealed class StatusController(
    SnapshotHost host,
    RefreshStatus status,
    ICatalogSource source,
    CatalogPaths paths,
    IOptions<CatalogOptions> options,
    IOptions<ServerOptions> server,
    ConfigurationReport report,
    KeepAliveStatus keepAlive) : Controller
{
    [HttpGet(CatalogEndpoints.BasePath)]
    [EnableRateLimiting(CatalogEndpoints.RateLimitPolicy)]
    public IActionResult Index()
    {
        if (!server.Value.StatusPage.Enabled) return NotFound();
        FetchState? fetch = null;
        string? fetchProblem = null;
        try
        {
            var statePath = Path.Combine(paths.Work, "state.json");
            if (System.IO.File.Exists(statePath)) fetch = FetchState.Load(statePath);
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException or System.Text.Json.JsonException)
        {
            fetchProblem = e.Message;
        }
        Response.Headers.CacheControl = "no-store";
        return View(new StatusViewModel(host.Current, host.LastLoadProblem, status, fetch, fetchProblem,
            source.Description, options.Value, Gzip.Implementation, server.Value, report, paths.DataFolder, keepAlive));
    }
}

public sealed record StatusViewModel(
    CurrentSnapshot? Current,
    string? LoadProblem,
    RefreshStatus Refresh,
    FetchState? Fetch,
    string? FetchProblem,
    string SourceDescription,
    CatalogOptions Options,
    string Compressor,
    ServerOptions Server,
    ConfigurationReport Report,
    DataFolderChoice DataFolder,
    KeepAliveStatus KeepAlive)
{
    public const string SeeTheLog = "Details are in the server log.";

    public bool ShowDiagnostics => Server.StatusPage.ShowDiagnostics;

    /// <summary>Error text as it is with diagnostics on; otherwise a pointer to the log, since it can name folders.</summary>
    public string Detail(string? text) =>
        text is null ? "" : ShowDiagnostics || text == SnapshotHost.NothingPublished ? text : SeeTheLog;

    /// <summary>The last run's message. Published and unchanged runs only report counts and ids, so they always show.</summary>
    public string RefreshMessage =>
        Refresh.Message is null ? "" : Refresh.Outcome is "published" or "unchanged" ? Refresh.Message : Detail(Refresh.Message);

    public static string Size(long bytes) => bytes switch
    {
        >= 1024 * 1024 => $"{bytes / 1024.0 / 1024.0:0.0} MB",
        >= 1024 => $"{bytes / 1024.0:0} KB",
        _ => $"{bytes} bytes",
    };

    public static string When(DateTimeOffset? at) => at is null ? "not yet" : at.Value.UtcDateTime.ToString("yyyy-MM-dd HH:mm 'UTC'");

    public static string Seconds(int s) => s switch
    {
        0 => "0 (always revalidated)",
        _ when s % 86_400 == 0 => $"{s / 86_400} day{(s == 86_400 ? "" : "s")}",
        _ when s % 3_600 == 0 => $"{s / 3_600} h",
        _ when s % 60 == 0 => $"{s / 60} min",
        _ => $"{s} s",
    };

    public string KeepAliveSummary => Server.KeepAlive.EffectiveUrl is not { } url ? "off"
        : $"{url} every {Server.KeepAlive.EffectiveIntervalMinutes} min; last request: {When(KeepAlive.LastAt)}" +
          (KeepAlive.LastResult is { } result ? $", {result}" : "");

    public bool KeepAliveFailing => Server.KeepAlive.EffectiveUrl is not null && KeepAlive.LastOk == false;

    public string HostDescription => ConfigurationReport.Host switch
    {
        ConfigurationReport.HostKind.AppService => "Azure App Service",
        ConfigurationReport.HostKind.Iis => "IIS",
        _ => "Kestrel (no IIS or App Service detected)",
    };
}
