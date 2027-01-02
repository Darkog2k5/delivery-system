using TrackingService.Models;
using TrackingService.Repositories;
using TrackingService.Services;
using Xunit;

namespace TrackingService.Tests;

public class EtaIncidentTests
{
    [Fact]
    public async Task RevisedEtaUpdatesTimelineAndRiskQueryExcludesCompletedOrders()
    {
        var dir = Path.Combine(Path.GetTempPath(), "fdeli-eta-" + Guid.NewGuid().ToString("N"));
        try
        {
            var repo = new FileTrackingRepository(dir);
            var projector = new TrackingProjectorService(repo);
            foreach (var (code, status, eta) in new[] {
                ("ACTIVE", "FAILED", "2027-01-01"),
                ("DONE", "DELIVERED", "2027-01-01"),
                ("FUTURE", "IN_TRANSIT", "2027-02-01") })
                await projector.ApplyEventAsync(new TrackingEventInput {
                    EventId = code, EventType = "order.created", TrackingCode = code,
                    CustomerCode = "SHOP_01", OrderStatus = status, EstimatedDeliveryTo = eta });
            Assert.Equal("ACTIVE", Assert.Single(await repo.GetEtaRiskCandidatesAsync("2027-01-03")).TrackingCode);
            await projector.ApplyEventAsync(new TrackingEventInput {
                EventId = "revised", EventType = "order.eta.recalculated", TrackingCode = "ACTIVE",
                EstimatedDeliveryFrom = "2027-01-04", EstimatedDeliveryTo = "2027-01-05" });
            var updated = await repo.GetByTrackingCodeAsync("ACTIVE");
            Assert.Equal("FAILED", updated!.CurrentStatus);
            Assert.Equal("2027-01-05", updated.EstimatedDeliveryTo);
            Assert.Contains(updated.Timeline, item => item.Title == "Đã cập nhật ngày giao dự kiến");
            Assert.Empty(await repo.GetEtaRiskCandidatesAsync("2027-01-03"));
        }
        finally { if (Directory.Exists(dir)) Directory.Delete(dir, true); }
    }
}
