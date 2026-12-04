using ArkSpaceTrace.Catalog;
using ArkSpaceTrace.CatalogServer.Services;
using Microsoft.AspNetCore.Mvc;
using Microsoft.Extensions.Options;

namespace ArkSpaceTrace.CatalogServer.Controllers;

/// <summary>
/// The public, read-only status page of the catalogue, at /catalog (the base address the app downloads from).
/// The website itself is static, in wwwroot, with its landing page at /. No forms, no actions, no cookies.
/// </summary>
public sealed class StatusController(
    SnapshotHost host,
    RefreshStatus status,
    ICatalogSource source,
    CatalogPaths paths,
    IOptions<CatalogOptions> options) : Controller
{
    [HttpGet(CatalogEndpoints.BasePath)]
    public IActionResult Index()
    {
        FetchState? fetch = null;
        string? fetchProblem = null;
        try
        {
            var statePath = Path.Combine(paths.Work, "state.json");
            if (System.IO.File.Exists(statePath)) fetch = FetchState.Load(statePath);
        }
        catch (Exception e) when (e is IOException or System.Text.Json.JsonException)
        {
            fetchProblem = e.Message;
        }
        Response.Headers.CacheControl = "no-store";
        return View(new StatusViewModel(host.Current, host.LastLoadProblem, status, fetch, fetchProblem,
            source.Description, options.Value, Gzip.Implementation));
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
    string Compressor)
{
    public static string Size(long bytes) => bytes switch
    {
        >= 1024 * 1024 => $"{bytes / 1024.0 / 1024.0:0.0} MB",
        >= 1024 => $"{bytes / 1024.0:0} KB",
        _ => $"{bytes} bytes",
    };

    public static string When(DateTimeOffset? at) => at is null ? "not yet" : at.Value.UtcDateTime.ToString("yyyy-MM-dd HH:mm 'UTC'");
}
