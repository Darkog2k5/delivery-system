using TrackingService.Models;
using TrackingService.Repositories;

namespace TrackingService.Services;

public class TrackingApiException : Exception
{
    public int Status { get; }
    public string ErrorCode { get; }

    public TrackingApiException(int status, string errorCode, string message) : base(message)
    {
        Status = status;
        ErrorCode = errorCode;
    }
}

/// <summary>UC15 (thông báo in-app, đã đọc/chưa đọc) + UC32 (xếp hàng SMS/Email vào outbox).</summary>
public class NotificationService
{
    private readonly ITrackingRepository _repo;
    private readonly IContactResolver _contacts;
    private readonly string _webBaseUrl;

    public NotificationService(ITrackingRepository repo, IContactResolver contacts, IConfiguration? config = null)
    {
        _repo = repo;
        _contacts = contacts;
        _webBaseUrl = (config?["WEB_BASE_URL"] ?? Environment.GetEnvironmentVariable("WEB_BASE_URL") ?? "http://localhost:3000").TrimEnd('/');
    }

    // ---------- In-app ----------

    public async Task NotifyInAppAsync(string targetUserCode, string? trackingCode, string title, string message,
        string category, DateTime at)
    {
        if (string.IsNullOrWhiteSpace(targetUserCode)) return;
        await _repo.InsertNotificationAsync(new NotificationDocument
        {
            TargetUserCode = targetUserCode,
            TrackingCode = trackingCode ?? string.Empty,
            Title = title,
            Message = message,
            Category = category,
            IsRead = false,
            CreatedAt = at
        });
    }

    public Task<List<NotificationDocument>> ListAsync(string userCode) => _repo.GetNotificationsByUserAsync(userCode);

    public Task<long> UnreadCountAsync(string userCode) => _repo.CountUnreadAsync(userCode);

    public async Task<NotificationDocument> MarkReadAsync(string notificationId, string userCode)
    {
        var n = await _repo.GetNotificationAsync(notificationId);
        if (n == null)
            throw new TrackingApiException(404, "ERR_NOTIFICATION_NOT_FOUND", "Không tìm thấy thông báo");
        if (!string.Equals(n.TargetUserCode, userCode, StringComparison.OrdinalIgnoreCase))
            throw new TrackingApiException(403, "ERR_NOT_NOTIFICATION_OWNER", "Bạn không thể thao tác thông báo của người khác");
        if (!n.IsRead)
        {
            var now = DateTime.UtcNow;
            await _repo.MarkReadAsync(notificationId, now);
            n.IsRead = true;
            n.ReadAt = now;
        }
        return n;
    }

    public Task<long> MarkAllReadAsync(string userCode) => _repo.MarkAllReadAsync(userCode, DateTime.UtcNow);

    // ---------- notification.requested ----------

    public async Task<List<OutboxMessage>> HandleRequestAsync(NotificationRequestInput input)
    {
        if (string.IsNullOrWhiteSpace(input.Title) || string.IsNullOrWhiteSpace(input.Message))
            throw new TrackingApiException(400, "ERR_VALIDATION", "Thiếu tiêu đề hoặc nội dung thông báo");
        if (string.IsNullOrWhiteSpace(input.TargetUserCode)
            && string.IsNullOrWhiteSpace(input.RecipientPhone)
            && string.IsNullOrWhiteSpace(input.RecipientEmail))
            throw new TrackingApiException(400, "ERR_VALIDATION", "Cần targetUserCode hoặc recipientPhone/recipientEmail");

        var channels = (input.Channels ?? new List<string>())
            .Select(c => c.Trim().ToUpperInvariant())
            .Where(c => c.Length > 0 && c != "IN_APP")
            .Distinct()
            .ToList();
        var unknown = channels.FirstOrDefault(c => !OutboxChannels.All.Contains(c));
        if (unknown != null)
            throw new TrackingApiException(400, "ERR_INVALID_CHANNEL", $"Kênh '{unknown}' không được hỗ trợ (SMS, EMAIL)");

        var eventId = string.IsNullOrWhiteSpace(input.EventId) ? null : input.EventId.Trim();
        if (eventId != null && await _repo.EventExistsAsync(eventId)) return new List<OutboxMessage>();

        var at = input.OccurredAt ?? DateTime.UtcNow;
        var category = string.IsNullOrWhiteSpace(input.Category) ? "SYSTEM" : input.Category!;
        await NotifyInAppAsync(input.TargetUserCode, input.TrackingCode, input.Title, input.Message, category, at);

        var queued = new List<OutboxMessage>();
        if (channels.Count > 0)
        {
            ContactInfo? contact = null;
            if (!string.IsNullOrWhiteSpace(input.TargetUserCode)
                && ((channels.Contains(OutboxChannels.Sms) && string.IsNullOrWhiteSpace(input.RecipientPhone))
                    || (channels.Contains(OutboxChannels.Email) && string.IsNullOrWhiteSpace(input.RecipientEmail))))
            {
                contact = await _contacts.ResolveAsync(input.TargetUserCode);
            }
            foreach (var channel in channels)
            {
                var recipient = channel == OutboxChannels.Sms
                    ? FirstNonEmpty(input.RecipientPhone, contact?.Phone)
                    : FirstNonEmpty(input.RecipientEmail, contact?.Email);
                var body = channel == OutboxChannels.Sms
                    ? $"SPX: {input.Title}. {input.Message}"
                    : BuildEmailBody(contact?.FullName, input.Message, input.TrackingCode);
                queued.Add(await EnqueueAsync(channel, recipient, input.TargetUserCode, input.Title, body,
                    input.TrackingCode, category, at));
            }
        }

        if (eventId != null)
        {
            await _repo.AppendEventAsync(new TrackingEventDocument
            {
                EventId = eventId,
                EventType = input.EventType ?? "notification.requested",
                TrackingCode = input.TrackingCode ?? string.Empty,
                Description = input.Title,
                ActorCode = "SYSTEM",
                OccurredAt = at
            });
        }
        return queued;
    }

    // ---------- Outbox ----------

    public async Task<OutboxMessage> EnqueueAsync(string channel, string? recipient, string? targetUserCode,
        string? subject, string body, string? trackingCode, string category, DateTime at)
    {
        var msg = new OutboxMessage
        {
            Channel = channel,
            TargetUserCode = string.IsNullOrWhiteSpace(targetUserCode) ? null : targetUserCode,
            Recipient = recipient ?? string.Empty,
            Subject = subject,
            Body = body,
            TrackingCode = string.IsNullOrWhiteSpace(trackingCode) ? null : trackingCode,
            Category = category,
            CreatedAt = at,
            NextAttemptAt = at
        };
        if (string.IsNullOrWhiteSpace(recipient))
        {
            msg.Status = OutboxStatuses.Failed;
            msg.LastError = "ERR_CONTACT_NOT_FOUND";
            msg.Logs.Add(new OutboxAttemptLog
            {
                Attempt = 0,
                Success = false,
                Provider = SimulatedMessageSender.ProviderName(channel),
                ErrorCode = "ERR_CONTACT_NOT_FOUND",
                Detail = channel == OutboxChannels.Sms ? "Tài khoản chưa có số điện thoại" : "Tài khoản chưa có email",
                At = at
            });
        }
        await _repo.InsertOutboxAsync(msg);
        return msg;
    }

    /// <summary>SMS cho người nhận ở các mốc quan trọng (đang giao / đã giao / giao thất bại).</summary>
    public async Task<OutboxMessage?> QueueReceiverSmsAsync(TrackingReadModel model, DateTime at)
    {
        if (string.IsNullOrWhiteSpace(model.ReceiverPhone)) return null;
        var link = $"{_webBaseUrl}/track?code={model.TrackingCode}";
        string? body = model.CurrentStatus switch
        {
            "OUT_FOR_DELIVERY" => $"SPX: Don {model.TrackingCode} dang duoc giao den ban"
                                  + (string.IsNullOrWhiteSpace(model.AssignedShipperName) ? "" : $" boi shipper {RemoveDiacritics(model.AssignedShipperName!)}")
                                  + (model.CodAmount > 0 ? $". Vui long chuan bi {FormatVnd(model.CodAmount)}d tien thu ho" : "")
                                  + $". Theo doi: {link}",
            "DELIVERED" => $"SPX: Don {model.TrackingCode} da giao thanh cong. Cam on ban da su dung SPX. Danh gia: {link}",
            "FAILED" => $"SPX: Giao don {model.TrackingCode} khong thanh cong"
                        + (string.IsNullOrWhiteSpace(model.FailReason) ? "" : $" ({RemoveDiacritics(model.FailReason!)})")
                        + $". Shipper se lien he giao lai. Chi tiet: {link}",
            _ => null
        };
        if (body == null) return null;
        return await EnqueueAsync(OutboxChannels.Sms, model.ReceiverPhone, null, null, body,
            model.TrackingCode, "RECEIVER_SMS", at);
    }

    public Task<List<OutboxMessage>> QueryOutboxAsync(string? channel, string? status, string? trackingCode, int limit)
    {
        var ch = string.IsNullOrWhiteSpace(channel) ? null : channel.Trim().ToUpperInvariant();
        var st = string.IsNullOrWhiteSpace(status) ? null : status.Trim().ToUpperInvariant();
        if (ch != null && !OutboxChannels.All.Contains(ch))
            throw new TrackingApiException(400, "ERR_INVALID_CHANNEL", $"Kênh '{channel}' không hợp lệ");
        if (st != null && st != OutboxStatuses.Pending && st != OutboxStatuses.Sent && st != OutboxStatuses.Failed)
            throw new TrackingApiException(400, "ERR_INVALID_STATUS", $"Trạng thái '{status}' không hợp lệ");
        var code = string.IsNullOrWhiteSpace(trackingCode) ? null : trackingCode.Trim().ToUpperInvariant();
        return _repo.QueryOutboxAsync(ch, st, code, Math.Clamp(limit, 1, 200));
    }

    public async Task<OutboxMessage> PrepareRetryAsync(string messageId)
    {
        var msg = await _repo.GetOutboxAsync(messageId)
                  ?? throw new TrackingApiException(404, "ERR_OUTBOX_NOT_FOUND", "Không tìm thấy tin nhắn trong outbox");
        if (msg.Status == OutboxStatuses.Sent)
            throw new TrackingApiException(409, "ERR_OUTBOX_ALREADY_SENT", "Tin nhắn đã gửi thành công, không thể gửi lại");
        if (msg.Status == OutboxStatuses.Pending)
            throw new TrackingApiException(409, "ERR_OUTBOX_IN_PROGRESS", "Tin nhắn đang trong hàng đợi gửi");
        if (string.IsNullOrWhiteSpace(msg.Recipient))
            throw new TrackingApiException(422, "ERR_CONTACT_NOT_FOUND", "Không có người nhận hợp lệ để gửi lại");
        msg.Status = OutboxStatuses.Pending;
        msg.MaxAttempts = msg.Attempts + 3;
        msg.NextAttemptAt = DateTime.UtcNow;
        return msg;
    }

    public static string MaskPhone(string? phone)
    {
        if (string.IsNullOrWhiteSpace(phone)) return string.Empty;
        var p = phone.Trim();
        return p.Length <= 6 ? new string('*', p.Length) : p[..3] + new string('*', p.Length - 6) + p[^3..];
    }

    public static string FormatVnd(long amount) =>
        amount.ToString("#,0", System.Globalization.CultureInfo.InvariantCulture).Replace(',', '.');

    private static string? FirstNonEmpty(params string?[] values) => values.FirstOrDefault(v => !string.IsNullOrWhiteSpace(v));

    private static string BuildEmailBody(string? fullName, string message, string? trackingCode)
    {
        var greet = string.IsNullOrWhiteSpace(fullName) ? "Xin chào," : $"Xin chào {fullName},";
        var tail = string.IsNullOrWhiteSpace(trackingCode) ? "" : $"\n\nMã vận đơn: {trackingCode}";
        return $"{greet}\n\n{message}{tail}\n\nTrân trọng,\nSPX Express";
    }

    public static string RemoveDiacritics(string text)
    {
        var normalized = text.Replace('đ', 'd').Replace('Đ', 'D').Normalize(System.Text.NormalizationForm.FormD);
        var sb = new System.Text.StringBuilder(normalized.Length);
        foreach (var ch in normalized)
        {
            if (System.Globalization.CharUnicodeInfo.GetUnicodeCategory(ch) != System.Globalization.UnicodeCategory.NonSpacingMark)
                sb.Append(ch);
        }
        return sb.ToString().Normalize(System.Text.NormalizationForm.FormC);
    }
}
