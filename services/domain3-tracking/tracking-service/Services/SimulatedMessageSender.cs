using System.Text.RegularExpressions;
using TrackingService.Models;

namespace TrackingService.Services;

public record SendResult(bool Success, bool Retryable, string? ErrorCode, string Detail, string? ProviderMessageId);

/// <summary>
/// UC32 - Nhà cung cấp SMS/Email mô phỏng (không gửi thật). Kiểm tra định dạng người nhận,
/// giới hạn độ dài, và giả lập lỗi tạm thời để minh hoạ cơ chế retry:
///   - SĐT 0999999999 hoặc email chứa "+fail" luôn trả lỗi PROVIDER_TIMEOUT (có thể retry).
/// </summary>
public class SimulatedMessageSender
{
    public const int SmsMaxLength = 480; // tối đa 3 segment GSM-7 nối
    public const string FailingPhone = "0999999999";
    private static readonly Regex VnPhone = new(@"^(0|\+84)(3|5|7|8|9)\d{8}$", RegexOptions.Compiled);
    private static readonly Regex Email = new(@"^[^@\s]+@[^@\s]+\.[A-Za-z]{2,}$", RegexOptions.Compiled);
    private readonly ILogger<SimulatedMessageSender>? _logger;

    public SimulatedMessageSender(ILogger<SimulatedMessageSender>? logger = null)
    {
        _logger = logger;
    }

    public static string ProviderName(string channel) => channel == OutboxChannels.Sms ? "SIM-SMS-GW" : "SIM-SMTP";

    public static bool IsValidPhone(string? phone) => phone != null && VnPhone.IsMatch(phone.Replace(" ", ""));
    public static bool IsValidEmail(string? email) => email != null && Email.IsMatch(email.Trim());

    public SendResult Send(OutboxMessage msg)
    {
        if (msg.Channel == OutboxChannels.Sms)
        {
            var phone = msg.Recipient.Replace(" ", "");
            if (!IsValidPhone(phone))
                return new SendResult(false, false, "ERR_INVALID_PHONE", $"Số điện thoại '{msg.Recipient}' không hợp lệ", null);
            if (msg.Body.Length > SmsMaxLength)
                return new SendResult(false, false, "ERR_SMS_TOO_LONG", $"Nội dung SMS dài {msg.Body.Length} ký tự (> {SmsMaxLength})", null);
            if (phone == FailingPhone)
                return new SendResult(false, true, "PROVIDER_TIMEOUT", "Gateway SMS mô phỏng không phản hồi (timeout)", null);
        }
        else if (msg.Channel == OutboxChannels.Email)
        {
            if (!IsValidEmail(msg.Recipient))
                return new SendResult(false, false, "ERR_INVALID_EMAIL", $"Email '{msg.Recipient}' không hợp lệ", null);
            if (msg.Recipient.Contains("+fail", StringComparison.OrdinalIgnoreCase))
                return new SendResult(false, true, "PROVIDER_TIMEOUT", "SMTP mô phỏng từ chối kết nối (timeout)", null);
        }
        else
        {
            return new SendResult(false, false, "ERR_UNKNOWN_CHANNEL", $"Kênh '{msg.Channel}' không được hỗ trợ", null);
        }

        var providerId = $"{(msg.Channel == OutboxChannels.Sms ? "SMS" : "EML")}-{Guid.NewGuid().ToString("N")[..12].ToUpperInvariant()}";
        _logger?.LogInformation("[{Provider}] -> {Recipient} | {Subject} | {Body}",
            ProviderName(msg.Channel), msg.Recipient, msg.Subject ?? "-", msg.Body);
        return new SendResult(true, false, null, "Đã chấp nhận bởi nhà cung cấp mô phỏng", providerId);
    }
}
