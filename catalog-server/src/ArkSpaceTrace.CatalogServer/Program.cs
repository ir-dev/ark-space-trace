using ArkSpaceTrace.Catalog;
using ArkSpaceTrace.CatalogServer;
using ArkSpaceTrace.CatalogServer.Services;
using Microsoft.Extensions.Options;

// Ark Space Trace catalogue server (README.md): fetches the catalogue from CelesTrak on a schedule, builds
// snapshots the app installs unchanged, and serves them under /catalog. Public and read-only: no sign-in,
// no admin actions, no cookies, no analytics.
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
    headers.ContentSecurityPolicy = "default-src 'none'; style-src 'self'; img-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'";
    await next();
});
app.UseStaticFiles();
app.UseRouting();
app.MapCatalogEndpoints();
app.MapControllers();

app.Run();

/// <summary>Visible to the tests (WebApplicationFactory).</summary>
public partial class Program;
