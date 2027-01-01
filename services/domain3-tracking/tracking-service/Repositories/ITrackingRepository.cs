using TrackingService.Models;

namespace TrackingService.Repositories;

public interface ITrackingRepository
{
    Task EnsureIndexesAsync();
    Task<TrackingReadModel?> GetByTrackingCodeAsync(string trackingCode);
    Task<List<TrackingReadModel>> GetRecentAsync(int limit = 20);
    Task<List<TrackingReadModel>> GetEtaRiskCandidatesAsync(string throughDate, int limit = 1000);
    Task UpsertReadModelAsync(TrackingReadModel model);
    Task<bool> EventExistsAsync(string eventId);
    Task AppendEventAsync(TrackingEventDocument evt);
    Task InsertNotificationAsync(NotificationDocument notification);
    Task<List<NotificationDocument>> GetNotificationsByUserAsync(string userCode);
    Task<long> CountUnreadAsync(string userCode);
    Task<NotificationDocument?> GetNotificationAsync(string notificationId);
    Task MarkReadAsync(string notificationId, DateTime readAt);
    Task<long> MarkAllReadAsync(string userCode, DateTime readAt);

    Task InsertOutboxAsync(OutboxMessage message);
    Task<OutboxMessage?> GetOutboxAsync(string messageId);
    Task UpdateOutboxAsync(OutboxMessage message);
    Task<List<OutboxMessage>> GetDueOutboxAsync(DateTime now, int limit);
    Task<List<OutboxMessage>> QueryOutboxAsync(string? channel, string? status, string? trackingCode, int limit);
}
