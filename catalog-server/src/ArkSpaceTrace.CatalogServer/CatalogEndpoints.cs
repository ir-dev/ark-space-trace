using System.Globalization;
using ArkSpaceTrace.Catalog;
using ArkSpaceTrace.CatalogServer.Services;
using Microsoft.Net.Http.Headers;

namespace ArkSpaceTrace.CatalogServer;

/// <summary>
/// The snapshot endpoint the app reads (Snapshot.kt, "The static snapshot contract"):
/// <c>GET {base}/manifest.json</c>, then <c>GET {base}/{manifest.payload.path}</c>, with base = https://host/catalog.
/// The payload is sent as the gzip file it is, with no Content-Encoding: the app checks the SHA-256 of the
/// compressed bytes, so nothing between here and the app may unpack it.
/// </summary>
public static class CatalogEndpoints
{
    public const string BasePath = "/catalog";
    public const string RateLimitPolicy = "catalog";
    private static readonly string[] GetAndHead = [HttpMethods.Get, HttpMethods.Head];

    public static IEndpointRouteBuilder MapCatalogEndpoints(this IEndpointRouteBuilder app, ServerOptions server)
    {
        var manifestCacheControl = $"public, max-age={server.Cache.EffectiveManifestMaxAgeSeconds.ToString(CultureInfo.InvariantCulture)}";
        var retryAfter = server.Cache.EffectiveNotReadyRetryAfterSeconds.ToString(CultureInfo.InvariantCulture);

        app.MapMethods($"{BasePath}/manifest.json", GetAndHead, (HttpContext http, SnapshotHost host) =>
        {
            var current = host.Current;
            if (current is null)
            {
                http.Response.Headers.CacheControl = "no-store";
                http.Response.Headers.RetryAfter = retryAfter;
                return Results.Problem("No snapshot is available yet.", statusCode: StatusCodes.Status503ServiceUnavailable);
            }
            // Short by default: a new snapshot reaches devices within minutes, and a device asks once a day anyway.
            http.Response.Headers.CacheControl = manifestCacheControl;
            return Results.Bytes(current.ManifestBytes, "application/json",
                entityTag: new EntityTagHeaderValue(current.ETag), lastModified: current.LoadedAt);
        }).RequireRateLimiting(RateLimitPolicy);

        app.MapMethods($"{BasePath}/{{file}}", GetAndHead, (string file, HttpContext http, SnapshotHost host) =>
        {
            // Only content-named payload files, never a path: the name says what is inside, so it never changes,
            // and a year of caching is always right (not configurable for that reason).
            if (!SnapshotPublisher.PayloadName().IsMatch(file)) return Results.NotFound();
            var path = Path.Combine(host.PublicFolder, file);
            if (!File.Exists(path)) return Results.NotFound();
            http.Response.Headers.CacheControl = "public, max-age=31536000, immutable";
            return Results.File(path, "application/gzip", entityTag: new EntityTagHeaderValue("\"" + file[8..24] + "\""));
        }).RequireRateLimiting(RateLimitPolicy);

        if (server.EffectiveHealthCheckPath is { } healthPath)
        {
            app.MapGet(healthPath, (SnapshotHost host, HttpContext http) =>
            {
                http.Response.Headers.CacheControl = "no-store";
                // Healthy while the process runs, even before the first snapshot: App Service must not restart
                // the instance while the first download is still under way.
                return Results.Json(new { status = "ok", snapshot = host.Current?.Manifest.SnapshotId });
            });
        }
        return app;
    }
}
