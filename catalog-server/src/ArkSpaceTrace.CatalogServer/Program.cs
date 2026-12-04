using System.Globalization;
using System.Threading.RateLimiting;
using ArkSpaceTrace.Catalog;
using ArkSpaceTrace.CatalogServer;
using ArkSpaceTrace.CatalogServer.Services;
using Microsoft.AspNetCore.RateLimiting;
using Microsoft.AspNetCore.Server.Kestrel.Core;
using Microsoft.Extensions.Options;

// Ark Space Trace server (README.md): the app's website (wwwroot: landing page, privacy policy, help) and its
// catalogue. It fetches the catalogue from CelesTrak on a schedule, builds snapshots the app installs
// unchanged, and serves them under /catalog, with a status page at /catalog. Public and read-only: no
// sign-in, no admin actions, no cookies, no analytics. The admin configures it with the "Catalog" and "Server"
// sections (README.md, "Configuration"), in appsettings.Local.json or as environment variables.
var builder = WebApplication.CreateBuilder(args);
SiteConfiguration.AddLocalSettings(builder.Configuration);

builder.Services.Configure<CatalogOptions>(builder.Configuration.GetSection(CatalogOptions.Section));
builder.Services.Configure<ServerOptions>(builder.Configuration.GetSection(ServerOptions.Section));
builder.Services.AddOptions<KestrelServerOptions>()
    .Configure<IOptions<ServerOptions>>((kestrel, server) => kestrel.AddServerHeader = !server.Value.Headers.RemoveServerHeader);
builder.Services.AddSingleton(TimeProvider.System);
builder.Services.AddSingleton<CatalogPaths>();
builder.Services.AddSingleton<SnapshotHost>();
builder.Services.AddSingleton<RefreshStatus>();
builder.Services.AddSingleton<KeepAliveStatus>();
builder.Services.AddSingleton<ConfigurationReport>();
builder.Services.AddHttpClient("celestrak")
    .ConfigureHttpClient((sp, c) =>
        c.Timeout = TimeSpan.FromSeconds(sp.GetRequiredService<IOptions<CatalogOptions>>().Value.CelesTrak.EffectiveTimeoutSeconds))
    .ConfigurePrimaryHttpMessageHandler(HttpClientGetter.CreateHandler);
builder.Services.AddHttpClient(KeepAliveService.ClientName, c =>
{
    c.Timeout = TimeSpan.FromSeconds(KeepAliveService.TimeoutSeconds);
    c.DefaultRequestHeaders.UserAgent.ParseAdd("ArkSpaceTrace-keepalive/1.0");
});
builder.Services.AddSingleton<IHttpGetter>(sp =>
{
    var factory = sp.GetRequiredService<IHttpClientFactory>();
    return new HttpClientGetter(() => factory.CreateClient("celestrak"));
});
builder.Services.AddSingleton<ICatalogSource>(sp =>
    sp.GetRequiredService<IOptions<CatalogOptions>>().Value.UsesFolderSource
        ? ActivatorUtilities.CreateInstance<FolderSource>(sp)
        : ActivatorUtilities.CreateInstance<CelestrakSource>(sp));
builder.Services.AddSingleton<CatalogRefresher>();
builder.Services.AddHostedService<CatalogRefreshService>();
builder.Services.AddHostedService<KeepAliveService>();
builder.Services.AddRateLimiter(o =>
{
    o.RejectionStatusCode = StatusCodes.Status429TooManyRequests;
    o.AddPolicy(CatalogEndpoints.RateLimitPolicy, context =>
    {
        var limit = context.RequestServices.GetRequiredService<IOptions<ServerOptions>>().Value.RateLimit;
        if (!limit.Enabled) return RateLimitPartition.GetNoLimiter("");
        // The client address is only a key in memory, dropped once its window is over; never written or logged.
        return RateLimitPartition.GetFixedWindowLimiter(context.Connection.RemoteIpAddress?.ToString() ?? "", _ => new FixedWindowRateLimiterOptions
        {
            PermitLimit = limit.EffectivePermitLimit,
            Window = TimeSpan.FromSeconds(limit.EffectiveWindowSeconds),
            QueueLimit = 0,
        });
    });
    o.OnRejected = (context, _) =>
    {
        var headers = context.HttpContext.Response.Headers;
        headers.CacheControl = "no-store";
        if (context.Lease.TryGetMetadata(MetadataName.RetryAfter, out var after))
        {
            headers.RetryAfter = Math.Max(1, (int)Math.Ceiling(after.TotalSeconds)).ToString(CultureInfo.InvariantCulture);
        }
        return ValueTask.CompletedTask;
    };
});
builder.Services.AddControllersWithViews();

var app = builder.Build();

var server = app.Services.GetRequiredService<IOptions<ServerOptions>>().Value;
var paths = app.Services.GetRequiredService<CatalogPaths>();
var report = app.Services.GetRequiredService<ConfigurationReport>();
app.Logger.LogInformation("Data folder {Root} ({How}); gzip: {Gzip}", paths.Root, paths.DataFolder.How, Gzip.Implementation);
foreach (var problem in report.Problems) app.Logger.LogWarning("Configuration: {Problem}", problem);
foreach (var note in report.Notes) app.Logger.LogInformation("Configuration: {Note}", note);
app.Services.GetRequiredService<SnapshotHost>().LoadFromDisk();

var csp = server.Headers.EffectiveContentSecurityPolicy;
var hsts = server.Headers.EffectiveHstsMaxAgeSeconds;
var customHeaders = server.Headers.EffectiveCustom.ToList();
app.Use(async (context, next) =>
{
    var headers = context.Response.Headers;
    headers.XContentTypeOptions = "nosniff";
    headers["Referrer-Policy"] = "no-referrer";
    headers.XFrameOptions = "DENY";
    // By default everything comes from this server: the website's stylesheet, fonts, pictures and video. No scripts.
    if (csp is not null) headers.ContentSecurityPolicy = csp;
    if (hsts > 0 && context.Request.IsHttps) headers.StrictTransportSecurity = $"max-age={hsts.ToString(CultureInfo.InvariantCulture)}";
    foreach (var (name, value) in customHeaders)
    {
        if (value.Length == 0) headers.Remove(name);
        else headers[name] = value;
    }
    await next();
});
// The website (wwwroot): landing page at /, then /privacy.html and /support.html, which the app and the Play
// listing link to. Pages are revalidated on every visit; pictures, fonts and the video are kept for
// Server:Cache:WebsiteAssetsMaxAgeSeconds (a day).
var assetsCacheControl = $"public, max-age={server.Cache.EffectiveWebsiteAssetsMaxAgeSeconds.ToString(CultureInfo.InvariantCulture)}";
app.UseDefaultFiles();
app.UseStaticFiles(new StaticFileOptions
{
    OnPrepareResponse = ctx => ctx.Context.Response.Headers.CacheControl =
        ctx.File.Name.EndsWith(".html", StringComparison.OrdinalIgnoreCase) ? "no-cache" : assetsCacheControl,
});
app.UseRouting();
app.UseRateLimiter();
app.MapCatalogEndpoints(server);
app.MapControllers();

app.Run();

/// <summary>Visible to the tests (WebApplicationFactory).</summary>
public partial class Program;
