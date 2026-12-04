using System.Net;
using ArkSpaceTrace.Catalog;
using ArkSpaceTrace.CatalogServer.Services;
using Microsoft.AspNetCore.Hosting;
using Microsoft.AspNetCore.Mvc.Testing;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.Logging.Abstractions;

namespace ArkSpaceTrace.Catalog.Tests;

public sealed class PublisherTests
{
    private static (SnapshotManifest Manifest, byte[] Payload) Build(DateTimeOffset at, int skip = 0)
    {
        var inputs = Repo.SampleInputs(Repo.Instant("2026-12-02T16:40:00Z"));
        if (skip > 0)
        {
            var gp = inputs.First(i => i.Group == "iridium-33-debris" && i.Kind == "gp");
            inputs[inputs.IndexOf(gp)] = gp with { Text = string.Join('\n', gp.Text.Split('\n').SkipLast(skip)) };
        }
        return new SnapshotJob(EligibilityCheck.Check).Build(inputs, SnapshotKind.Production, at);
    }

    private static SnapshotHost Host(string root) =>
        new(new CatalogPaths(Microsoft.Extensions.Options.Options.Create(new CatalogOptions { DataPath = root }), new TestEnv()), NullLogger<SnapshotHost>.Instance);

    [Fact]
    public void Publishing_switches_the_served_snapshot_and_keeps_recent_payloads()
    {
        using var dir = new TempDir();
        var host = Host(dir.Path);
        var publisher = new SnapshotPublisher(Path.Combine(dir.Path, "public"), keepPayloads: 3);
        var ids = new List<string>();
        for (var i = 0; i < 5; i++)
        {
            var (m, p) = Build(Repo.Instant("2026-12-03T10:00:00Z").AddHours(i), skip: i);
            publisher.Publish(m, p);
            Assert.True(host.LoadFromDisk());
            Assert.Equal(m.SnapshotId, host.Current!.Manifest.SnapshotId);
            ids.Add(m.Payload.Path);
        }
        var left = Directory.GetFiles(Path.Combine(dir.Path, "public"), "catalog-*.json.gz").Select(f => Path.GetFileName(f)).Order().ToList();
        Assert.Equal(ids.TakeLast(3).Order().ToList(), left);
        Assert.Empty(Directory.GetFiles(Path.Combine(dir.Path, "public"), "*.tmp"));
    }

    [Fact]
    public void A_sudden_drop_is_refused_and_the_last_good_one_stays()
    {
        using var dir = new TempDir();
        var host = Host(dir.Path);
        var publisher = new SnapshotPublisher(Path.Combine(dir.Path, "public"));
        var (good, goodPayload) = Build(Repo.Instant("2026-12-03T10:00:00Z"));
        publisher.Publish(good, goodPayload);
        host.LoadFromDisk();

        // Same build with most rows of one large file gone: fewer than half the records.
        var inputs = Repo.SampleInputs(Repo.Instant("2026-12-02T16:40:00Z"))
            .Where(i => i.Group is "stations" or "gps-ops").ToList();
        var (small, smallPayload) = new SnapshotJob(EligibilityCheck.Check).Build(inputs, SnapshotKind.Production, Repo.Instant("2026-12-03T11:00:00Z"));
        Assert.Throws<BuildRefusedException>(() => publisher.Publish(small, smallPayload));
        Assert.True(host.LoadFromDisk());
        Assert.Equal(good.SnapshotId, host.Current!.Manifest.SnapshotId);
    }

    [Fact]
    public void A_damaged_payload_on_disk_is_not_served()
    {
        using var dir = new TempDir();
        var host = Host(dir.Path);
        var publisher = new SnapshotPublisher(Path.Combine(dir.Path, "public"));
        var (first, firstPayload) = Build(Repo.Instant("2026-12-03T10:00:00Z"));
        publisher.Publish(first, firstPayload);
        Assert.True(host.LoadFromDisk());

        var (second, secondPayload) = Build(Repo.Instant("2026-12-03T11:00:00Z"), skip: 1);
        publisher.Publish(second, secondPayload);
        var path = Path.Combine(dir.Path, "public", second.Payload.Path);
        var bytes = File.ReadAllBytes(path);
        bytes[100] ^= 0xff;
        File.WriteAllBytes(path, bytes);

        Assert.False(host.LoadFromDisk());
        Assert.Contains("Checksum mismatch", host.LastLoadProblem);
        Assert.Equal(first.SnapshotId, host.Current!.Manifest.SnapshotId);   // still the last good one
    }

    [Fact]
    public void A_second_instance_picks_up_a_snapshot_published_into_the_shared_folder()
    {
        using var dir = new TempDir();
        var publisher = new SnapshotPublisher(Path.Combine(dir.Path, "public"));
        var (first, firstPayload) = Build(Repo.Instant("2026-12-03T10:00:00Z"));
        publisher.Publish(first, firstPayload);
        var other = Host(dir.Path);
        Assert.True(other.LoadFromDisk());
        Assert.False(other.ReloadIfChanged());

        var (second, secondPayload) = Build(Repo.Instant("2026-12-03T11:00:00Z"), skip: 1);
        publisher.Publish(second, secondPayload);
        Assert.True(other.ReloadIfChanged());
        Assert.Equal(second.SnapshotId, other.Current!.Manifest.SnapshotId);
        Assert.False(other.ReloadIfChanged());
    }

    [Fact]
    public void Republishing_repairs_a_payload_damaged_on_disk()
    {
        using var dir = new TempDir();
        var host = Host(dir.Path);
        var publisher = new SnapshotPublisher(Path.Combine(dir.Path, "public"));
        var (m, p) = Build(Repo.Instant("2026-12-03T10:00:00Z"));
        publisher.Publish(m, p);
        var path = Path.Combine(dir.Path, "public", m.Payload.Path);
        File.WriteAllBytes(path, p[..^10]);   // same name, wrong bytes
        Assert.False(host.LoadFromDisk());

        publisher.Publish(m, p);
        Assert.Equal(p, File.ReadAllBytes(path));
        Assert.True(host.LoadFromDisk());
    }

    [Fact]
    public void Only_production_snapshots_are_served()
    {
        using var dir = new TempDir();
        var host = Host(dir.Path);
        var (demo, payload) = new SnapshotJob(EligibilityCheck.Check).Build(Repo.SampleInputs(DateTimeOffset.UtcNow), SnapshotKind.Demo, DateTimeOffset.UtcNow);
        new SnapshotPublisher(Path.Combine(dir.Path, "public")).Publish(demo, payload);
        Assert.False(host.LoadFromDisk());
        Assert.Contains("production snapshots only", host.LastLoadProblem);
    }

    private sealed class TestEnv : Microsoft.Extensions.Hosting.IHostEnvironment
    {
        public string EnvironmentName { get; set; } = "Testing";
        public string ApplicationName { get; set; } = "tests";
        public string ContentRootPath { get; set; } = AppContext.BaseDirectory;
        public Microsoft.Extensions.FileProviders.IFileProvider ContentRootFileProvider { get; set; } = new Microsoft.Extensions.FileProviders.NullFileProvider();
    }
}

/// <summary>The HTTP surface, in process (WebApplicationFactory), on a temporary data folder.</summary>
public sealed class EndpointTests : IDisposable
{
    private readonly TempDir _dir = new();

    private WebApplicationFactory<Program> Factory(string source = "folder") => new WebApplicationFactory<Program>().WithWebHostBuilder(b =>
    {
        b.UseEnvironment("Testing");
        b.UseSetting("Catalog:DataPath", _dir.Path);
        b.UseSetting("Catalog:Enabled", "false");
        b.UseSetting("Catalog:Source", source);
        b.UseSetting("Catalog:SourceFolder", Repo.SampleInput);
    });

    public void Dispose() => _dir.Dispose();

    [Fact]
    public async Task Before_the_first_build_the_manifest_is_503_and_health_is_ok()
    {
        using var factory = Factory();
        var client = factory.CreateClient();
        var manifest = await client.GetAsync("/catalog/manifest.json");
        Assert.Equal(HttpStatusCode.ServiceUnavailable, manifest.StatusCode);
        Assert.Equal("no-store", manifest.Headers.CacheControl!.ToString());
        var health = await client.GetStringAsync("/healthz");
        Assert.Equal("{\"status\":\"ok\",\"snapshot\":null}", health);
    }

    [Fact]
    public async Task A_refresh_publishes_and_the_app_can_download_both_files()
    {
        using var factory = Factory();
        await factory.Services.GetRequiredService<CatalogRefresher>().RunOnceAsync(CancellationToken.None);
        Assert.Equal("published", factory.Services.GetRequiredService<RefreshStatus>().Outcome);

        var client = factory.CreateClient();
        client.DefaultRequestHeaders.AcceptEncoding.ParseAdd("gzip");   // as Android's HttpURLConnection does
        var manifestResponse = await client.GetAsync("/catalog/manifest.json");
        Assert.Equal(HttpStatusCode.OK, manifestResponse.StatusCode);
        Assert.Equal("application/json", manifestResponse.Content.Headers.ContentType!.MediaType);
        Assert.Equal("public, max-age=300", manifestResponse.Headers.CacheControl!.ToString());
        var manifestBytes = await manifestResponse.Content.ReadAsByteArrayAsync();
        Assert.Equal(manifestBytes.LongLength, manifestResponse.Content.Headers.ContentLength);

        // Exactly the checks the app makes (SnapshotUpdater.refresh).
        var manifest = SnapshotJson.DecodeManifest(manifestBytes);
        SnapshotValidator.CheckManifest(manifest, appVersionCode: 1);
        Assert.Equal(SnapshotKind.Production, manifest.Kind);
        var payloadResponse = await client.GetAsync($"/catalog/{manifest.Payload.Path}");
        Assert.Equal(HttpStatusCode.OK, payloadResponse.StatusCode);
        Assert.Equal("application/gzip", payloadResponse.Content.Headers.ContentType!.MediaType);
        Assert.Empty(payloadResponse.Content.Headers.ContentEncoding);
        Assert.Equal(manifest.Payload.CompressedBytes, payloadResponse.Content.Headers.ContentLength);
        Assert.Contains("immutable", payloadResponse.Headers.CacheControl!.ToString());
        var payload = SnapshotValidator.CheckPayload(manifest, await payloadResponse.Content.ReadAsByteArrayAsync());
        Assert.Equal(980, payload.Objects.Count);

        // A second run with nothing new leaves the snapshot alone.
        await factory.Services.GetRequiredService<CatalogRefresher>().RunOnceAsync(CancellationToken.None);
        Assert.Equal("unchanged", factory.Services.GetRequiredService<RefreshStatus>().Outcome);
    }

    [Fact]
    public void The_shipped_configuration_fetches_each_default_group_once()
    {
        using var factory = Factory(source: "celestrak");
        var options = factory.Services.GetRequiredService<Microsoft.Extensions.Options.IOptions<CatalogOptions>>().Value;
        Assert.Equal(IngestOptions.DefaultGroups, options.CelesTrak.EffectiveGroups);
        Assert.Equal(120, options.CelesTrak.GpMinIntervalMinutes);
        Assert.Equal(720, options.CelesTrak.SatcatMinIntervalMinutes);
        Assert.DoesNotContain("@", options.CelesTrak.UserAgent);   // generic, no contact details
    }

    [Fact]
    public async Task Head_and_conditional_requests_work()
    {
        using var factory = Factory();
        await factory.Services.GetRequiredService<CatalogRefresher>().RunOnceAsync(CancellationToken.None);
        var client = factory.CreateClient();
        var head = await client.SendAsync(new HttpRequestMessage(HttpMethod.Head, "/catalog/manifest.json"));
        Assert.Equal(HttpStatusCode.OK, head.StatusCode);
        var etag = head.Headers.ETag!;
        var again = new HttpRequestMessage(HttpMethod.Get, "/catalog/manifest.json");
        again.Headers.IfNoneMatch.Add(etag);
        Assert.Equal(HttpStatusCode.NotModified, (await client.SendAsync(again)).StatusCode);
    }

    [Theory]
    [InlineData("/catalog/catalog-0000000000000000.json.gz")]
    [InlineData("/catalog/state.json")]
    [InlineData("/catalog/..%2Fwork%2Fstate.json")]
    [InlineData("/catalog/CATALOG-ABCDEFABCDEFABCD.json.gz")]
    public async Task Nothing_but_current_payload_files_is_served(string url)
    {
        using var factory = Factory();
        await factory.Services.GetRequiredService<CatalogRefresher>().RunOnceAsync(CancellationToken.None);
        Assert.Equal(HttpStatusCode.NotFound, (await factory.CreateClient().GetAsync(url)).StatusCode);
    }

    [Fact]
    public async Task The_status_page_shows_the_snapshot_and_sets_no_cookie()
    {
        using var factory = Factory();
        await factory.Services.GetRequiredService<CatalogRefresher>().RunOnceAsync(CancellationToken.None);
        var response = await factory.CreateClient().GetAsync("/catalog");
        Assert.Equal(HttpStatusCode.OK, response.StatusCode);
        var html = await response.Content.ReadAsStringAsync();
        var id = factory.Services.GetRequiredService<SnapshotHost>().Current!.Manifest.SnapshotId;
        Assert.Contains(id, html);
        Assert.Contains("CelesTrak", html);
        Assert.False(response.Headers.Contains("Set-Cookie"));
        Assert.Contains("default-src 'none'", response.Headers.GetValues("Content-Security-Policy").Single());
    }

    [Fact]
    public async Task A_failing_source_keeps_the_last_good_snapshot()
    {
        using (var factory = Factory())
        {
            await factory.Services.GetRequiredService<CatalogRefresher>().RunOnceAsync(CancellationToken.None);
        }
        // Restart against CelesTrak with an answer that stops the fetch: no network, the old snapshot stays served.
        var http = new ScriptedHttp(_ => new HttpGetResult(403, null));
        using var live = new WebApplicationFactory<Program>().WithWebHostBuilder(b =>
        {
            b.UseEnvironment("Testing");
            b.UseSetting("Catalog:DataPath", _dir.Path);
            b.UseSetting("Catalog:Enabled", "false");
            b.UseSetting("Catalog:Source", "celestrak");
            b.UseSetting("Catalog:CelesTrak:StartJitterSeconds", "0");
            b.ConfigureServices(s => s.AddSingleton<IHttpGetter>(http));
        });
        var before = live.Services.GetRequiredService<SnapshotHost>().Current!.Manifest.SnapshotId;
        await live.Services.GetRequiredService<CatalogRefresher>().RunOnceAsync(CancellationToken.None);
        Assert.Equal("stopped", live.Services.GetRequiredService<RefreshStatus>().Outcome);
        Assert.Single(http.Requests);   // the scripted answer, not the network, and nothing after the 403
        Assert.StartsWith("https://celestrak.org/", http.Requests[0]);
        Assert.Equal(before, live.Services.GetRequiredService<SnapshotHost>().Current!.Manifest.SnapshotId);
        Assert.Equal(HttpStatusCode.OK, (await live.CreateClient().GetAsync("/catalog/manifest.json")).StatusCode);
    }
}

/// <summary>
/// The website, served by the same process from wwwroot: the landing page at /, the privacy policy and help
/// page the app and the Play listing link to, and the pictures, fonts and video they use.
/// </summary>
public sealed class WebsiteTests : IDisposable
{
    private readonly TempDir _dir = new();
    private readonly WebApplicationFactory<Program> _factory;

    public WebsiteTests() => _factory = new WebApplicationFactory<Program>().WithWebHostBuilder(b =>
    {
        b.UseEnvironment("Testing");
        b.UseSetting("Catalog:DataPath", _dir.Path);
        b.UseSetting("Catalog:Enabled", "false");
        b.UseSetting("Catalog:Source", "folder");
        b.UseSetting("Catalog:SourceFolder", Repo.SampleInput);
    });

    public void Dispose()
    {
        _factory.Dispose();
        _dir.Dispose();
    }

    public static TheoryData<string, string> Pages => new()
    {
        { "/", "Look up. Find the satellites." },
        { "/index.html", "Look up. Find the satellites." },
        { "/privacy.html", "Privacy policy" },
        { "/support.html", "Help and contact" },
    };

    [Theory]
    [MemberData(nameof(Pages))]
    public async Task The_pages_are_served_with_no_cookie_and_are_revalidated(string url, string text)
    {
        var response = await _factory.CreateClient().GetAsync(url);
        Assert.Equal(HttpStatusCode.OK, response.StatusCode);
        Assert.Equal("text/html", response.Content.Headers.ContentType!.MediaType);
        Assert.Contains(text, await response.Content.ReadAsStringAsync());
        Assert.False(response.Headers.Contains("Set-Cookie"));
        Assert.True(response.Headers.CacheControl!.NoCache);
        var csp = response.Headers.GetValues("Content-Security-Policy").Single();
        Assert.Contains("default-src 'none'", csp);
        Assert.Contains("font-src 'self'", csp);
        Assert.Contains("media-src 'self'", csp);
    }

    [Theory]
    [InlineData("/assets/css/site.css", "text/css")]
    [InlineData("/assets/fonts/nunito.woff", "woff")]   // font/woff or application/font-woff, by .NET version
    [InlineData("/assets/img/screens/05-sky.webp", "image/webp")]
    [InlineData("/assets/img/og-image.png", "image/png")]
    [InlineData("/video/ark-space-trace-poster.jpg", "image/jpeg")]
    public async Task Assets_have_their_types_and_are_cached_for_a_day(string url, string type)
    {
        var response = await _factory.CreateClient().GetAsync(url);
        Assert.Equal(HttpStatusCode.OK, response.StatusCode);
        Assert.Contains(type, response.Content.Headers.ContentType!.MediaType);
        Assert.Equal(TimeSpan.FromDays(1), response.Headers.CacheControl!.MaxAge);
    }

    [Fact]
    public async Task The_video_answers_byte_ranges()
    {
        // Browsers (Safari above all) fetch a video in ranges and will not play it otherwise.
        var request = new HttpRequestMessage(HttpMethod.Get, "/video/ark-space-trace.mp4");
        request.Headers.Range = new System.Net.Http.Headers.RangeHeaderValue(0, 1023);
        var response = await _factory.CreateClient().SendAsync(request);
        Assert.Equal(HttpStatusCode.PartialContent, response.StatusCode);
        Assert.Equal("video/mp4", response.Content.Headers.ContentType!.MediaType);
        Assert.Equal(1024, (await response.Content.ReadAsByteArrayAsync()).Length);
    }

    [Theory]
    [InlineData("/index.html")]
    [InlineData("/privacy.html")]
    [InlineData("/support.html")]
    public async Task Every_local_link_and_picture_on_a_page_is_served(string page)
    {
        var client = _factory.CreateClient();
        var html = await client.GetStringAsync(page);
        var refs = System.Text.RegularExpressions.Regex.Matches(html, "(?:href|src|poster)=\"([^\"]*)\"")
            .Select(m => m.Groups[1].Value.Split('#')[0])
            .Where(u => u.Length > 0 && !u.Contains(':'))
            .Distinct()
            .ToList();
        Assert.NotEmpty(refs);
        foreach (var url in refs)
        {
            var path = "/" + (url.StartsWith("./") ? url[2..] : url);
            var response = await client.SendAsync(new HttpRequestMessage(HttpMethod.Head, path));
            Assert.True(response.StatusCode == HttpStatusCode.OK, $"{page} links to {url}: {(int)response.StatusCode}");
        }
    }

    [Theory]
    [InlineData("/index.html")]
    [InlineData("/privacy.html")]
    [InlineData("/support.html")]
    public async Task The_pages_need_nothing_the_security_policy_forbids(string page)
    {
        // The CSP allows no scripts and no inline styles, and nothing from other sites.
        var html = await _factory.CreateClient().GetStringAsync(page);
        Assert.DoesNotContain("<script", html, StringComparison.OrdinalIgnoreCase);
        Assert.DoesNotContain(" style=", html, StringComparison.OrdinalIgnoreCase);
        Assert.DoesNotContain("<style", html, StringComparison.OrdinalIgnoreCase);
        Assert.DoesNotMatch("(?:src|poster)=\"(?:https?:)?//", html);
        Assert.DoesNotMatch("<link[^>]+href=\"(?:https?:)?//", html);
    }

    [Theory]
    [InlineData("/youtube.txt")]
    [InlineData("/README.md")]
    [InlineData("/assets/")]
    public async Task Nothing_outside_the_website_is_served(string url)
    {
        Assert.Equal(HttpStatusCode.NotFound, (await _factory.CreateClient().GetAsync(url)).StatusCode);
    }
}
