using TrackingService.Models;
using TrackingService.Repositories;

namespace TrackingService.Services;

public class TrackingProjectorService
{
    private readonly ITrackingRepository _repo;
    private readonly NotificationService _notifications;

    public TrackingProjectorService(ITrackingRepository repo, NotificationService? notifications = null)
    {
        _repo = repo;
        _notifications = notifications ?? new NotificationService(repo, new StaticContactResolver(Array.Empty<ContactInfo>()));
    }

    public async Task ApplyEventAsync(TrackingEventInput input)
    {
        if (string.IsNullOrWhiteSpace(input.TrackingCode)) return;

        var eventId = string.IsNullOrWhiteSpace(input.EventId)
            ? $"evt-{Guid.NewGuid():N}"
            : input.EventId.Trim();

        if (await _repo.EventExistsAsync(eventId))
        {
            return;
        }

        var occurredAt = input.OccurredAt ?? DateTime.UtcNow;
        var trackingCode = input.TrackingCode.Trim().ToUpperInvariant();
        var model = await _repo.GetByTrackingCodeAsync(trackingCode);
        var previousStatus = model?.CurrentStatus;
        var previousShipper = model?.AssignedShipperCode;

        if (model == null)
        {
            model = new TrackingReadModel
            {
                TrackingCode = trackingCode,
                CustomerCode = input.CustomerCode ?? "SHOP_01",
                SenderName = input.SenderName ?? input.CustomerName ?? "Shop",
                SenderDistrict = input.SenderDistrict ?? "Quận 1",
                ReceiverName = input.ReceiverName ?? "Người nhận",
                ReceiverDistrict = input.ReceiverDistrict ?? "Quận 1",
                ReceiverPhone = string.IsNullOrWhiteSpace(input.ReceiverPhone) ? null : input.ReceiverPhone.Trim(),
                AssignedShipperCode = string.IsNullOrWhiteSpace(input.AssignedShipperCode) ? null : input.AssignedShipperCode,
                AssignedShipperName = string.IsNullOrWhiteSpace(input.AssignedShipperName) ? null : input.AssignedShipperName,
                ItemName = input.ItemName ?? "Kiện hàng",
                CodAmount = input.CodAmount ?? 0,
                ShippingFee = input.ShippingFee ?? 0,
                CurrentStatus = string.IsNullOrWhiteSpace(input.OrderStatus) ? "CREATED" : input.OrderStatus,
                HubCode = input.HubCode ?? "HUB-Q1",
                EstimatedDeliveryFrom = input.EstimatedDeliveryFrom,
                EstimatedDeliveryTo = input.EstimatedDeliveryTo,
                RouteType = input.RouteType,
                CreatedAt = occurredAt,
                UpdatedAt = occurredAt,
                Timeline = new List<TrackingTimelineItem>()
            };
        }
        else
        {
            if (!string.IsNullOrWhiteSpace(input.OrderStatus))
                model.CurrentStatus = input.OrderStatus;
            if (!string.IsNullOrWhiteSpace(input.HubCode))
                model.HubCode = input.HubCode;
            if (!string.IsNullOrWhiteSpace(input.AssignedShipperCode))
                model.AssignedShipperCode = input.AssignedShipperCode;
            if (!string.IsNullOrWhiteSpace(input.AssignedShipperName))
                model.AssignedShipperName = input.AssignedShipperName;
            if (input.DeliveryAttempts.HasValue)
                model.DeliveryAttempts = input.DeliveryAttempts.Value;
            if (input.FailReason != null)
                model.FailReason = input.FailReason;
            if (input.ProofImageUrl != null)
                model.ProofImageUrl = input.ProofImageUrl;
            if (input.ReceiverSignature != null)
                model.ReceiverSignature = input.ReceiverSignature;
            if (!string.IsNullOrWhiteSpace(input.EstimatedDeliveryFrom))
                model.EstimatedDeliveryFrom = input.EstimatedDeliveryFrom;
            if (!string.IsNullOrWhiteSpace(input.EstimatedDeliveryTo))
                model.EstimatedDeliveryTo = input.EstimatedDeliveryTo;
            if (!string.IsNullOrWhiteSpace(input.RouteType))
                model.RouteType = input.RouteType;
            if (!string.IsNullOrWhiteSpace(input.ReceiverPhone))
                model.ReceiverPhone = input.ReceiverPhone.Trim();
            model.UpdatedAt = occurredAt;
        }

        var statusTitle = string.Equals(input.EventType, "order.eta.recalculated", StringComparison.OrdinalIgnoreCase)
            ? "Đã cập nhật ngày giao dự kiến"
            : MapStatusTitle(model.CurrentStatus);
        var description = !string.IsNullOrWhiteSpace(input.Description)
            ? input.Description
            : $"Cập nhật trạng thái: {statusTitle}";
        var location = !string.IsNullOrWhiteSpace(input.Location)
            ? input.Location
            : model.HubCode;

        model.Timeline.Add(new TrackingTimelineItem
        {
            EventId = eventId,
            Status = model.CurrentStatus,
            Title = statusTitle,
            Description = description,
            Location = location,
            ActorCode = input.ActorCode ?? "SYSTEM",
            HubCode = model.HubCode,
            OccurredAt = occurredAt
        });

        model.Timeline = model.Timeline
            .OrderByDescending(t => t.OccurredAt)
            .ToList();

        await _repo.UpsertReadModelAsync(model);

        await _repo.AppendEventAsync(new TrackingEventDocument
        {
            EventId = eventId,
            EventType = input.EventType ?? "status.updated",
            TrackingCode = trackingCode,
            OrderStatus = model.CurrentStatus,
            Description = description,
            Location = location,
            ActorCode = input.ActorCode ?? "SYSTEM",
            HubCode = model.HubCode,
            OccurredAt = occurredAt
        });

        // UC15 - chủ shop luôn nhận thông báo đổi trạng thái
        await _notifications.NotifyInAppAsync(model.CustomerCode, trackingCode,
            $"[{trackingCode}] {statusTitle}", description, "ORDER_STATUS", occurredAt);

        // UC15 - shipper nhận thông báo khi được gán đơn mới / đơn của mình bị hủy
        var shipper = model.AssignedShipperCode;
        if (!string.IsNullOrWhiteSpace(shipper))
        {
            if (model.CurrentStatus == "WAITING_FOR_PICKUP"
                && (previousStatus != "WAITING_FOR_PICKUP" || !string.Equals(previousShipper, shipper, StringComparison.OrdinalIgnoreCase)))
            {
                await _notifications.NotifyInAppAsync(shipper, trackingCode,
                    $"[{trackingCode}] Bạn được giao đơn lấy hàng mới",
                    $"Lấy hàng tại {model.SenderName} ({model.SenderDistrict}) giao đến {model.ReceiverDistrict}."
                    + (model.CodAmount > 0 ? $" Thu hộ {NotificationService.FormatVnd(model.CodAmount)}đ." : ""),
                    "SHIPPER_TASK", occurredAt);
            }
            else if ((model.CurrentStatus == "IN_TRANSIT" || model.CurrentStatus == "FAILED")
                && (description.StartsWith("Đã phân công ", StringComparison.Ordinal)
                    || description.StartsWith("Đã hẹn giao lại ", StringComparison.Ordinal)))
            {
                await _notifications.NotifyInAppAsync(shipper, trackingCode,
                    $"[{trackingCode}] Bạn được phân công giao hàng", description, "SHIPPER_TASK", occurredAt);
            }
            else if (model.CurrentStatus == "CANCELLED" && previousStatus != "CANCELLED")
            {
                await _notifications.NotifyInAppAsync(shipper, trackingCode,
                    $"[{trackingCode}] Đơn hàng đã bị hủy",
                    "Đơn đã được gỡ khỏi lộ trình của bạn. " + description,
                    "SHIPPER_TASK", occurredAt);
            }
        }

        // UC32 - SMS cho người nhận ở các mốc giao hàng
        if (model.CurrentStatus != previousStatus
            && model.CurrentStatus is "OUT_FOR_DELIVERY" or "DELIVERED" or "FAILED")
        {
            await _notifications.QueueReceiverSmsAsync(model, occurredAt);
        }
    }

    /// <summary>Các routing key được chiếu vào read model hành trình.</summary>
    public static readonly HashSet<string> ProjectedRoutingKeys = new(StringComparer.OrdinalIgnoreCase)
    {
        "order.created", "order.cancelled", "order.eta.recalculated", "dispatch.status.updated"
    };

    public static string MapStatusTitle(string status) => status switch
    {
        "CREATED" => "Đơn hàng đã được tạo",
        "WAITING_FOR_PICKUP" => "Đã điều phối tài xế chờ lấy hàng",
        "PICKED_UP" => "Shipper đã lấy hàng thành công",
        "IN_TRANSIT" => "Đang luân chuyển qua trạm trung chuyển",
        "OUT_FOR_DELIVERY" => "Shipper đang giao hàng đến người nhận",
        "DELIVERED" => "Giao hàng thành công",
        "FAILED" => "Giao hàng không thành công",
        "RETURNING" => "Đang hoàn hàng về người gửi",
        "RETURNED" => "Đã hoàn hàng về người gửi",
        "CANCELLED" => "Đơn hàng đã bị hủy",
        _ => status
    };
}
