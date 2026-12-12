using TrackingService.Models;
using TrackingService.Repositories;
using TrackingService.Services;
using Xunit;

namespace TrackingService.Tests;

public class NotificationOutboxTests : IDisposable
{
    private readonly string _dir = Path.Combine(Path.GetTempPath(), "spx-notif-test-" + Guid.NewGuid().ToString("N"));
    private readonly FileTrackingRepository _repo;
    private readonly NotificationService _notifications;
    private readonly TrackingProjectorService _projector;
    private readonly OutboxProcessor _processor;

    public NotificationOutboxTests()
    {
        _repo = new FileTrackingRepository(_dir);
        var contacts = new StaticContactResolver(new[]
        {
            new ContactInfo("SHOP_01", "Shop Thời Trang", "0901234567", "shop01@spx.vn"),
            new ContactInfo("SHOP_FAIL", "Shop Lỗi", "0999999999", "broken+fail@spx.vn"),
            new ContactInfo("SHOP_NOMAIL", "Shop", "0901111111", null)
        });
        _notifications = new NotificationService(_repo, contacts);
        _projector = new TrackingProjectorService(_repo, _notifications);
        _processor = new OutboxProcessor(_repo, new SimulatedMessageSender());
    }

    public void Dispose()
    {
        try { Directory.Delete(_dir, true); } catch { /* ignore */ }
    }

    private Task Apply(string id, string code, string status, string? shipper = null, string? phone = null, string? type = null) =>
        _projector.ApplyEventAsync(new TrackingEventInput
        {
            EventId = id,
            EventType = type ?? "dispatch.status.updated",
            TrackingCode = code,
            CustomerCode = "SHOP_01",
            SenderName = "Shop A",
            ReceiverPhone = phone,
            OrderStatus = status,
            AssignedShipperCode = shipper,
            AssignedShipperName = shipper == null ? null : "Nguyễn Văn Tài",
            CodAmount = 150000
        });

    [Fact]
    public async Task UnreadCount_MarkRead_OwnerCheck_And_MarkAll()
    {
        await Apply("e1", "SPXT1", "CREATED", type: "order.created");
        await Apply("e2", "SPXT1", "WAITING_FOR_PICKUP", shipper: "SHIPPER_01");

        Assert.Equal(2, await _notifications.UnreadCountAsync("SHOP_01"));
        var shipperList = await _notifications.ListAsync("SHIPPER_01");
        Assert.Single(shipperList);
        Assert.Equal("SHIPPER_TASK", shipperList[0].Category);
        Assert.Contains("thu hộ 150.000đ", shipperList[0].Message, StringComparison.OrdinalIgnoreCase);

        var first = (await _notifications.ListAsync("SHOP_01")).First();
        var ex = await Assert.ThrowsAsync<TrackingApiException>(() => _notifications.MarkReadAsync(first.NotificationId, "SHOP_02"));
        Assert.Equal("ERR_NOT_NOTIFICATION_OWNER", ex.ErrorCode);
        var nf = await Assert.ThrowsAsync<TrackingApiException>(() => _notifications.MarkReadAsync("nope", "SHOP_01"));
        Assert.Equal(404, nf.Status);

        var read = await _notifications.MarkReadAsync(first.NotificationId, "SHOP_01");
        Assert.True(read.IsRead);
        Assert.NotNull(read.ReadAt);
        Assert.Equal(1, await _notifications.UnreadCountAsync("SHOP_01"));

        Assert.Equal(1, await _notifications.MarkAllReadAsync("SHOP_01"));
        Assert.Equal(0, await _notifications.UnreadCountAsync("SHOP_01"));
        Assert.Equal(1, await _notifications.UnreadCountAsync("SHIPPER_01"));
    }

    [Fact]
    public async Task Reassign_NotifiesNewShipper_Cancel_NotifiesAssignedShipper()
    {
        await Apply("a1", "SPXT2", "CREATED", type: "order.created");
        await Apply("a2", "SPXT2", "WAITING_FOR_PICKUP", shipper: "SHIPPER_01");
        await Apply("a3", "SPXT2", "WAITING_FOR_PICKUP", shipper: "SHIPPER_02");
        await Apply("a4", "SPXT2", "CANCELLED", type: "order.cancelled");

        Assert.Single(await _notifications.ListAsync("SHIPPER_01"));
        var s2 = await _notifications.ListAsync("SHIPPER_02");
        Assert.Equal(2, s2.Count);
        Assert.Contains(s2, n => n.Title.Contains("đã bị hủy"));
    }

    [Fact]
    public async Task ReceiverSms_QueuedOnDeliveryMilestones_AndSentBySimulator()
    {
        await Apply("r1", "SPXT3", "CREATED", phone: "0912345678", type: "order.created");
        await Apply("r2", "SPXT3", "OUT_FOR_DELIVERY", shipper: "SHIPPER_01");
        await Apply("r2", "SPXT3", "OUT_FOR_DELIVERY", shipper: "SHIPPER_01"); // trùng eventId -> bỏ qua
        await Apply("r3", "SPXT3", "DELIVERED", shipper: "SHIPPER_01");

        var queued = await _notifications.QueryOutboxAsync("SMS", null, "spxt3", 50);
        Assert.Equal(2, queued.Count);
        Assert.All(queued, m => Assert.Equal("0912345678", m.Recipient));
        Assert.Contains(queued, m => m.Body.Contains("150.000d") && m.Body.Contains("Nguyen Van Tai"));

        Assert.Equal(2, await _processor.ProcessDueAsync(DateTime.UtcNow.AddSeconds(1)));
        var sent = await _notifications.QueryOutboxAsync(null, "SENT", "SPXT3", 50);
        Assert.Equal(2, sent.Count);
        Assert.All(sent, m => Assert.StartsWith("SMS-", m.ProviderMessageId));

        var model = await _repo.GetByTrackingCodeAsync("SPXT3");
        Assert.Equal("0912345678", model!.ReceiverPhone);
        Assert.Equal("091****678", NotificationService.MaskPhone(model.ReceiverPhone));
    }

    [Fact]
    public async Task NotificationRequest_ResolvesContacts_ValidatesAndIsIdempotent()
    {
        var queued = await _notifications.HandleRequestAsync(new NotificationRequestInput
        {
            EventId = "n1", TargetUserCode = "SHOP_01", Title = "Khiếu nại đã xử lý",
            Message = "Bạn được bồi thường 50.000đ", Category = "COMPLAINT", Channels = new() { "email", "SMS" }
        });
        Assert.Equal(2, queued.Count);
        Assert.Contains(queued, q => q.Channel == "EMAIL" && q.Recipient == "shop01@spx.vn" && q.Body.Contains("Shop Thời Trang"));
        Assert.Contains(queued, q => q.Channel == "SMS" && q.Recipient == "0901234567");

        var again = await _notifications.HandleRequestAsync(new NotificationRequestInput
        {
            EventId = "n1", TargetUserCode = "SHOP_01", Title = "x", Message = "y", Channels = new() { "EMAIL" }
        });
        Assert.Empty(again);
        Assert.Single(await _notifications.ListAsync("SHOP_01"));

        var noMail = await _notifications.HandleRequestAsync(new NotificationRequestInput
        {
            TargetUserCode = "SHOP_NOMAIL", Title = "t", Message = "m", Channels = new() { "EMAIL" }
        });
        Assert.Equal("FAILED", noMail[0].Status);
        Assert.Equal("ERR_CONTACT_NOT_FOUND", noMail[0].LastError);

        var bad = await Assert.ThrowsAsync<TrackingApiException>(() => _notifications.HandleRequestAsync(
            new NotificationRequestInput { TargetUserCode = "SHOP_01", Title = "t", Message = "m", Channels = new() { "FAX" } }));
        Assert.Equal("ERR_INVALID_CHANNEL", bad.ErrorCode);
        var empty = await Assert.ThrowsAsync<TrackingApiException>(() => _notifications.HandleRequestAsync(
            new NotificationRequestInput { Title = "t", Message = "m" }));
        Assert.Equal("ERR_VALIDATION", empty.ErrorCode);
    }

    [Fact]
    public async Task TransientFailure_RetriesWithBackoff_ThenFails_ThenManualRetryAllowed()
    {
        var queued = await _notifications.HandleRequestAsync(new NotificationRequestInput
        {
            TargetUserCode = "SHOP_FAIL", Title = "t", Message = "m", Channels = new() { "SMS" }
        });
        var id = queued[0].MessageId;
        var t = DateTime.UtcNow.AddSeconds(1);

        await _processor.ProcessDueAsync(t);
        var m = await _repo.GetOutboxAsync(id);
        Assert.Equal("PENDING", m!.Status);
        Assert.Equal(1, m.Attempts);
        Assert.Equal("PROVIDER_TIMEOUT", m.LastError);
        Assert.Equal(0, await _processor.ProcessDueAsync(t.AddSeconds(1))); // chưa tới hạn backoff

        await _processor.ProcessDueAsync(t.AddSeconds(6));
        await _processor.ProcessDueAsync(t.AddSeconds(30));
        m = await _repo.GetOutboxAsync(id);
        Assert.Equal("FAILED", m!.Status);
        Assert.Equal(3, m.Attempts);
        Assert.Equal(3, m.Logs.Count);

        var retry = await _notifications.PrepareRetryAsync(id);
        Assert.Equal("PENDING", retry.Status);
        Assert.Equal(6, retry.MaxAttempts);
        await _processor.AttemptAsync(retry, DateTime.UtcNow);
        Assert.Equal(4, retry.Attempts);

        var invalid = await _notifications.EnqueueAsync("SMS", "12345", null, null, "hi", null, "TEST", DateTime.UtcNow);
        await _processor.AttemptAsync(invalid, DateTime.UtcNow);
        Assert.Equal("FAILED", invalid.Status);
        Assert.Equal("ERR_INVALID_PHONE", invalid.LastError);
        Assert.Equal(1, invalid.Attempts); // lỗi định dạng không retry

        var ok = await _notifications.EnqueueAsync("EMAIL", "a@b.vn", null, "s", "b", null, "TEST", DateTime.UtcNow);
        await _processor.AttemptAsync(ok, DateTime.UtcNow);
        var sentEx = await Assert.ThrowsAsync<TrackingApiException>(() => _notifications.PrepareRetryAsync(ok.MessageId));
        Assert.Equal("ERR_OUTBOX_ALREADY_SENT", sentEx.ErrorCode);
    }

    [Fact]
    public void Formatting_Helpers()
    {
        Assert.Equal("Nguyen Van Tai Duc", NotificationService.RemoveDiacritics("Nguyễn Văn Tài Đức"));
        Assert.Equal("1.250.000", NotificationService.FormatVnd(1250000));
        Assert.True(SimulatedMessageSender.IsValidPhone("+84912345678"));
        Assert.False(SimulatedMessageSender.IsValidPhone("0212345678"));
        Assert.True(SimulatedMessageSender.IsValidEmail("x.y@spx.vn"));
        Assert.False(SimulatedMessageSender.IsValidEmail("x@y"));
    }
}
