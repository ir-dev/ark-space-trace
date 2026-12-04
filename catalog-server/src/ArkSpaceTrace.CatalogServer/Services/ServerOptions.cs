using System.Text.RegularExpressions;

namespace ArkSpaceTrace.CatalogServer.Services;

/// <summary>
/// The "Server" configuration section: how the site answers HTTP (README.md, "Configuration"). Every value has a
/// safe default. Out-of-range values are not fatal: the <c>Effective…</c> properties clamp them, and
/// <see cref="Problems"/> says what was changed, so the status page and the start-up log can tell the admin.
/// </summary>
public sealed class ServerOptions
{
    public const string Section = "Server";

    public const string DefaultHealthCheckPath = "/healthz";

    public HeaderOptions Headers { get; set; } = new();

    public CacheOptions Cache { get; set; } = new();

    public StatusPageOptions StatusPage { get; set; } = new();

    /// <summary>Path of the health endpoint, for App Service health checks and uptime monitors. Empty: no endpoint.</summary>
    public string HealthCheckPath { get; set; } = DefaultHealthCheckPath;

    public KeepAliveOptions KeepAlive { get; set; } = new();

    public RateLimitOptions RateLimit { get; set; } = new();

    private static readonly Regex PathShape = new(@"^/[A-Za-z0-9._~/-]*\z");

    /// <summary>The health path in use, or null when it is off. A malformed or clashing path falls back to the default.</summary>
    public string? EffectiveHealthCheckPath =>
        string.IsNullOrWhiteSpace(HealthCheckPath) ? null
        : HealthCheckPathProblem is null ? HealthCheckPath.Trim().TrimEnd('/')
        : DefaultHealthCheckPath;

    private string? HealthCheckPathProblem
    {
        get
        {
            var p = HealthCheckPath.Trim();
            if (!PathShape.IsMatch(p)) return "must start with / and use only letters, digits and . _ ~ / -";
            var normal = p.TrimEnd('/');
            if (normal.Length == 0) return "cannot be the website's home page";
            if (normal.Equals(CatalogEndpoints.BasePath, StringComparison.OrdinalIgnoreCase)
                || normal.StartsWith(CatalogEndpoints.BasePath + "/", StringComparison.OrdinalIgnoreCase))
            {
                return $"cannot be under {CatalogEndpoints.BasePath}, which the app and the status page use";
            }
            return null;
        }
    }

    /// <summary>What the admin set that is not used as written, one sentence each.</summary>
    public IReadOnlyList<string> Problems()
    {
        var list = new List<string>();
        void Range(string key, int value, int min, int max, int used)
        {
            if (value < min || value > max) list.Add($"{Section}:{key} is {value}; it must be between {min} and {max}, so {used} is used.");
        }

        Range("Headers:HstsMaxAgeSeconds", Headers.HstsMaxAgeSeconds, 0, HeaderOptions.MaxHsts, Headers.EffectiveHstsMaxAgeSeconds);
        foreach (var name in Headers.Custom.Keys.Where(k => !HeaderOptions.IsHeaderName(k)))
        {
            list.Add($"{Section}:Headers:Custom has \"{name}\", which is not a valid header name; it is not sent.");
        }
        foreach (var name in Headers.Custom.Keys.Where(HeaderOptions.IsReserved))
        {
            list.Add($"{Section}:Headers:Custom has \"{name}\", which the server sets per response; it is not sent.");
        }
        foreach (var (name, _) in Headers.Custom.Where(kv => !HeaderOptions.IsHeaderValue(kv.Value)))
        {
            list.Add($"{Section}:Headers:Custom has a value for \"{name}\" with control or non-ASCII characters; it is not sent.");
        }
        if (!HeaderOptions.IsHeaderValue(Headers.ContentSecurityPolicy))
        {
            list.Add($"{Section}:Headers:ContentSecurityPolicy has control or non-ASCII characters; the default policy is sent.");
        }
        Range("Cache:ManifestMaxAgeSeconds", Cache.ManifestMaxAgeSeconds, 0, CacheOptions.MaxManifest, Cache.EffectiveManifestMaxAgeSeconds);
        Range("Cache:NotReadyRetryAfterSeconds", Cache.NotReadyRetryAfterSeconds, 1, CacheOptions.MaxRetryAfter, Cache.EffectiveNotReadyRetryAfterSeconds);
        Range("Cache:WebsiteAssetsMaxAgeSeconds", Cache.WebsiteAssetsMaxAgeSeconds, 0, CacheOptions.MaxAssets, Cache.EffectiveWebsiteAssetsMaxAgeSeconds);
        if (!string.IsNullOrWhiteSpace(HealthCheckPath) && HealthCheckPathProblem is { } why)
        {
            list.Add($"{Section}:HealthCheckPath \"{HealthCheckPath}\" {why}; {DefaultHealthCheckPath} is used.");
        }
        if (!string.IsNullOrWhiteSpace(KeepAlive.Url) && KeepAlive.EffectiveUrl is null)
        {
            list.Add($"{Section}:KeepAlive:Url \"{KeepAlive.Url}\" is not an absolute http:// or https:// address; keep-alive is off.");
        }
        Range("KeepAlive:IntervalMinutes", KeepAlive.IntervalMinutes, 1, KeepAliveOptions.MaxInterval, KeepAlive.EffectiveIntervalMinutes);
        Range("RateLimit:PermitLimit", RateLimit.PermitLimit, 1, RateLimitOptions.MaxPermits, RateLimit.EffectivePermitLimit);
        Range("RateLimit:WindowSeconds", RateLimit.WindowSeconds, 1, RateLimitOptions.MaxWindow, RateLimit.EffectiveWindowSeconds);
        return list;
    }
}

public sealed class HeaderOptions
{
    public const int MaxHsts = 63_072_000;   // two years

    public const string DefaultContentSecurityPolicy =
        "default-src 'none'; style-src 'self'; img-src 'self'; font-src 'self'; media-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'";

    /// <summary>Sent on every response. Empty: no policy header. The website needs nothing more than the default.</summary>
    public string ContentSecurityPolicy { get; set; } = DefaultContentSecurityPolicy;

    /// <summary>Strict-Transport-Security max-age on HTTPS responses; 0 sends none (the default).</summary>
    public int HstsMaxAgeSeconds { get; set; }

    /// <summary>Drops Kestrel's "Server: Kestrel". IIS adds its own header; see web.config.</summary>
    public bool RemoveServerHeader { get; set; } = true;

    /// <summary>
    /// Extra response headers, name to value. An empty value removes a header the server would send
    /// (X-Frame-Options, Referrer-Policy, X-Content-Type-Options). Cache-Control, Content-* and other headers the
    /// server sets per response are left alone.
    /// </summary>
    public Dictionary<string, string> Custom { get; set; } = new(StringComparer.OrdinalIgnoreCase);

    public int EffectiveHstsMaxAgeSeconds => Math.Clamp(HstsMaxAgeSeconds, 0, MaxHsts);

    /// <summary>The policy sent, or null for none. A value that could not be sent as a header falls back to the default.</summary>
    public string? EffectiveContentSecurityPolicy =>
        string.IsNullOrWhiteSpace(ContentSecurityPolicy) ? null
        : IsHeaderValue(ContentSecurityPolicy) ? ContentSecurityPolicy.Trim()
        : DefaultContentSecurityPolicy;

    private static readonly Regex Token = new(@"^[!#$%&'*+.^_`|~0-9A-Za-z-]+\z");

    private static readonly HashSet<string> Reserved = new(StringComparer.OrdinalIgnoreCase)
    {
        "Cache-Control", "Content-Type", "Content-Length", "Content-Encoding", "Content-Range", "Content-Disposition",
        "ETag", "Last-Modified", "Retry-After", "Set-Cookie", "Transfer-Encoding", "Connection", "Location",
        "Strict-Transport-Security", "Content-Security-Policy", "Server",
    };

    public static bool IsHeaderName(string name) => Token.IsMatch(name);

    public static bool IsReserved(string name) => Reserved.Contains(name);

    /// <summary>Printable ASCII and tab only: a CR or LF would end the header early, and Kestrel refuses non-ASCII.</summary>
    public static bool IsHeaderValue(string? value) => value is null || value.All(ch => ch == '\t' || (ch >= ' ' && ch < '\u007f'));

    /// <summary>The custom headers that are sent: valid names and values, not reserved. An empty value removes the header.</summary>
    public IEnumerable<KeyValuePair<string, string>> EffectiveCustom =>
        Custom.Where(kv => IsHeaderName(kv.Key) && !IsReserved(kv.Key) && IsHeaderValue(kv.Value));
}

public sealed class CacheOptions
{
    public const int MaxManifest = 86_400;
    public const int MaxRetryAfter = 86_400;
    public const int MaxAssets = 31_536_000;

    /// <summary>How long a device or proxy may reuse manifest.json. Devices ask once a day, so a short value is free.</summary>
    public int ManifestMaxAgeSeconds { get; set; } = 300;

    /// <summary>Retry-After on the 503 sent before the first snapshot exists.</summary>
    public int NotReadyRetryAfterSeconds { get; set; } = 600;

    /// <summary>The website's pictures, fonts, stylesheets and video. Pages themselves are always revalidated.</summary>
    public int WebsiteAssetsMaxAgeSeconds { get; set; } = 86_400;

    public int EffectiveManifestMaxAgeSeconds => Math.Clamp(ManifestMaxAgeSeconds, 0, MaxManifest);
    public int EffectiveNotReadyRetryAfterSeconds => Math.Clamp(NotReadyRetryAfterSeconds, 1, MaxRetryAfter);
    public int EffectiveWebsiteAssetsMaxAgeSeconds => Math.Clamp(WebsiteAssetsMaxAgeSeconds, 0, MaxAssets);
}

public sealed class StatusPageOptions
{
    /// <summary>Serves the status page at /catalog. Off: 404 there; the app's files are unaffected.</summary>
    public bool Enabled { get; set; } = true;

    /// <summary>
    /// Shows the configuration in use, the data folder, and the text of errors (which can name folders on the
    /// server). Off: errors read "see the server log" and the configuration section is hidden.
    /// </summary>
    public bool ShowDiagnostics { get; set; } = true;
}

public sealed class KeepAliveOptions
{
    public const int MaxInterval = 1440;

    /// <summary>
    /// An address of this site the server requests on a timer, usually https://&lt;host&gt;/healthz. Hosts that stop
    /// an idle site (IIS, Plesk) then keep it, and the background refresh, running. Empty: off.
    /// </summary>
    public string Url { get; set; } = "";

    /// <summary>Minutes between requests; keep it below the host's idle time-out (IIS: 20).</summary>
    public int IntervalMinutes { get; set; } = 10;

    public Uri? EffectiveUrl =>
        Uri.TryCreate(Url.Trim(), UriKind.Absolute, out var u) && (u.Scheme == Uri.UriSchemeHttps || u.Scheme == Uri.UriSchemeHttp) ? u : null;

    public int EffectiveIntervalMinutes => Math.Clamp(IntervalMinutes, 1, MaxInterval);
}

public sealed class RateLimitOptions
{
    public const int MaxPermits = 100_000;
    public const int MaxWindow = 86_400;

    /// <summary>
    /// Limits requests to /catalog (the app's two files and the status page) per client address. Off by default.
    /// Addresses are counted in memory for one window and never written or logged. Behind a CDN or proxy every
    /// request comes from the proxy's address, so leave this off there.
    /// </summary>
    public bool Enabled { get; set; }

    /// <summary>Requests allowed per address in one window. A device makes two a day.</summary>
    public int PermitLimit { get; set; } = 30;

    public int WindowSeconds { get; set; } = 60;

    public int EffectivePermitLimit => Math.Clamp(PermitLimit, 1, MaxPermits);
    public int EffectiveWindowSeconds => Math.Clamp(WindowSeconds, 1, MaxWindow);
}
