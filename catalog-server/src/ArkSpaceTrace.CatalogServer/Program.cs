using ArkSpaceTrace.Catalog;
using ArkSpaceTrace.CatalogServer;
using ArkSpaceTrace.CatalogServer.Services;
using Microsoft.Extensions.Options;

// Ark Space Trace server (README.md): the app's website (wwwroot: landing page, privacy policy, help) and its
// catalogue. It fetches the catalogue from CelesTrak on a schedule, builds snapshots the app installs
// unchanged, and serves them under /catalog, with a status page at /catalog. Public and read-only: no
// sign-in, no admin actions, no cookies, no analytics.
var builder = WebApplication.CreateBuilder(args);

builder.Services.Configure<CatalogOptions>(builder.Configuration.GetSection(CatalogOptions.Section));
builder.Services.AddSingleton(TimeProvider.System);
builder.Services.AddSingleton<CatalogPaths>();
builder.Services.AddSingleton<SnapshotHost>();
builder.Services.AddSingleton<RefreshStatus>();
builder.Services.AddHttpClient("celestrak", c => c.Timeout = TimeSpan.FromMinutes(3))
    .ConfigurePrimaryHttpMessageHandler(HttpClientGetter.CreateHandler);
builder.Services.AddSingleton<IHttpGetter>(sp =>
{
    var factory = sp.GetRequiredService<IHttpClientFactory>();
    return new HttpClientGetter(() => factory.CreateClient("celestrak"));
});
builder.Services.AddSingleton<ICatalogSource>(sp =>
    string.Equals(sp.GetRequiredService<IOptions<CatalogOptions>>().Value.Source, "folder", StringComparison.OrdinalIgnoreCase)
        ? ActivatorUtilities.CreateInstance<FolderSource>(sp)
        : ActivatorUtilities.CreateInstance<CelestrakSource>(sp));
builder.Services.AddSingleton<CatalogRefresher>();
builder.Services.AddHostedService<CatalogRefreshService>();
builder.Services.AddControllersWithViews();

var app = builder.Build();

var paths = app.Services.GetRequiredService<CatalogPaths>();
app.Logger.LogInformation("Data folder {Root}; gzip: {Gzip}", paths.Root, Gzip.Implementation);
app.Services.GetRequiredService<SnapshotHost>().LoadFromDisk();

app.Use(async (context, next) =>
{
    var headers = context.Response.Headers;
    headers.XContentTypeOptions = "nosniff";
    headers["Referrer-Policy"] = "no-referrer";
    headers.XFrameOptions = "DENY";
    // Everything comes from this server: the website's stylesheet, fonts, pictures and video. No scripts at all.
    headers.ContentSecurityPolicy = "default-src 'none'; style-src 'self'; img-src 'self'; font-src 'self'; media-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'";
    await next();
});
// The website (wwwroot): landing page at /, then /privacy.html and /support.html, which the app and the Play
// listing link to. Pages are revalidated on every visit; pictures, fonts and the video are kept for a day.
app.UseDefaultFiles();
app.UseStaticFiles(new StaticFileOptions
{
    OnPrepareResponse = ctx => ctx.Context.Response.Headers.CacheControl =
        ctx.File.Name.EndsWith(".html", StringComparison.OrdinalIgnoreCase) ? "no-cache" : "public, max-age=86400",
});
app.UseRouting();
app.MapCatalogEndpoints();
app.MapControllers();

app.Run();

/// <summary>Visible to the tests (WebApplicationFactory).</summary>
public partial class Program;
