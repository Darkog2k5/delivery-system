using Microsoft.AspNetCore.Mvc;
using TrackingService.Models;
using TrackingService.Repositories;
using TrackingService.Services;

namespace TrackingService.Controllers;

[ApiController]
[Route("api/tracking")]
public class TrackingController : ControllerBase
{
    private readonly ITrackingRepository _repo;
    private readonly TrackingProjectorService _projector;
    private readonly PhoneVerificationGuard _phoneGuard;

    public TrackingController(ITrackingRepository repo, TrackingProjectorService projector, PhoneVerificationGuard phoneGuard)
    {
        _repo = repo;
        _projector = projector;
        _phoneGuard = phoneGuard;
    }

    [HttpGet("health")]
    public IActionResult Health()
    {
        return Ok(ApiResponse<object>.Ok(new { service = "tracking-service", status = "UP" }));
    }

    [HttpGet("recent/public")]
    public async Task<IActionResult> GetRecentPublic()
    {
        var items = await _repo.GetRecentAsync(12);
        var summaries = items.Select(x => new PublicTrackingSummary(
            x.TrackingCode,
            x.CurrentStatus,
            x.SenderDistrict,
            x.ReceiverDistrict,
            x.ItemName,
            x.EstimatedDeliveryFrom,
            x.EstimatedDeliveryTo,
            x.RouteType,
            x.UpdatedAt
        )).ToList();
        return Ok(ApiResponse<List<PublicTrackingSummary>>.Ok(summaries));
    }

    /// <summary>
    /// Tra cứu theo mã. Công khai, nhưng chỉ Admin / Shop chủ đơn / tài xế được gán (Gateway gắn X-User-*)
    /// mới nhận bản đầy đủ; người khác nhận bản rút gọn (TrackingViewPolicy). Người nhận gửi kèm
    /// header X-Receiver-Phone-Last4 (4 số cuối SĐT người nhận) để thấy thêm tên viết tắt (PUBLIC_VERIFIED).
    /// Gửi qua header thay vì query string để 4 số không nằm trong access log / lịch sử trình duyệt.
    /// </summary>
    [HttpGet("{trackingCode}")]
    public async Task<IActionResult> TrackByCode(
        string trackingCode,
        [FromHeader(Name = "X-User-Code")] string? userCode = null,
        [FromHeader(Name = "X-User-Role")] string? userRole = null,
        [FromHeader(Name = "X-Receiver-Phone-Last4")] string? phoneLast4 = null)
    {
        var model = await _repo.GetByTrackingCodeAsync(trackingCode);
        if (model == null)
        {
            return NotFound(ApiResponse<object>.Error(
                404,
                $"Không tìm thấy thông tin vận đơn '{trackingCode}'",
                new { errorCode = "ERR_TRACKING_NOT_FOUND", trackingCode }
            ));
        }
        if (TrackingViewPolicy.CanSeeFull(model, userCode, userRole))
        {
            return Ok(ApiResponse<TrackingReadModel>.Ok(TrackingViewPolicy.ToFull(model)));
        }
        if (string.IsNullOrWhiteSpace(phoneLast4))
        {
            return Ok(ApiResponse<TrackingReadModel>.Ok(TrackingViewPolicy.ToPublic(model)));
        }

        var key = model.TrackingCode;
        var locked = _phoneGuard.LockedSeconds(key);
        if (locked > 0)
        {
            Response.Headers.RetryAfter = locked.ToString();
            return StatusCode(429, ApiResponse<object>.Error(
                429,
                $"Nhập sai số điện thoại quá nhiều lần. Vui lòng thử lại sau {Math.Ceiling(locked / 60.0)} phút",
                new { errorCode = "ERR_PHONE_VERIFY_LOCKED", retryAfterSeconds = locked }));
        }
        if (!TrackingViewPolicy.ReceiverPhoneMatches(model, phoneLast4))
        {
            var remaining = _phoneGuard.RegisterFailure(key);
            return StatusCode(403, ApiResponse<object>.Error(
                403,
                remaining > 0
                    ? $"4 số cuối điện thoại người nhận không đúng. Còn {remaining} lần thử"
                    : $"4 số cuối điện thoại người nhận không đúng. Đã tạm khóa xác minh {PhoneVerificationGuard.Window.TotalMinutes:0} phút",
                new { errorCode = "ERR_PHONE_VERIFY_FAILED", remainingAttempts = remaining }));
        }
        _phoneGuard.Reset(key);
        return Ok(ApiResponse<TrackingReadModel>.Ok(TrackingViewPolicy.ToPublic(model, phoneVerified: true)));
    }

    [HttpPost("internal/events")]
    public async Task<IActionResult> ReceiveInternalEvent([FromBody] TrackingEventInput input)
    {
        if (!string.IsNullOrWhiteSpace(input.EventType) && !TrackingProjectorService.ProjectedRoutingKeys.Contains(input.EventType))
        {
            return Ok(ApiResponse<object>.Ok(new { synced = false, ignored = input.EventType }));
        }
        await _projector.ApplyEventAsync(input);
        return Ok(ApiResponse<object>.Ok(new { synced = true }));
    }
}

[ApiController]
[Route("api/notifications")]
public class NotificationsController : ControllerBase
{
    private readonly NotificationService _notifications;
    private readonly OutboxProcessor _outbox;

    public NotificationsController(NotificationService notifications, OutboxProcessor outbox)
    {
        _notifications = notifications;
        _outbox = outbox;
    }

    private string? CurrentUser(string? headerUserCode, string? queryUserCode) =>
        !string.IsNullOrWhiteSpace(headerUserCode) ? headerUserCode : queryUserCode;

    private IActionResult Fail(TrackingApiException ex) =>
        StatusCode(ex.Status, ApiResponse<object>.Error(ex.Status, ex.Message, new { errorCode = ex.ErrorCode }));

    private IActionResult Unauthenticated() =>
        StatusCode(401, ApiResponse<object>.Error(401, "Thiếu thông tin người dùng", new { errorCode = "ERR_UNAUTHENTICATED" }));

    private IActionResult? RequireAdmin(string? role)
    {
        if (string.IsNullOrWhiteSpace(role)
            || role.Equals("ROLE_ADMIN", StringComparison.OrdinalIgnoreCase)
            || role.Equals("ADMIN", StringComparison.OrdinalIgnoreCase)) return null;
        return StatusCode(403, ApiResponse<object>.Error(403, "Chỉ quản trị viên được xem nhật ký gửi tin", new { errorCode = "ERR_FORBIDDEN" }));
    }

    [HttpGet("my")]
    public async Task<IActionResult> GetMyNotifications(
        [FromHeader(Name = "X-User-Code")] string? headerUserCode,
        [FromQuery] string? userCode)
    {
        var target = CurrentUser(headerUserCode, userCode) ?? "SHOP_01";
        var list = await _notifications.ListAsync(target);
        return Ok(ApiResponse<List<NotificationDocument>>.Ok(list));
    }

    [HttpGet("my/unread-count")]
    public async Task<IActionResult> UnreadCount(
        [FromHeader(Name = "X-User-Code")] string? headerUserCode,
        [FromQuery] string? userCode)
    {
        var target = CurrentUser(headerUserCode, userCode);
        if (target == null) return Unauthenticated();
        var count = await _notifications.UnreadCountAsync(target);
        return Ok(ApiResponse<object>.Ok(new { unread = count }));
    }

    [HttpPatch("{notificationId}/read")]
    public async Task<IActionResult> MarkRead(string notificationId,
        [FromHeader(Name = "X-User-Code")] string? headerUserCode,
        [FromQuery] string? userCode)
    {
        var target = CurrentUser(headerUserCode, userCode);
        if (target == null) return Unauthenticated();
        try
        {
            var n = await _notifications.MarkReadAsync(notificationId, target);
            return Ok(ApiResponse<NotificationDocument>.Ok(n, "Đã đánh dấu đã đọc"));
        }
        catch (TrackingApiException ex)
        {
            return Fail(ex);
        }
    }

    [HttpPatch("my/read-all")]
    public async Task<IActionResult> MarkAllRead(
        [FromHeader(Name = "X-User-Code")] string? headerUserCode,
        [FromQuery] string? userCode)
    {
        var target = CurrentUser(headerUserCode, userCode);
        if (target == null) return Unauthenticated();
        var updated = await _notifications.MarkAllReadAsync(target);
        return Ok(ApiResponse<object>.Ok(new { updated }, $"Đã đánh dấu {updated} thông báo là đã đọc"));
    }

    /// <summary>HTTP fallback cho sự kiện notification.requested (khi RabbitMQ không khả dụng).</summary>
    [HttpPost("internal/requests")]
    public async Task<IActionResult> ReceiveRequest([FromBody] NotificationRequestInput input)
    {
        try
        {
            var queued = await _notifications.HandleRequestAsync(input);
            return Ok(ApiResponse<object>.Ok(new { accepted = true, queued = queued.Select(q => new { q.MessageId, q.Channel, q.Status }) }));
        }
        catch (TrackingApiException ex)
        {
            return Fail(ex);
        }
    }

    // ---------- UC32: nhật ký SMS/Email (admin) ----------

    [HttpGet("outbox")]
    public async Task<IActionResult> Outbox(
        [FromHeader(Name = "X-User-Role")] string? role,
        [FromQuery] string? channel, [FromQuery] string? status, [FromQuery] string? trackingCode,
        [FromQuery] int limit = 100)
    {
        if (RequireAdmin(role) is { } denied) return denied;
        try
        {
            var items = await _notifications.QueryOutboxAsync(channel, status, trackingCode, limit);
            var summary = new
            {
                total = items.Count,
                sent = items.Count(i => i.Status == OutboxStatuses.Sent),
                pending = items.Count(i => i.Status == OutboxStatuses.Pending),
                failed = items.Count(i => i.Status == OutboxStatuses.Failed)
            };
            return Ok(ApiResponse<object>.Ok(new { summary, items }));
        }
        catch (TrackingApiException ex)
        {
            return Fail(ex);
        }
    }

    [HttpPost("outbox/{messageId}/retry")]
    public async Task<IActionResult> Retry(string messageId, [FromHeader(Name = "X-User-Role")] string? role)
    {
        if (RequireAdmin(role) is { } denied) return denied;
        try
        {
            var msg = await _notifications.PrepareRetryAsync(messageId);
            await _outbox.AttemptAsync(msg, DateTime.UtcNow);
            var message = msg.Status == OutboxStatuses.Sent ? "Gửi lại thành công" : $"Gửi lại thất bại ({msg.LastError})";
            return Ok(ApiResponse<OutboxMessage>.Ok(msg, message));
        }
        catch (TrackingApiException ex)
        {
            return Fail(ex);
        }
    }
}
