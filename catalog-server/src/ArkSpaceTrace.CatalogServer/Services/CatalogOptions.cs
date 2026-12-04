using ArkSpaceTrace.Catalog;

namespace ArkSpaceTrace.CatalogServer.Services;

/// <summary>The "Catalog" configuration section (README.md, "Configuration").</summary>
public sealed class CatalogOptions
{
    public const string Section = "Catalog";

    /// <summary>Runs the background refresh. Off in tests.</summary>
    public bool Enabled { get; set; } = true;

    /// <summary>
    /// Where snapshots and fetch state live. Relative paths are taken from the content root, and %VARIABLES% are
    /// expanded. Empty: the first writable place of <see cref="CatalogPaths.DefaultCandidates"/>.
    /// </summary>
    public string? DataPath { get; set; }

    /// <summary>"celestrak" (live) or "folder" (local CSV files, never the network).</summary>
    public string Source { get; set; } = "celestrak";

    public bool UsesFolderSource => string.Equals(Source?.Trim(), "folder", StringComparison.OrdinalIgnoreCase);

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

    public const int MinRefreshIntervalMinutes = 5;

    public int EffectiveRefreshIntervalMinutes => Math.Max(MinRefreshIntervalMinutes, RefreshIntervalMinutes);

    public int EffectiveStartDelaySeconds => Math.Max(0, StartDelaySeconds);

    /// <summary>What the admin set that is not used as written, or that will stop or weaken a run.</summary>
    public IReadOnlyList<string> Problems()
    {
        var list = new List<string>();
        if (!UsesFolderSource && !string.Equals(Source?.Trim(), "celestrak", StringComparison.OrdinalIgnoreCase))
        {
            list.Add($"{Section}:Source is \"{Source}\"; it must be celestrak or folder, so celestrak is used.");
        }
        if (UsesFolderSource && string.IsNullOrWhiteSpace(SourceFolder))
        {
            list.Add($"{Section}:Source is folder but {Section}:SourceFolder is empty; every run stops.");
        }
        if (RefreshIntervalMinutes < MinRefreshIntervalMinutes)
        {
            list.Add($"{Section}:RefreshIntervalMinutes is {RefreshIntervalMinutes}; the minimum, {MinRefreshIntervalMinutes}, is used.");
        }
        if (StartDelaySeconds < 0) list.Add($"{Section}:StartDelaySeconds is {StartDelaySeconds}; 0 is used.");
        if (KeepPayloads < 2)
        {
            list.Add($"{Section}:KeepPayloads is {KeepPayloads}; with fewer than 2, a device that read the manifest just before a new " +
                     "snapshot was published finds its payload gone and tries again the next day.");
        }
        if (MinRecordFractionOfPrevious is < 0 or > 1) list.Add($"{Section}:MinRecordFractionOfPrevious is {MinRecordFractionOfPrevious}; it should be between 0 and 1.");
        if (MaxBadRowFraction is < 0 or > 1) list.Add($"{Section}:MaxBadRowFraction is {MaxBadRowFraction}; it should be between 0 and 1.");
        if (!UsesFolderSource && CelesTrak.InvalidGroups.Count > 0)
        {
            list.Add($"{Section}:CelesTrak:Groups has names CelesTrak cannot have ({string.Join(", ", CelesTrak.InvalidGroups)}); every run stops before any request.");
        }
        if (CelesTrak.TimeoutSeconds is < 10 or > 1800)
        {
            list.Add($"{Section}:CelesTrak:TimeoutSeconds is {CelesTrak.TimeoutSeconds}; it must be between 10 and 1800, so {CelesTrak.EffectiveTimeoutSeconds} is used.");
        }
        return list;
    }
}

/// <summary>A place the data folder may go, tried in order when Catalog:DataPath is empty.</summary>
public sealed record DataFolderCandidate(string Path, string How, bool Durable);

/// <summary>
/// Where the data folder is and how it was chosen. <see cref="Skipped"/> lists the places tried first and why
/// they could not be written; <see cref="Problem"/> is set when the folder in use cannot be written either.
/// </summary>
public sealed record DataFolderChoice(string Path, string How, bool Durable, IReadOnlyList<string> Skipped, string? Problem);

/// <summary>Resolved folders under the data path.</summary>
public sealed class CatalogPaths
{
    public const string FolderName = "ark-space-trace-catalog";

    public CatalogPaths(Microsoft.Extensions.Options.IOptions<CatalogOptions> options, IHostEnvironment env)
    {
        DataFolder = ChooseDataFolder(options.Value.DataPath, env.ContentRootPath, DefaultCandidates(env.ContentRootPath));
        Root = DataFolder.Path;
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

    /// <summary>How <see cref="Root"/> was chosen, for the status page and the start-up log.</summary>
    public DataFolderChoice DataFolder { get; }

    /// <summary>
    /// The configured folder if there is one: used as given, never swapped for another, so a mistake shows instead
    /// of data quietly landing elsewhere. Otherwise the first candidate the server can create and write a file
    /// in. If none can be written, the first candidate, with the problem stated.
    /// </summary>
    public static DataFolderChoice ChooseDataFolder(string? configured, string contentRoot, IReadOnlyList<DataFolderCandidate> candidates)
    {
        if (!string.IsNullOrWhiteSpace(configured))
        {
            var path = Path.GetFullPath(Environment.ExpandEnvironmentVariables(configured.Trim()), contentRoot);
            var problem = WriteProblem(path);
            return new DataFolderChoice(path, "Catalog:DataPath", Durable: true, [],
                problem is null ? null : $"Catalog:DataPath ({path}) cannot be written: {problem} Give the account the server runs as write access to it, or choose another folder.");
        }
        var skipped = new List<string>();
        foreach (var c in candidates)
        {
            var problem = WriteProblem(c.Path);
            if (problem is null) return new DataFolderChoice(c.Path, c.How, c.Durable, skipped, null);
            skipped.Add($"{c.Path}: {problem}");
        }
        var first = candidates[0];
        return new DataFolderChoice(first.Path, first.How, first.Durable, skipped,
            "No data folder could be written. Set Catalog:DataPath to a folder the account the server runs as can write to.");
    }

    /// <summary>
    /// App Service storage (on App Service only), then the account's local application data folder, then
    /// App_Data beside the server's files (IIS never serves App_Data), then the temporary folder.
    /// </summary>
    public static IReadOnlyList<DataFolderCandidate> DefaultCandidates(string contentRoot)
    {
        var list = new List<DataFolderCandidate>();
        if (Environment.GetEnvironmentVariable("WEBSITE_SITE_NAME") is { Length: > 0 })
        {
            // Azure App Service: /home is persistent storage, kept across restarts and shared by instances.
            var home = OperatingSystem.IsWindows() ? Environment.GetEnvironmentVariable("HOME") ?? @"D:\home" : "/home";
            list.Add(new DataFolderCandidate(Path.Combine(home, "data", FolderName), "App Service storage (/home)", Durable: true));
        }
        // Under IIS without a loaded user profile this is the system profile, which an app pool cannot write:
        // hence the candidates after it.
        var local = Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData, Environment.SpecialFolderOption.DoNotVerify);
        if (!string.IsNullOrWhiteSpace(local) && Path.IsPathFullyQualified(local))
        {
            list.Add(new DataFolderCandidate(Path.Combine(local, FolderName), "the local application data folder of the account the server runs as", Durable: true));
        }
        list.Add(new DataFolderCandidate(Path.Combine(contentRoot, "App_Data", FolderName), "App_Data beside the server's files", Durable: true));
        list.Add(new DataFolderCandidate(Path.Combine(Path.GetTempPath(), FolderName), "the temporary folder", Durable: false));
        return list;
    }

    /// <summary>Null if the folder exists (or can be made) and a file can be written and removed in it.</summary>
    public static string? WriteProblem(string folder)
    {
        try
        {
            Directory.CreateDirectory(folder);
            var probe = Path.Combine(folder, $".write-test-{Guid.NewGuid():N}");
            File.WriteAllBytes(probe, []);
            File.Delete(probe);
            return null;
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException or NotSupportedException or ArgumentException
                                       or System.Security.SecurityException)
        {
            return e.Message;
        }
    }
}
