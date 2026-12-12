using TrackingService.Models;
using TrackingService.Repositories;
using TrackingService.Services;
using Xunit;

namespace TrackingService.Tests;

public class TrackingProjectorTests
{
    [Fact]
    public async Task ApplyEvent_UpdatesCqrsReadModelAndCreatesTimelineAndNotification()
    {
        var tempDir = Path.Combine(Path.GetTempPath(), "fdeli-tracking-test-" + Guid.NewGuid().ToString("N"));
        var repo = new FileTrackingRepository(tempDir);
        var seeder = new TrackingSeedService(repo);
        await seeder.SeedAsync();

        var seeded = await repo.GetByTrackingCodeAsync("FDL20260501089");
        Assert.NotNull(seeded);
        Assert.Equal("IN_TRANSIT", seeded!.CurrentStatus);
        Assert.NotNull(seeded.EstimatedDeliveryFrom);
        Assert.NotNull(seeded.EstimatedDeliveryTo);
        Assert.True(seeded.Timeline.Count >= 4);

        var projector = new TrackingProjectorService(repo);
        await projector.ApplyEventAsync(new TrackingEventInput
        {
            EventId = "evt-test-1",
            EventType = "dispatch.status.updated",
            TrackingCode = "FDL20260501089",
            OrderStatus = "OUT_FOR_DELIVERY",
            Location = "TP. Thủ Đức",
            Description = "Shipper đang đi giao hàng",
            ActorCode = "SHIPPER_01"
        });

        var updated = await repo.GetByTrackingCodeAsync("FDL20260501089");
        Assert.NotNull(updated);
        Assert.Equal("OUT_FOR_DELIVERY", updated!.CurrentStatus);
        Assert.Equal("Shipper đang đi giao hàng", updated.Timeline.First().Description);

        var notifications = await repo.GetNotificationsByUserAsync("SHOP_01");
        Assert.NotEmpty(notifications);

        Directory.Delete(tempDir, true);
    }

    [Fact]
    public async Task OrderCancelledEvent_ProjectsCancelledStatusAndNotifiesShop()
    {
        var tempDir = Path.Combine(Path.GetTempPath(), "spx-tracking-test-" + Guid.NewGuid().ToString("N"));
        var repo = new FileTrackingRepository(tempDir);
        await new TrackingSeedService(repo).SeedAsync();

        var projector = new TrackingProjectorService(repo);
        await projector.ApplyEventAsync(new TrackingEventInput
        {
            EventId = "evt-cancel-1",
            EventType = "order.cancelled",
            TrackingCode = "SPX20260501001",
            OrderStatus = "CANCELLED",
            Description = "Đơn hàng đã bị hủy. Lý do: Khách đổi ý",
            ActorCode = "SHOP_01"
        });

        var updated = await repo.GetByTrackingCodeAsync("SPX20260501001");
        Assert.NotNull(updated);
        Assert.Equal("CANCELLED", updated!.CurrentStatus);
        Assert.Equal("Đơn hàng đã bị hủy", updated.Timeline.First().Title);

        var notifications = await repo.GetNotificationsByUserAsync("SHOP_01");
        Assert.Contains(notifications, n => n.TrackingCode == "SPX20260501001" && n.Title.Contains("đã bị hủy"));

        Directory.Delete(tempDir, true);
    }

    [Fact]
    public async Task MissingTrackingCode_ReturnsNull()
    {
        var tempDir = Path.Combine(Path.GetTempPath(), "fdeli-tracking-test-" + Guid.NewGuid().ToString("N"));
        var repo = new FileTrackingRepository(tempDir);
        var seeder = new TrackingSeedService(repo);
        await seeder.SeedAsync();

        var missing = await repo.GetByTrackingCodeAsync("FDL999");
        Assert.Null(missing);

        Directory.Delete(tempDir, true);
    }
}
