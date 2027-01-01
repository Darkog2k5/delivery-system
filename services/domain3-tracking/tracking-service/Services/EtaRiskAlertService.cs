using TrackingService.Models;
using TrackingService.Repositories;

namespace TrackingService.Services;

/// <summary>Periodically warns the shop, assigned shipper, and operations when an active order is near or past its ETA window.</summary>
public class EtaRiskAlertService : BackgroundService
{
    private static readonly TimeSpan VietnamOffset = TimeSpan.FromHours(7);
    private readonly IServiceProvider _serviceProvider;
    private readonly ILogger<EtaRiskAlertService> _logger;
    private readonly TimeSpan _interval;
    private readonly string _adminUserCode;

    public EtaRiskAlertService(IServiceProvider serviceProvider, ILogger<EtaRiskAlertService> logger, IConfiguration config)
    {
        _serviceProvider = serviceProvider;
        _logger = logger;
        var rawInterval = config["ETA_RISK_CHECK_INTERVAL_SECONDS"]
                          ?? Environment.GetEnvironmentVariable("ETA_RISK_CHECK_INTERVAL_SECONDS");
        _interval = TimeSpan.FromSeconds(int.TryParse(rawInterval, out var seconds) && seconds > 0 ? seconds : 900);
        _adminUserCode = (config["ETA_RISK_ADMIN_USER_CODE"]
                          ?? Environment.GetEnvironmentVariable("ETA_RISK_ADMIN_USER_CODE")
                          ?? "ADMIN_01").Trim();
    }

    protected override async Task ExecuteAsync(CancellationToken stoppingToken)
    {
        while (!stoppingToken.IsCancellationRequested)
        {
            try
            {
                await ScanAsync(stoppingToken);
            }
            catch (OperationCanceledException) when (stoppingToken.IsCancellationRequested)
            {
                break;
            }
            catch (Exception ex)
            {
                _logger.LogWarning(ex, "ETA risk scan failed");
            }

            try { await Task.Delay(_interval, stoppingToken); }
            catch (TaskCanceledException) { }
        }
    }

    private async Task ScanAsync(CancellationToken stoppingToken)
    {
        using var scope = _serviceProvider.CreateScope();
        var repo = scope.ServiceProvider.GetRequiredService<ITrackingRepository>();
        var notifications = scope.ServiceProvider.GetRequiredService<NotificationService>();
        var now = DateTime.UtcNow;
        var localToday = now + VietnamOffset;
        var throughDate = localToday.Date.AddDays(1).ToString("yyyy-MM-dd");
        var candidates = await repo.GetEtaRiskCandidatesAsync(throughDate);

        foreach (var order in candidates)
        {
            stoppingToken.ThrowIfCancellationRequested();
            if (!DateOnly.TryParse(order.EstimatedDeliveryTo, out var etaTo)) continue;

            var eventId = $"eta-risk-{order.TrackingCode}-{etaTo:yyyyMMdd}";
            if (await repo.EventExistsAsync(eventId)) continue;

            var isPastEta = DateOnly.FromDateTime(localToday) > etaTo;
            var message = isPastEta
                ? $"Đơn {order.TrackingCode} đã quá ngày giao dự kiến {etaTo:dd/MM/yyyy} nhưng vẫn ở trạng thái {order.CurrentStatus}. Vui lòng kiểm tra và xử lý."
                : $"Đơn {order.TrackingCode} có nguy cơ trễ hạn: mốc giao dự kiến kết thúc ngày {etaTo:dd/MM/yyyy}, trạng thái hiện tại là {order.CurrentStatus}. Vui lòng theo dõi sát.";

            var recipients = new[] { order.CustomerCode, order.AssignedShipperCode, _adminUserCode }
                .Where(code => !string.IsNullOrWhiteSpace(code))
                .Distinct(StringComparer.OrdinalIgnoreCase);
            foreach (var recipient in recipients)
            {
                await notifications.NotifyInAppAsync(recipient!, order.TrackingCode,
                    isPastEta ? "Vận đơn đã quá mốc giao dự kiến" : "Cảnh báo nguy cơ trễ hạn",
                    message, "ETA_RISK", now);
            }

            await repo.AppendEventAsync(new TrackingEventDocument
            {
                EventId = eventId,
                EventType = "eta.risk.alerted",
                TrackingCode = order.TrackingCode,
                OrderStatus = order.CurrentStatus,
                Description = message,
                Location = order.HubCode,
                ActorCode = "ETA_MONITOR",
                HubCode = order.HubCode,
                OccurredAt = now
            });
        }
    }
}
