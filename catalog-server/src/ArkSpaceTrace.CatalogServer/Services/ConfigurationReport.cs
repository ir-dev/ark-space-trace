using Microsoft.Extensions.Configuration.Json;
using Microsoft.Extensions.Options;

namespace ArkSpaceTrace.CatalogServer.Services;

/// <summary>Where the admin's settings come from, beyond what ASP.NET Core reads by itself.</summary>
public static class SiteConfiguration
{
    /// <summary>
    /// The admin's own settings, beside the server's files. The publish output never contains it, so a redeploy
    /// does not overwrite it, as it would appsettings.json and web.config.
    /// </summary>
    public const string LocalFileName = "appsettings.Local.json";

    /// <summary>
    /// Adds <see cref="LocalFileName"/> (optional) right after the last appsettings*.json source: it overrides
    /// appsettings.json and appsettings.{Environment}.json, and environment variables and the command line still
    /// override it.
    /// </summary>
    public static void AddLocalSettings(IConfigurationBuilder config)
    {
        var sources = config.Sources;
        var after = -1;
        for (var i = 0; i < sources.Count; i++)
        {
            if (sources[i] is JsonConfigurationSource { Path: { } path } && Path.GetFileName(path).StartsWith("appsettings", StringComparison.OrdinalIgnoreCase))
            {
                after = i;
            }
        }
        var local = new JsonConfigurationSource
        {
            Path = LocalFileName,
            Optional = true,
            ReloadOnChange = false,
            // The same folder as appsettings.json (the content root); null lets the builder supply its own.
            FileProvider = after >= 0 ? ((JsonConfigurationSource)sources[after]).FileProvider : null,
        };
        if (after < 0) sources.Add(local);
        else sources.Insert(after + 1, local);
    }
}

/// <summary>
/// What the admin should know about the configuration, worked out once at start-up: problems to fix (also
/// logged as warnings) and notes. Shown on the status page when Server:StatusPage:ShowDiagnostics is on.
/// </summary>
public sealed class ConfigurationReport
{
    public ConfigurationReport(IOptions<CatalogOptions> catalog, IOptions<ServerOptions> server, CatalogPaths paths, IHostEnvironment env)
    {
        var problems = new List<string>();
        var notes = new List<string>();
        var folder = paths.DataFolder;
        if (folder.Problem is not null)
        {
            problems.Add(folder.Problem);
        }
        else if (!folder.Durable)
        {
            problems.Add($"The data folder is in the temporary folder ({folder.Path}), which the system may empty. " +
                         "Set Catalog:DataPath to a lasting folder the account the server runs as can write to.");
        }
        problems.AddRange(catalog.Value.Problems());
        problems.AddRange(server.Value.Problems());
        if (Host == HostKind.Iis && catalog.Value.Enabled && server.Value.KeepAlive.EffectiveUrl is null)
        {
            notes.Add("Running under IIS. Unless the application pool's idle time-out is 0 (or its start mode is AlwaysRunning), " +
                      "IIS stops the server after 20 idle minutes, and the background refresh stops with it. If the pool cannot be " +
                      "changed, set Server:KeepAlive:Url to this site's health address, such as https://<host>/healthz.");
        }
        notes.AddRange(folder.Skipped.Select(s => $"Data folder not used: {s}"));

        Problems = problems;
        Notes = notes;
        EnvironmentName = env.EnvironmentName;
        LocalSettingsPath = Path.Combine(env.ContentRootPath, SiteConfiguration.LocalFileName);
        LocalSettingsInUse = File.Exists(LocalSettingsPath);
    }

    public IReadOnlyList<string> Problems { get; }
    public IReadOnlyList<string> Notes { get; }
    public string EnvironmentName { get; }
    public string LocalSettingsPath { get; }
    public bool LocalSettingsInUse { get; }

    public enum HostKind { AppService, Iis, Other }

    /// <summary>App Service sets WEBSITE_SITE_NAME; IIS sets APP_POOL_ID in each worker process.</summary>
    public static HostKind Host =>
        Environment.GetEnvironmentVariable("WEBSITE_SITE_NAME") is { Length: > 0 } ? HostKind.AppService
        : Environment.GetEnvironmentVariable("APP_POOL_ID") is { Length: > 0 } ? HostKind.Iis
        : HostKind.Other;
}
