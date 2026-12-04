using Microsoft.Extensions.Options;

namespace ArkSpaceTrace.CatalogServer.Services;

/// <summary>The keep-alive's last request, for the status page.</summary>
public sealed class KeepAliveStatus
{
    private readonly Lock _gate = new();

    public DateTimeOffset? LastAt { get; private set; }
    public bool? LastOk { get; private set; }
    public string? LastResult { get; private set; }

    public void Record(DateTimeOffset at, bool ok, string result)
    {
        lock (_gate) { LastAt = at; LastOk = ok; LastResult = result; }
    }
}

/// <summary>
/// Requests Server:KeepAlive:Url on a timer. A host that stops idle sites (IIS and Plesk after 20 minutes by
/// default) then sees traffic and keeps the process running, and with it the background refresh. Off when no
/// URL is set. Each request is one GET to this site; the body is not read.
/// </summary>
public sealed class KeepAliveService(
    IHttpClientFactory httpFactory,
    IOptions<ServerOptions> options,
    KeepAliveStatus status,
    TimeProvider time,
    ILogger<KeepAliveService> logger) : BackgroundService
{
    public const string ClientName = "keepalive";
    public const int TimeoutSeconds = 30;

    private bool _failing;

    protected override async Task ExecuteAsync(CancellationToken stoppingToken)
    {
        var o = options.Value.KeepAlive;
        if (o.EffectiveUrl is null) return;
        var interval = TimeSpan.FromMinutes(o.EffectiveIntervalMinutes);
        logger.LogInformation("Keep-alive: {Url} every {Minutes} min", o.EffectiveUrl, o.EffectiveIntervalMinutes);
        // The first request comes after a minute, so the status page soon says whether the address works.
        var delay = interval < TimeSpan.FromMinutes(1) ? interval : TimeSpan.FromMinutes(1);
        try
        {
            while (!stoppingToken.IsCancellationRequested)
            {
                await Task.Delay(delay, time, stoppingToken);
                delay = interval;
                await PingOnceAsync(stoppingToken);
            }
        }
        catch (OperationCanceledException) when (stoppingToken.IsCancellationRequested)
        {
            // shutting down
        }
    }

    /// <summary>One request; the outcome goes to <see cref="KeepAliveStatus"/>. A failure is logged once per streak.</summary>
    public async Task PingOnceAsync(CancellationToken ct)
    {
        if (options.Value.KeepAlive.EffectiveUrl is not { } url) return;
        bool ok;
        string result;
        try
        {
            using var client = httpFactory.CreateClient(ClientName);
            using var response = await client.GetAsync(url, HttpCompletionOption.ResponseHeadersRead, ct);
            ok = response.IsSuccessStatusCode;
            result = $"HTTP {(int)response.StatusCode}";
        }
        catch (HttpRequestException e)
        {
            ok = false;
            result = e.Message;
        }
        catch (TaskCanceledException) when (!ct.IsCancellationRequested)
        {
            ok = false;
            result = $"no answer within {TimeoutSeconds} seconds";
        }
        status.Record(time.GetUtcNow(), ok, result);
        if (!ok && !_failing) logger.LogWarning("Keep-alive request to {Url} failed: {Result}", url, result);
        else if (ok && _failing) logger.LogInformation("Keep-alive requests to {Url} work again", url);
        _failing = !ok;
    }
}
