using ArkSpaceTrace.Catalog;

namespace ArkSpaceTrace.CatalogServer.Services;

/// <summary>The "Catalog" configuration section (README.md, "Configuration").</summary>
public sealed class CatalogOptions
{
    public const string Section = "Catalog";

    /// <summary>Runs the background refresh. Off in tests.</summary>
    public bool Enabled { get; set; } = true;

    /// <summary>
    /// Where snapshots and fetch state live. Empty: on Azure App Service /home/data/ark-space-trace-catalog
    /// (persistent, shared by instances), elsewhere a folder in the user's local application data.
    /// </summary>
    public string? DataPath { get; set; }

    /// <summary>"celestrak" (live) or "folder" (local CSV files, never the network).</summary>
    public string Source { get; set; } = "celestrak";

    /// <summary>For Source = folder: a folder of gp-&lt;group&gt;.csv / satcat-&lt;group&gt;.csv files.</summary>
    public string? SourceFolder { get; set; }

    public int RefreshIntervalMinutes { get; set; } = 360;

    /// <summary>Delay after start-up before the first run.</summary>
    public int StartDelaySeconds { get; set; } = 20;

    /// <summary>Payloads kept beside the current one, for devices that read the previous manifest.</summary>
    public int KeepPayloads { get; set; } = 3;

    /// <summary>A new snapshot with fewer records than this fraction of the last one is refused.</summary>
    public double MinRecordFractionOfPrevious { get; set; } = 0.5;

    /// <summary>A file with more unreadable rows than this fraction is refused.</summary>
    public double MaxBadRowFraction { get; set; } = 0.01;

    /// <summary>Written into each manifest: the oldest app versionCode that may install it.</summary>
    public int MinAppVersionCode { get; set; } = 1;

    public IngestOptions CelesTrak { get; set; } = new();
}

/// <summary>Resolved folders under the data path.</summary>
public sealed class CatalogPaths
{
    public CatalogPaths(Microsoft.Extensions.Options.IOptions<CatalogOptions> options, IHostEnvironment env)
    {
        var configured = options.Value.DataPath;
        Root = string.IsNullOrWhiteSpace(configured)
            ? DefaultRoot()
            : Path.GetFullPath(configured, env.ContentRootPath);
        Public = Path.Combine(Root, "public");
        Work = Path.Combine(Root, "work");
        SourceFolder = string.IsNullOrWhiteSpace(options.Value.SourceFolder)
            ? null
            : Path.GetFullPath(options.Value.SourceFolder, env.ContentRootPath);
    }

    /// <summary>The data folder: public/ (served) and work/ (fetch state and raw files).</summary>
    public string Root { get; }

    /// <summary>manifest.json and catalog-*.json.gz, served under /catalog/.</summary>
    public string Public { get; }

    /// <summary>state.json, .lock, raw/*.csv.</summary>
    public string Work { get; }

    public string? SourceFolder { get; }

    private static string DefaultRoot()
    {
        if (Environment.GetEnvironmentVariable("WEBSITE_SITE_NAME") is { Length: > 0 })
        {
            // Azure App Service: /home is persistent storage, kept across restarts and shared by instances.
            var home = OperatingSystem.IsWindows() ? Environment.GetEnvironmentVariable("HOME") ?? @"D:\home" : "/home";
            return Path.Combine(home, "data", "ark-space-trace-catalog");
        }
        return Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData, Environment.SpecialFolderOption.Create),
            "ark-space-trace-catalog");
    }
}
