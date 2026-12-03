using System.Text;
using Microsoft.Extensions.Configuration;
using ArkSpaceTrace.Catalog;

namespace ArkSpaceTrace.Catalog.Tests;

/// <summary>CelesTrak's usage policy, driven through a scripted HTTP client: never a real request.</summary>
public sealed class FetcherTests
{
    private static readonly byte[] Csv = Encoding.UTF8.GetBytes("OBJECT_NAME\nX\n");
    private static readonly IngestOptions Options = new() { Groups = ["stations", "visual"], StartJitterSeconds = 0 };

    [Fact]
    public async Task Each_file_is_downloaded_once_per_update_interval()
    {
        using var dir = new TempDir();
        var time = new ManualTime(Repo.Instant("2026-12-03T10:00:00Z"));
        var http = new ScriptedHttp(_ => new HttpGetResult(200, Csv));
        var fetcher = new Fetcher(Options, dir.Path, http, time);

        var first = await fetcher.FetchAllAsync(CancellationToken.None);
        Assert.Equal(4, http.Requests.Count);
        Assert.All(first, f => Assert.True(f.Fresh));
        Assert.Contains("https://celestrak.org/NORAD/elements/gp.php?GROUP=stations&FORMAT=csv", http.Requests);

        time.Now = time.Now.AddMinutes(119);
        var second = await fetcher.FetchAllAsync(CancellationToken.None);
        Assert.Equal(4, http.Requests.Count);
        Assert.All(second, f => Assert.False(f.Fresh));

        time.Now = time.Now.AddMinutes(2);   // GP is due (2 h), SATCAT is not (12 h)
        var third = await fetcher.FetchAllAsync(CancellationToken.None);
        Assert.Equal(6, http.Requests.Count);
        Assert.Equal(["gp", "gp"], third.Where(f => f.Fresh).Select(f => f.Kind));
    }

    [Fact]
    public async Task A_403_stops_every_query_and_backs_off_two_hours()
    {
        using var dir = new TempDir();
        var time = new ManualTime(Repo.Instant("2026-12-03T10:00:00Z"));
        var http = new ScriptedHttp(_ => new HttpGetResult(403, null));
        var fetcher = new Fetcher(Options, dir.Path, http, time);

        var e = await Assert.ThrowsAsync<StopQueryingException>(() => fetcher.FetchAllAsync(CancellationToken.None));
        Assert.Contains("HTTP 403", e.Message);
        Assert.Single(http.Requests);
        Assert.Equal("2026-12-03T12:00:00Z", FetchState.Load(fetcher.StatePath).BlockedUntil);

        time.Now = time.Now.AddMinutes(119);
        await Assert.ThrowsAsync<StopQueryingException>(() => fetcher.FetchAllAsync(CancellationToken.None));
        Assert.Single(http.Requests);
    }

    [Fact]
    public async Task A_5xx_or_network_error_backs_off_fifteen_minutes()
    {
        using var dir = new TempDir();
        var time = new ManualTime(Repo.Instant("2026-12-03T10:00:00Z"));
        var fetcher = new Fetcher(Options, dir.Path, new ScriptedHttp(_ => new HttpGetResult(503, null)), time);
        await Assert.ThrowsAsync<StopQueryingException>(() => fetcher.FetchAllAsync(CancellationToken.None));
        Assert.Equal("2026-12-03T10:15:00Z", FetchState.Load(fetcher.StatePath).BlockedUntil);

        using var dir2 = new TempDir();
        var failing = new Fetcher(Options, dir2.Path, new ScriptedHttp(_ => throw new HttpRequestException("no route")), time);
        var e = await Assert.ThrowsAsync<StopQueryingException>(() => failing.FetchAllAsync(CancellationToken.None));
        Assert.Contains("Network error", e.Message);
        Assert.Equal("2026-12-03T10:15:00Z", FetchState.Load(failing.StatePath).BlockedUntil);
    }

    [Fact]
    public async Task A_404_waits_for_a_person()
    {
        using var dir = new TempDir();
        var time = new ManualTime(Repo.Instant("2026-12-03T10:00:00Z"));
        var http = new ScriptedHttp(_ => new HttpGetResult(404, null));
        var fetcher = new Fetcher(Options, dir.Path, http, time);
        await Assert.ThrowsAsync<StopQueryingException>(() => fetcher.FetchAllAsync(CancellationToken.None));
        Assert.StartsWith("HTTP 404 for https://celestrak.org/", FetchState.Load(fetcher.StatePath).NeedsHuman);

        time.Now = time.Now.AddDays(3);
        var e = await Assert.ThrowsAsync<StopQueryingException>(() => fetcher.FetchAllAsync(CancellationToken.None));
        Assert.Contains("needs a person", e.Message);
        Assert.Single(http.Requests);
    }

    [Fact]
    public async Task Files_fetched_before_an_error_are_reused_after_the_back_off()
    {
        using var dir = new TempDir();
        var time = new ManualTime(Repo.Instant("2026-12-03T10:00:00Z"));
        var calls = 0;
        var http = new ScriptedHttp(_ => ++calls == 3 ? new HttpGetResult(500, null) : new HttpGetResult(200, Csv));
        var fetcher = new Fetcher(Options, dir.Path, http, time);
        await Assert.ThrowsAsync<StopQueryingException>(() => fetcher.FetchAllAsync(CancellationToken.None));
        Assert.Equal(3, http.Requests.Count);

        time.Now = time.Now.AddMinutes(16);
        var result = await fetcher.FetchAllAsync(CancellationToken.None);
        Assert.Equal(5, http.Requests.Count);   // the two earlier files are not asked for again
        Assert.Equal([false, false, true, true], result.Select(f => f.Fresh));
    }

    [Fact]
    public void Configured_groups_replace_the_defaults_and_each_is_fetched_once()
    {
        static IngestOptions Bind(Dictionary<string, string?> values)
        {
            var o = new IngestOptions();
            new ConfigurationBuilder().AddInMemoryCollection(values).Build()
                .GetSection("CelesTrak").Bind(o);
            return o;
        }
        Assert.Equal(IngestOptions.DefaultGroups, Bind([]).EffectiveGroups);
        var configured = Bind(new() { ["CelesTrak:Groups:0"] = "visual", ["CelesTrak:Groups:1"] = "active", ["CelesTrak:Groups:2"] = "visual" });
        Assert.Equal(["visual", "active"], configured.EffectiveGroups);
    }

    [Theory]
    [InlineData("../raw")]
    [InlineData("active&FORMAT=json")]
    [InlineData("Active")]
    public async Task A_group_name_CelesTrak_could_not_have_stops_before_any_request(string group)
    {
        using var dir = new TempDir();
        var http = new ScriptedHttp(_ => new HttpGetResult(200, Csv));
        var options = new IngestOptions { Groups = ["active", group], StartJitterSeconds = 0 };
        var e = await Assert.ThrowsAsync<StopQueryingException>(() => new Fetcher(options, dir.Path, http).FetchAllAsync(CancellationToken.None));
        Assert.Contains("Not a CelesTrak group name", e.Message);
        Assert.Empty(http.Requests);
    }

    [Fact]
    public async Task Only_one_run_at_a_time()
    {
        using var dir = new TempDir();
        using var held = new FileStream(Path.Combine(dir.Path, ".lock"), FileMode.OpenOrCreate, FileAccess.ReadWrite, FileShare.None);
        var http = new ScriptedHttp(_ => new HttpGetResult(200, Csv));
        var e = await Assert.ThrowsAsync<StopQueryingException>(() => new Fetcher(Options, dir.Path, http).FetchAllAsync(CancellationToken.None));
        Assert.Contains("holds the lock", e.Message);
        Assert.Empty(http.Requests);
    }
}
