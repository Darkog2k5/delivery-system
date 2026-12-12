using TrackingService.Models;
using TrackingService.Repositories;

namespace TrackingService.Services;

/// <summary>Xử lý hàng đợi outbox: gửi qua provider mô phỏng, ghi log từng lần thử, retry với backoff.</summary>
public class OutboxProcessor
{
    private static readonly TimeSpan[] Backoff = { TimeSpan.FromSeconds(5), TimeSpan.FromSeconds(15), TimeSpan.FromSeconds(45) };
    private readonly ITrackingRepository _repo;
    private readonly SimulatedMessageSender _sender;

    public OutboxProcessor(ITrackingRepository repo, SimulatedMessageSender sender)
    {
        _repo = repo;
        _sender = sender;
    }

    public async Task<int> ProcessDueAsync(DateTime now, int batchSize = 50)
    {
        var due = await _repo.GetDueOutboxAsync(now, batchSize);
        foreach (var msg in due)
        {
            await AttemptAsync(msg, now);
        }
        return due.Count;
    }

    public async Task AttemptAsync(OutboxMessage msg, DateTime now)
    {
        var result = _sender.Send(msg);
        msg.Attempts++;
        msg.Logs.Add(new OutboxAttemptLog
        {
            Attempt = msg.Attempts,
            Success = result.Success,
            Provider = SimulatedMessageSender.ProviderName(msg.Channel),
            ErrorCode = result.ErrorCode,
            Detail = result.Detail,
            At = now
        });

        if (result.Success)
        {
            msg.Status = OutboxStatuses.Sent;
            msg.SentAt = now;
            msg.ProviderMessageId = result.ProviderMessageId;
            msg.LastError = null;
        }
        else if (result.Retryable && msg.Attempts < msg.MaxAttempts)
        {
            msg.Status = OutboxStatuses.Pending;
            msg.LastError = result.ErrorCode;
            msg.NextAttemptAt = now.Add(Backoff[Math.Min(msg.Attempts - 1, Backoff.Length - 1)]);
        }
        else
        {
            msg.Status = OutboxStatuses.Failed;
            msg.LastError = result.ErrorCode;
        }
        await _repo.UpdateOutboxAsync(msg);
    }
}

public class OutboxDispatcherService : BackgroundService
{
    private readonly IServiceProvider _sp;
    private readonly ILogger<OutboxDispatcherService> _logger;
    private readonly TimeSpan _interval;

    public OutboxDispatcherService(IServiceProvider sp, ILogger<OutboxDispatcherService> logger, IConfiguration config)
    {
        _sp = sp;
        _logger = logger;
        var raw = config["OUTBOX_INTERVAL_SECONDS"] ?? Environment.GetEnvironmentVariable("OUTBOX_INTERVAL_SECONDS");
        _interval = TimeSpan.FromSeconds(int.TryParse(raw, out var s) && s > 0 ? s : 2);
    }

    protected override async Task ExecuteAsync(CancellationToken stoppingToken)
    {
        while (!stoppingToken.IsCancellationRequested)
        {
            try
            {
                using var scope = _sp.CreateScope();
                var processor = scope.ServiceProvider.GetRequiredService<OutboxProcessor>();
                await processor.ProcessDueAsync(DateTime.UtcNow);
            }
            catch (Exception ex)
            {
                _logger.LogWarning("Outbox dispatcher lỗi: {Message}", ex.Message);
            }
            try { await Task.Delay(_interval, stoppingToken); } catch (TaskCanceledException) { }
        }
    }
}
