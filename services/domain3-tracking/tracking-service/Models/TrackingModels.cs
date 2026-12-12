using System.Text.Json.Serialization;
using MongoDB.Bson;
using MongoDB.Bson.Serialization.Attributes;

namespace TrackingService.Models;

public record ApiResponse<T>(
    [property: JsonPropertyName("status")] int Status,
    [property: JsonPropertyName("message")] string Message,
    [property: JsonPropertyName("data")] T Data
)
{
    public static ApiResponse<T> Ok(T data, string message = "Success") => new(200, message, data);
    public static ApiResponse<T> Error(int status, string message, T data) => new(status, message, data);
}

public class TrackingTimelineItem
{
    public string EventId { get; set; } = string.Empty;
    public string Status { get; set; } = string.Empty;
    public string Title { get; set; } = string.Empty;
    public string Description { get; set; } = string.Empty;
    public string Location { get; set; } = string.Empty;
    public string ActorCode { get; set; } = string.Empty;
    public string? HubCode { get; set; }
    public DateTime OccurredAt { get; set; } = DateTime.UtcNow;
}

public class TrackingReadModel
{
    [BsonId]
    [BsonRepresentation(BsonType.ObjectId)]
    [JsonIgnore]
    public string? MongoId { get; set; } = ObjectId.GenerateNewId().ToString();

    public string TrackingCode { get; set; } = string.Empty;
    public string CustomerCode { get; set; } = string.Empty;
    public string SenderName { get; set; } = string.Empty;
    public string SenderDistrict { get; set; } = string.Empty;
    public string ReceiverName { get; set; } = string.Empty;
    public string ReceiverDistrict { get; set; } = string.Empty;
    public string? ReceiverPhone { get; set; }
    public string ItemName { get; set; } = string.Empty;
    public long CodAmount { get; set; }
    public long ShippingFee { get; set; }
    public string CurrentStatus { get; set; } = string.Empty;
    public string HubCode { get; set; } = string.Empty;
    public string? AssignedShipperCode { get; set; }
    public string? AssignedShipperName { get; set; }
    public int DeliveryAttempts { get; set; }
    public string? FailReason { get; set; }
    public string? ProofImageUrl { get; set; }
    public string? ReceiverSignature { get; set; }
    public string? EstimatedDeliveryFrom { get; set; }
    public string? EstimatedDeliveryTo { get; set; }
    public string? RouteType { get; set; }
    public List<TrackingTimelineItem> Timeline { get; set; } = new();
    public DateTime CreatedAt { get; set; } = DateTime.UtcNow;
    public DateTime UpdatedAt { get; set; } = DateTime.UtcNow;

    /// <summary>FULL (chủ đơn / tài xế được gán / Admin) hoặc PUBLIC (bản rút gọn). Không lưu xuống DB.</summary>
    [BsonIgnore]
    public string DetailLevel { get; set; } = "FULL";
}

public class TrackingEventDocument
{
    [BsonId]
    [BsonRepresentation(BsonType.ObjectId)]
    [JsonIgnore]
    public string? MongoId { get; set; } = ObjectId.GenerateNewId().ToString();

    public string EventId { get; set; } = string.Empty;
    public string EventType { get; set; } = string.Empty;
    public string TrackingCode { get; set; } = string.Empty;
    public string OrderStatus { get; set; } = string.Empty;
    public string Description { get; set; } = string.Empty;
    public string Location { get; set; } = string.Empty;
    public string ActorCode { get; set; } = string.Empty;
    public string? HubCode { get; set; }
    public DateTime OccurredAt { get; set; } = DateTime.UtcNow;
}

public class NotificationDocument
{
    [BsonId]
    [BsonRepresentation(BsonType.ObjectId)]
    [JsonIgnore]
    public string? MongoId { get; set; } = ObjectId.GenerateNewId().ToString();

    public string NotificationId { get; set; } = Guid.NewGuid().ToString("N");
    public string TargetUserCode { get; set; } = string.Empty;
    public string TrackingCode { get; set; } = string.Empty;
    public string Title { get; set; } = string.Empty;
    public string Message { get; set; } = string.Empty;
    public string Category { get; set; } = "ORDER_STATUS";
    public bool IsRead { get; set; }
    public DateTime? ReadAt { get; set; }
    public DateTime CreatedAt { get; set; } = DateTime.UtcNow;
}

public static class OutboxChannels
{
    public const string Sms = "SMS";
    public const string Email = "EMAIL";
    public static readonly string[] All = { Sms, Email };
}

public static class OutboxStatuses
{
    public const string Pending = "PENDING";
    public const string Sent = "SENT";
    public const string Failed = "FAILED";
}

/// <summary>UC32 - bản ghi SMS/Email đi ra (outbox) kèm log gửi của nhà cung cấp mô phỏng.</summary>
public class OutboxMessage
{
    [BsonId]
    [BsonRepresentation(BsonType.ObjectId)]
    [JsonIgnore]
    public string? MongoId { get; set; } = ObjectId.GenerateNewId().ToString();

    public string MessageId { get; set; } = Guid.NewGuid().ToString("N");
    public string Channel { get; set; } = OutboxChannels.Sms;
    public string? TargetUserCode { get; set; }
    public string Recipient { get; set; } = string.Empty;
    public string? Subject { get; set; }
    public string Body { get; set; } = string.Empty;
    public string? TrackingCode { get; set; }
    public string Category { get; set; } = "ORDER_STATUS";
    public string Status { get; set; } = OutboxStatuses.Pending;
    public int Attempts { get; set; }
    public int MaxAttempts { get; set; } = 3;
    public string? LastError { get; set; }
    public string? ProviderMessageId { get; set; }
    public List<OutboxAttemptLog> Logs { get; set; } = new();
    public DateTime NextAttemptAt { get; set; } = DateTime.UtcNow;
    public DateTime CreatedAt { get; set; } = DateTime.UtcNow;
    public DateTime? SentAt { get; set; }
}

public class OutboxAttemptLog
{
    public int Attempt { get; set; }
    public bool Success { get; set; }
    public string Provider { get; set; } = string.Empty;
    public string? ErrorCode { get; set; }
    public string Detail { get; set; } = string.Empty;
    public DateTime At { get; set; } = DateTime.UtcNow;
}

public class NotificationRequestInput
{
    public string? EventId { get; set; }
    public string? EventType { get; set; }
    public string TargetUserCode { get; set; } = string.Empty;
    public string Title { get; set; } = string.Empty;
    public string Message { get; set; } = string.Empty;
    public string? TrackingCode { get; set; }
    public string? Category { get; set; }
    public List<string>? Channels { get; set; }
    /// <summary>Gửi thẳng tới SĐT/email (vd người nhận không có tài khoản).</summary>
    public string? RecipientPhone { get; set; }
    public string? RecipientEmail { get; set; }
    public DateTime? OccurredAt { get; set; }
}

public record ContactInfo(string UserCode, string? FullName, string? Phone, string? Email);

public class TrackingEventInput
{
    public string? EventId { get; set; }
    public string? EventType { get; set; }
    public string TrackingCode { get; set; } = string.Empty;
    public string? CustomerCode { get; set; }
    public string? CustomerName { get; set; }
    public string? SenderName { get; set; }
    public string? SenderDistrict { get; set; }
    public string? ReceiverName { get; set; }
    public string? ReceiverDistrict { get; set; }
    public string? ReceiverPhone { get; set; }
    public string? ItemName { get; set; }
    public long? CodAmount { get; set; }
    public long? ShippingFee { get; set; }
    public string OrderStatus { get; set; } = string.Empty;
    public string? HubCode { get; set; }
    public string? AssignedShipperCode { get; set; }
    public string? AssignedShipperName { get; set; }
    public int? DeliveryAttempts { get; set; }
    public string? FailReason { get; set; }
    public string? ProofImageUrl { get; set; }
    public string? ReceiverSignature { get; set; }
    public string? EstimatedDeliveryFrom { get; set; }
    public string? EstimatedDeliveryTo { get; set; }
    public string? RouteType { get; set; }
    public string? Location { get; set; }
    public string? Description { get; set; }
    public string? ActorCode { get; set; }
    public DateTime? OccurredAt { get; set; }
}

public record PublicTrackingSummary(
    string TrackingCode,
    string CurrentStatus,
    string SenderDistrict,
    string ReceiverDistrict,
    string ItemName,
    string? EstimatedDeliveryFrom,
    string? EstimatedDeliveryTo,
    string? RouteType,
    DateTime UpdatedAt
);
