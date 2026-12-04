using System.Net;
using System.Text.Json;
using ArkSpaceTrace.CatalogServer.Services;
using Microsoft.AspNetCore.Hosting;
using Microsoft.AspNetCore.Mvc.Testing;
using Microsoft.Extensions.Configuration;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.Logging.Abstractions;

namespace ArkSpaceTrace.Catalog.Tests;

/// <summary>Where the data folder goes when the admin does not say, and what happens when the admin does.</summary>
public sealed class DataFolderTests
{
    [Fact]
    public void A_configured_folder_is_used_as_given_even_when_it_cannot_be_written()
    {
        using var dir = new TempDir();
        File.WriteAllText(dir.Sub("blocker"), "a file, so no folder can be made under it");
        var wanted = Path.Combine(dir.Sub("blocker"), "data");
        var choice = CatalogPaths.ChooseDataFolder(wanted, dir.Path, [new DataFolderCandidate(dir.Sub("fallback"), "fallback", true)]);
        Assert.Equal(wanted, choice.Path);
        Assert.Equal("Catalog:DataPath", choice.How);
        Assert.Contains("cannot be written", choice.Problem);
        Assert.False(Directory.Exists(dir.Sub("fallback")));   // never quietly swapped for another folder
    }

    [Fact]
    public void A_relative_configured_folder_is_taken_from_the_content_root()
    {
        using var dir = new TempDir();
        var choice = CatalogPaths.ChooseDataFolder("data/catalog", dir.Path, []);
        Assert.Equal(Path.GetFullPath(Path.Combine(dir.Path, "data", "catalog")), choice.Path);
        Assert.Null(choice.Problem);
        Assert.Empty(Directory.GetFiles(choice.Path));   // the write test leaves nothing behind
    }

    [Fact]
    public void Without_a_configured_folder_the_first_writable_candidate_wins()
    {
        // IIS without a user profile: the local application data folder cannot be written (C:\Windows\system32\...).
        using var dir = new TempDir();
        File.WriteAllText(dir.Sub("blocker"), "");
        var choice = CatalogPaths.ChooseDataFolder("", dir.Path,
        [
            new DataFolderCandidate(Path.Combine(dir.Sub("blocker"), "local"), "local app data", true),
            new DataFolderCandidate(dir.Sub("app-data"), "App_Data", true),
            new DataFolderCandidate(dir.Sub("temp"), "temp", false),
        ]);
        Assert.Equal(dir.Sub("app-data"), choice.Path);
        Assert.True(choice.Durable);
        Assert.Null(choice.Problem);
        Assert.Single(choice.Skipped);
        Assert.StartsWith(Path.Combine(dir.Sub("blocker"), "local"), choice.Skipped[0]);
        Assert.False(Directory.Exists(dir.Sub("temp")));
    }

    [Fact]
    public void When_nothing_can_be_written_the_first_candidate_stays_and_the_problem_is_stated()
    {
        using var dir = new TempDir();
        File.WriteAllText(dir.Sub("blocker"), "");
        var choice = CatalogPaths.ChooseDataFolder(null, dir.Path,
        [
            new DataFolderCandidate(Path.Combine(dir.Sub("blocker"), "a"), "a", true),
            new DataFolderCandidate(Path.Combine(dir.Sub("blocker"), "b"), "b", true),
        ]);
        Assert.Equal(Path.Combine(dir.Sub("blocker"), "a"), choice.Path);
        Assert.Equal(2, choice.Skipped.Count);
        Assert.Contains("Catalog:DataPath", choice.Problem);
    }

    [Fact]
    public void The_default_candidates_end_with_app_data_then_the_temporary_folder()
    {
        var root = Path.GetFullPath("content-root");
        var candidates = CatalogPaths.DefaultCandidates(root);
        Assert.All(candidates, c => Assert.True(Path.IsPathFullyQualified(c.Path), c.Path));
        Assert.Equal(Path.Combine(root, "App_Data", CatalogPaths.FolderName), candidates[^2].Path);
        Assert.True(candidates[^2].Durable);
        Assert.Equal(Path.Combine(Path.GetTempPath(), CatalogPaths.FolderName), candidates[^1].Path);
        Assert.False(candidates[^1].Durable);
    }
}

/// <summary>The settings themselves: defaults, ranges, and where they are read from.</summary>
public sealed class SettingsTests
{
    private static readonly JsonSerializerOptions Json = new() { WriteIndented = true };

    [Fact]
    public void The_defaults_have_no_problems()
    {
        Assert.Empty(new ServerOptions().Problems());
        Assert.Empty(new CatalogOptions().Problems());
    }

    [Fact]
    public void The_shipped_appsettings_lists_the_code_defaults()
    {
        // appsettings.json is where an admin looks for the keys; it must say what the code does when a key is absent.
        var config = new ConfigurationBuilder()
            .AddJsonFile(Path.Combine(Repo.Root, "catalog-server", "src", "ArkSpaceTrace.CatalogServer", "appsettings.json"))
            .Build();
        var server = config.GetSection(ServerOptions.Section).Get<ServerOptions>()!;
        var catalog = config.GetSection(CatalogOptions.Section).Get<CatalogOptions>()!;
        if (catalog.DataPath == "") catalog.DataPath = null;   // the same: empty means "choose a folder"
        Assert.Equal(JsonSerializer.Serialize(new ServerOptions(), Json), JsonSerializer.Serialize(server, Json));
        Assert.Equal(JsonSerializer.Serialize(new CatalogOptions(), Json), JsonSerializer.Serialize(catalog, Json));
    }

    [Fact]
    public void Out_of_range_server_values_are_clamped_and_reported()
    {
        var o = new ServerOptions
        {
            HealthCheckPath = "/catalog/health",
            Cache = { ManifestMaxAgeSeconds = -5, NotReadyRetryAfterSeconds = 0, WebsiteAssetsMaxAgeSeconds = int.MaxValue },
            KeepAlive = { Url = "ftp://example.org/", IntervalMinutes = 0 },
            RateLimit = { PermitLimit = 0, WindowSeconds = -1 },
            Headers = { HstsMaxAgeSeconds = -1, Custom = { ["Bad Name"] = "x", ["Cache-Control"] = "no-cache", ["X-Split"] = "a\r\nb", ["Permissions-Policy"] = "camera=()" } },
        };
        Assert.Equal(0, o.Cache.EffectiveManifestMaxAgeSeconds);
        Assert.Equal(1, o.Cache.EffectiveNotReadyRetryAfterSeconds);
        Assert.Equal(CacheOptions.MaxAssets, o.Cache.EffectiveWebsiteAssetsMaxAgeSeconds);
        Assert.Equal(ServerOptions.DefaultHealthCheckPath, o.EffectiveHealthCheckPath);
        Assert.Null(o.KeepAlive.EffectiveUrl);
        Assert.Equal(1, o.KeepAlive.EffectiveIntervalMinutes);
        Assert.Equal(1, o.RateLimit.EffectivePermitLimit);
        Assert.Equal(1, o.RateLimit.EffectiveWindowSeconds);
        Assert.Equal(0, o.Headers.EffectiveHstsMaxAgeSeconds);
        Assert.Equal(["Permissions-Policy"], o.Headers.EffectiveCustom.Select(kv => kv.Key));

        var problems = o.Problems();
        Assert.Equal(12, problems.Count);
        Assert.Contains(problems, p => p.Contains("Server:Cache:ManifestMaxAgeSeconds is -5"));
        Assert.Contains(problems, p => p.Contains("Server:HealthCheckPath") && p.Contains("cannot be under /catalog"));
        Assert.Contains(problems, p => p.Contains("Server:KeepAlive:Url") && p.Contains("keep-alive is off"));
        Assert.Contains(problems, p => p.Contains("\"Bad Name\""));
        Assert.Contains(problems, p => p.Contains("\"Cache-Control\""));
        Assert.Contains(problems, p => p.Contains("\"X-Split\""));
    }

    [Theory]
    [InlineData("", null, false)]
    [InlineData("/healthz", "/healthz", false)]
    [InlineData("/ops/health/", "/ops/health", false)]
    [InlineData("health", "/healthz", true)]
    [InlineData("/", "/healthz", true)]
    [InlineData("/catalog", "/healthz", true)]
    [InlineData("/health check", "/healthz", true)]
    public void The_health_path_is_checked(string configured, string? used, bool problem)
    {
        var o = new ServerOptions { HealthCheckPath = configured };
        Assert.Equal(used, o.EffectiveHealthCheckPath);
        Assert.Equal(problem, o.Problems().Count > 0);
    }

    [Fact]
    public void Catalog_values_that_change_or_stop_a_run_are_reported()
    {
        var o = new CatalogOptions
        {
            Source = "celestrack",
            RefreshIntervalMinutes = 1,
            StartDelaySeconds = -3,
            KeepPayloads = 1,
            CelesTrak = { Groups = ["active", "Bad Group"], TimeoutSeconds = 1 },
        };
        Assert.False(o.UsesFolderSource);
        Assert.Equal(CatalogOptions.MinRefreshIntervalMinutes, o.EffectiveRefreshIntervalMinutes);
        Assert.Equal(0, o.EffectiveStartDelaySeconds);
        Assert.Equal(10, o.CelesTrak.EffectiveTimeoutSeconds);
        var problems = o.Problems();
        Assert.Equal(6, problems.Count);
        Assert.Contains(problems, p => p.Contains("Catalog:Source is \"celestrack\""));
        Assert.Contains(problems, p => p.Contains("Bad Group"));
        Assert.Contains(problems, p => p.Contains("Catalog:KeepPayloads is 1"));
    }

    [Fact]
    public void The_local_settings_file_overrides_appsettings_and_environment_variables_override_it()
    {
        using var dir = new TempDir();
        File.WriteAllText(Path.Combine(dir.Path, "appsettings.json"), """{ "A": "base", "B": "base", "C": "base" }""");
        File.WriteAllText(Path.Combine(dir.Path, SiteConfiguration.LocalFileName), """{ "A": "local", "B": "local" }""");
        var config = new ConfigurationManager();
        config.SetBasePath(dir.Path);
        config.AddJsonFile("appsettings.json", optional: false);
        config.AddInMemoryCollection(new Dictionary<string, string?> { ["B"] = "environment" });   // as environment variables come after
        SiteConfiguration.AddLocalSettings(config);
        Assert.Equal("local", config["A"]);
        Assert.Equal("environment", config["B"]);
        Assert.Equal("base", config["C"]);
    }

    [Fact]
    public void A_missing_local_settings_file_is_fine()
    {
        using var dir = new TempDir();
        File.WriteAllText(Path.Combine(dir.Path, "appsettings.json"), """{ "A": "base" }""");
        var config = new ConfigurationManager();
        config.SetBasePath(dir.Path);
        config.AddJsonFile("appsettings.json", optional: false);
        SiteConfiguration.AddLocalSettings(config);
        Assert.Equal("base", config["A"]);
    }
}

/// <summary>The keep-alive request, without its timer.</summary>
public sealed class KeepAliveTests
{
    private static (KeepAliveService Service, KeepAliveStatus Status, StubHandler Http) Make(string url, Func<HttpRequestMessage, HttpResponseMessage> answer)
    {
        var http = new StubHandler(answer);
        var status = new KeepAliveStatus();
        var options = Microsoft.Extensions.Options.Options.Create(new ServerOptions { KeepAlive = { Url = url } });
        var service = new KeepAliveService(new StubFactory(http), options, status, new ManualTime(Repo.Instant("2026-12-04T06:00:00Z")),
            NullLogger<KeepAliveService>.Instance);
        return (service, status, http);
    }

    [Fact]
    public async Task A_request_goes_to_the_configured_address_and_its_answer_is_kept()
    {
        var (service, status, http) = Make("https://example.org/healthz", _ => new HttpResponseMessage(HttpStatusCode.OK));
        await service.PingOnceAsync(CancellationToken.None);
        Assert.Equal(["https://example.org/healthz"], http.Requests.Select(u => u.ToString()));
        Assert.True(status.LastOk);
        Assert.Equal("HTTP 200", status.LastResult);
        Assert.Equal(Repo.Instant("2026-12-04T06:00:00Z"), status.LastAt);
    }

    [Fact]
    public async Task A_failure_is_recorded()
    {
        var (service, status, _) = Make("https://example.org/healthz", _ => throw new HttpRequestException("No such host is known."));
        await service.PingOnceAsync(CancellationToken.None);
        Assert.False(status.LastOk);
        Assert.Equal("No such host is known.", status.LastResult);
    }

    [Fact]
    public async Task Without_an_address_nothing_is_sent()
    {
        var (service, status, http) = Make("", _ => new HttpResponseMessage(HttpStatusCode.OK));
        await service.PingOnceAsync(CancellationToken.None);
        Assert.Empty(http.Requests);
        Assert.Null(status.LastAt);
    }

    private sealed class StubFactory(HttpMessageHandler handler) : IHttpClientFactory
    {
        public HttpClient CreateClient(string name) => new(handler, disposeHandler: false);
    }

    internal sealed class StubHandler(Func<HttpRequestMessage, HttpResponseMessage> answer) : HttpMessageHandler
    {
        public List<Uri> Requests { get; } = [];

        protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken cancellationToken)
        {
            Requests.Add(request.RequestUri!);
            return Task.FromResult(answer(request));
        }
    }
}

/// <summary>The settings, as the HTTP surface shows them.</summary>
public sealed class ServerSettingsTests : IDisposable
{
    private readonly TempDir _dir = new();

    private WebApplicationFactory<Program> Factory(params (string Key, string Value)[] settings) =>
        new WebApplicationFactory<Program>().WithWebHostBuilder(b =>
        {
            b.UseEnvironment("Testing");
            b.UseSetting("Catalog:DataPath", _dir.Path);
            b.UseSetting("Catalog:Enabled", "false");
            b.UseSetting("Catalog:Source", "folder");
            b.UseSetting("Catalog:SourceFolder", Repo.SampleInput);
            foreach (var (key, value) in settings) b.UseSetting(key, value);
        });

    public void Dispose() => _dir.Dispose();

    private static Task Publish(WebApplicationFactory<Program> factory) =>
        factory.Services.GetRequiredService<CatalogRefresher>().RunOnceAsync(CancellationToken.None);

    [Fact]
    public async Task Cache_times_and_the_health_path_follow_the_settings()
    {
        using var factory = Factory(
            ("Server:Cache:ManifestMaxAgeSeconds", "60"),
            ("Server:Cache:NotReadyRetryAfterSeconds", "120"),
            ("Server:Cache:WebsiteAssetsMaxAgeSeconds", "3600"),
            ("Server:HealthCheckPath", "/ops/ping"));
        var client = factory.CreateClient();
        var early = await client.GetAsync("/catalog/manifest.json");
        Assert.Equal(HttpStatusCode.ServiceUnavailable, early.StatusCode);
        Assert.Equal(TimeSpan.FromSeconds(120), early.Headers.RetryAfter!.Delta);

        await Publish(factory);
        var manifest = await client.GetAsync("/catalog/manifest.json");
        Assert.Equal("public, max-age=60", manifest.Headers.CacheControl!.ToString());
        Assert.Equal(TimeSpan.FromHours(1), (await client.GetAsync("/assets/css/site.css")).Headers.CacheControl!.MaxAge);
        Assert.Equal(HttpStatusCode.OK, (await client.GetAsync("/ops/ping")).StatusCode);
        Assert.Equal(HttpStatusCode.NotFound, (await client.GetAsync("/healthz")).StatusCode);
    }

    [Fact]
    public async Task The_health_endpoint_can_be_turned_off()
    {
        using var factory = Factory(("Server:HealthCheckPath", ""));
        Assert.Equal(HttpStatusCode.NotFound, (await factory.CreateClient().GetAsync("/healthz")).StatusCode);
    }

    [Fact]
    public async Task The_status_page_can_be_turned_off_without_touching_the_app_files()
    {
        using var factory = Factory(("Server:StatusPage:Enabled", "false"));
        await Publish(factory);
        var client = factory.CreateClient();
        Assert.Equal(HttpStatusCode.NotFound, (await client.GetAsync("/catalog")).StatusCode);
        Assert.Equal(HttpStatusCode.OK, (await client.GetAsync("/catalog/manifest.json")).StatusCode);
    }

    [Fact]
    public async Task The_status_page_shows_the_configuration_unless_diagnostics_are_off()
    {
        using (var factory = Factory())
        {
            var html = await factory.CreateClient().GetStringAsync("/catalog");
            Assert.Contains("<h2>Configuration</h2>", html);
            Assert.Contains(_dir.Path, html);
            Assert.Contains("Catalog:DataPath", html);
        }
        using (var factory = Factory(("Server:StatusPage:ShowDiagnostics", "false")))
        {
            var html = await factory.CreateClient().GetStringAsync("/catalog");
            Assert.DoesNotContain("<h2>Configuration</h2>", html);
            Assert.DoesNotContain(_dir.Path, html);
            Assert.Contains("No snapshot has been published yet.", html);   // says nothing about the server, so still shown
        }
    }

    [Fact]
    public async Task The_status_page_lists_configuration_problems()
    {
        using var factory = Factory(("Catalog:RefreshIntervalMinutes", "1"), ("Server:KeepAlive:Url", "not a url"));
        var html = await factory.CreateClient().GetStringAsync("/catalog");
        Assert.Contains("Catalog:RefreshIntervalMinutes is 1", html);
        Assert.Contains("Server:KeepAlive:Url", html);
    }

    [Fact]
    public async Task With_a_rate_limit_one_address_gets_429_and_the_website_is_not_limited()
    {
        using var factory = Factory(("Server:RateLimit:Enabled", "true"), ("Server:RateLimit:PermitLimit", "2"), ("Server:RateLimit:WindowSeconds", "60"));
        await Publish(factory);
        var client = factory.CreateClient();
        Assert.Equal(HttpStatusCode.OK, (await client.GetAsync("/catalog/manifest.json")).StatusCode);
        Assert.Equal(HttpStatusCode.OK, (await client.GetAsync("/catalog/manifest.json")).StatusCode);
        var third = await client.GetAsync("/catalog/manifest.json");
        Assert.Equal(HttpStatusCode.TooManyRequests, third.StatusCode);
        Assert.NotNull(third.Headers.RetryAfter);
        Assert.Equal("no-store", third.Headers.CacheControl!.ToString());
        Assert.Equal(HttpStatusCode.OK, (await client.GetAsync("/")).StatusCode);
        Assert.Equal(HttpStatusCode.OK, (await client.GetAsync("/healthz")).StatusCode);
    }

    [Fact]
    public async Task Without_a_rate_limit_nothing_is_refused()
    {
        using var factory = Factory();
        await Publish(factory);
        var client = factory.CreateClient();
        for (var i = 0; i < 50; i++) Assert.Equal(HttpStatusCode.OK, (await client.GetAsync("/catalog/manifest.json")).StatusCode);
    }

    [Fact]
    public async Task Headers_follow_the_settings()
    {
        using var factory = Factory(
            ("Server:Headers:HstsMaxAgeSeconds", "31536000"),
            ("Server:Headers:ContentSecurityPolicy", ""),
            ("Server:Headers:Custom:Permissions-Policy", "camera=(), microphone=()"),
            ("Server:Headers:Custom:X-Frame-Options", ""));
        var https = factory.CreateClient(new WebApplicationFactoryClientOptions { BaseAddress = new Uri("https://localhost") });
        var response = await https.GetAsync("/");
        Assert.Equal("max-age=31536000", response.Headers.GetValues("Strict-Transport-Security").Single());
        Assert.Equal("camera=(), microphone=()", response.Headers.GetValues("Permissions-Policy").Single());
        Assert.False(response.Headers.Contains("X-Frame-Options"));
        Assert.False(response.Headers.Contains("Content-Security-Policy"));
        Assert.Equal("nosniff", response.Headers.GetValues("X-Content-Type-Options").Single());

        var http = await factory.CreateClient().GetAsync("/");   // HSTS is only for HTTPS answers
        Assert.False(http.Headers.Contains("Strict-Transport-Security"));
    }

    [Fact]
    public async Task By_default_no_hsts_and_the_strict_policy()
    {
        using var factory = Factory();
        var response = await factory.CreateClient(new WebApplicationFactoryClientOptions { BaseAddress = new Uri("https://localhost") }).GetAsync("/");
        Assert.False(response.Headers.Contains("Strict-Transport-Security"));
        Assert.Equal(HeaderOptions.DefaultContentSecurityPolicy, response.Headers.GetValues("Content-Security-Policy").Single());
        Assert.Equal("DENY", response.Headers.GetValues("X-Frame-Options").Single());
    }
}
