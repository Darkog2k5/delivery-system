using TrackingService.Models;

namespace TrackingService.Services;

/// <summary>
/// Quyết định mức chi tiết hành trình trả về cho người tra cứu.
/// - FULL: Admin, Shop chủ đơn, tài xế đang được gán đơn (đã đăng nhập, Gateway gắn X-User-*).
/// - PUBLIC_VERIFIED: người tra cứu nhập đúng 4 số cuối SĐT người nhận – thấy thêm tên viết tắt
///   của người nhận / tài xế và SĐT đã che.
/// - PUBLIC: chỉ có mã vận đơn – chỉ thấy trạng thái, quận/bưu cục, thời gian và ngày giao dự kiến;
///   không lộ tên người nhận, tên tài xế, SĐT, mã khách hàng, tên shop, hàng hóa, tiền COD/cước, địa chỉ chi tiết.
/// </summary>
public static class TrackingViewPolicy
{
    public const string Full = "FULL";
    public const string PublicVerified = "PUBLIC_VERIFIED";
    public const string Public = "PUBLIC";

    /// <summary>
    /// So khớp 4 số cuối SĐT người nhận (bỏ qua khoảng trắng, dấu chấm, +84...). Sai định dạng hoặc
    /// đơn không có SĐT → false.
    /// </summary>
    public static bool ReceiverPhoneMatches(TrackingReadModel model, string? last4)
    {
        if (string.IsNullOrWhiteSpace(last4)) return false;
        var input = last4.Trim();
        if (input.Length != 4 || !input.All(char.IsAsciiDigit)) return false;
        var digits = new string((model.ReceiverPhone ?? string.Empty).Where(char.IsAsciiDigit).ToArray());
        if (digits.Length < 4) return false;
        return System.Security.Cryptography.CryptographicOperations.FixedTimeEquals(
            System.Text.Encoding.ASCII.GetBytes(digits[^4..]),
            System.Text.Encoding.ASCII.GetBytes(input));
    }

    public static bool CanSeeFull(TrackingReadModel model, string? userCode, string? role)
    {
        if (string.IsNullOrWhiteSpace(userCode) || string.IsNullOrWhiteSpace(role)) return false;
        var r = role.Trim().ToUpperInvariant();
        if (r is "ROLE_ADMIN" or "ADMIN") return true;
        if (r is "ROLE_CUSTOMER" or "CUSTOMER")
            return string.Equals(model.CustomerCode, userCode, StringComparison.OrdinalIgnoreCase);
        if (r is "ROLE_SHIPPER" or "SHIPPER")
            return string.Equals(model.AssignedShipperCode, userCode, StringComparison.OrdinalIgnoreCase);
        return false;
    }

    /// <summary>Bản đầy đủ cho người có quyền (SĐT người nhận vẫn được che một phần).</summary>
    public static TrackingReadModel ToFull(TrackingReadModel model)
    {
        model.ReceiverPhone = string.IsNullOrWhiteSpace(model.ReceiverPhone) ? null : NotificationService.MaskPhone(model.ReceiverPhone);
        model.DetailLevel = Full;
        return model;
    }

    /// <summary>
    /// Bản rút gọn cho trang tra cứu công khai. <paramref name="phoneVerified"/> = người tra cứu đã nhập đúng
    /// 4 số cuối SĐT người nhận → được thấy tên viết tắt; nếu không, mọi thông tin về người đều bị ẩn.
    /// </summary>
    public static TrackingReadModel ToPublic(TrackingReadModel m, bool phoneVerified = false)
    {
        return new TrackingReadModel
        {
            MongoId = null,
            TrackingCode = m.TrackingCode,
            CustomerCode = string.Empty,
            SenderName = string.Empty,
            SenderDistrict = m.SenderDistrict,
            ReceiverName = phoneVerified ? MaskPersonName(m.ReceiverName) : string.Empty,
            ReceiverDistrict = m.ReceiverDistrict,
            // SĐT che dạng 090****777 lộ 3/4 số dùng để xác minh → chỉ trả sau khi đã xác minh.
            ReceiverPhone = phoneVerified && !string.IsNullOrWhiteSpace(m.ReceiverPhone) ? NotificationService.MaskPhone(m.ReceiverPhone) : null,
            ItemName = string.Empty,
            CodAmount = 0,
            ShippingFee = 0,
            CurrentStatus = m.CurrentStatus,
            HubCode = m.HubCode,
            AssignedShipperCode = null,
            AssignedShipperName = phoneVerified && !string.IsNullOrWhiteSpace(m.AssignedShipperName) ? MaskPersonName(m.AssignedShipperName) : null,
            DeliveryAttempts = m.DeliveryAttempts,
            FailReason = m.FailReason,
            ProofImageUrl = null,
            ReceiverSignature = null,
            EstimatedDeliveryFrom = m.EstimatedDeliveryFrom,
            EstimatedDeliveryTo = m.EstimatedDeliveryTo,
            RouteType = m.RouteType,
            Timeline = m.Timeline.Select(t => new TrackingTimelineItem
            {
                EventId = t.EventId,
                Status = t.Status,
                Title = string.IsNullOrWhiteSpace(t.Title) ? TrackingProjectorService.MapStatusTitle(t.Status) : t.Title,
                Description = PublicDescription(m, t),
                Location = PublicLocation(m, t),
                ActorCode = string.Empty,
                HubCode = t.HubCode,
                OccurredAt = t.OccurredAt,
            }).ToList(),
            CreatedAt = m.CreatedAt,
            UpdatedAt = m.UpdatedAt,
            DetailLevel = phoneVerified ? PublicVerified : Public,
        };
    }

    /// <summary>"Nguyễn Thị Lan" → "Lan (N. T.)" – giữ tên gọi, chỉ lấy chữ cái đầu của họ và tên đệm.</summary>
    public static string MaskPersonName(string? fullName)
    {
        var parts = (fullName ?? string.Empty).Split(' ', StringSplitOptions.RemoveEmptyEntries);
        if (parts.Length == 0) return string.Empty;
        var given = parts[^1];
        if (parts.Length == 1) return given;
        var initials = string.Join(' ', parts[..^1].Select(p => char.ToUpperInvariant(p[0]) + "."));
        return $"{given} ({initials})";
    }

    private static string PublicLocation(TrackingReadModel m, TrackingTimelineItem t)
    {
        if (!string.IsNullOrWhiteSpace(t.Location) && t.Location.StartsWith("HUB-", StringComparison.OrdinalIgnoreCase))
            return t.Location;
        return t.Status switch
        {
            "CREATED" or "WAITING_FOR_PICKUP" or "PICKED_UP" or "CANCELLED" => m.SenderDistrict,
            "OUT_FOR_DELIVERY" or "DELIVERED" or "FAILED" => m.ReceiverDistrict,
            "RETURNED" => m.SenderDistrict,
            _ => t.HubCode ?? m.HubCode,
        };
    }

    // Mô tả gốc do các service khác ghi (có thể chứa họ tên, địa chỉ, lý do hủy...) → sinh lại mô tả trung tính.
    private static string PublicDescription(TrackingReadModel m, TrackingTimelineItem t) => t.Status switch
    {
        "CREATED" => $"Đơn hàng được tạo tại {m.SenderDistrict}",
        "WAITING_FOR_PICKUP" => "Đã điều phối tài xế đến lấy hàng",
        "PICKED_UP" => $"Tài xế đã lấy hàng tại {m.SenderDistrict}",
        "IN_TRANSIT" => $"Kiện hàng đang được trung chuyển tại {t.HubCode ?? m.HubCode}",
        "OUT_FOR_DELIVERY" => $"Tài xế đang giao hàng đến {m.ReceiverDistrict}",
        "DELIVERED" => $"Đã giao hàng thành công tại {m.ReceiverDistrict}",
        "FAILED" => "Giao hàng không thành công, hệ thống sẽ sắp xếp giao lại hoặc hoàn hàng",
        "RETURNING" => "Đơn hàng đang được hoàn về người gửi",
        "CANCELLED" => "Đơn hàng đã bị hủy",
        "RETURNED" => "Đơn hàng đã được hoàn về người gửi",
        _ => TrackingProjectorService.MapStatusTitle(t.Status),
    };
}
