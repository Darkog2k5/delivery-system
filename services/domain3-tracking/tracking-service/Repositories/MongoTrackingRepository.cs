using MongoDB.Bson;
using MongoDB.Driver;
using TrackingService.Models;

namespace TrackingService.Repositories;

public class MongoTrackingRepository : ITrackingRepository
{
    private readonly IMongoCollection<TrackingReadModel> _readModels;
    private readonly IMongoCollection<TrackingEventDocument> _events;
    private readonly IMongoCollection<NotificationDocument> _notifications;
    private readonly IMongoCollection<OutboxMessage> _outbox;

    public MongoTrackingRepository(string connectionString, string databaseName)
    {
        var client = new MongoClient(connectionString);
        var db = client.GetDatabase(databaseName);
        _readModels = db.GetCollection<TrackingReadModel>("tracking_read_models");
        _events = db.GetCollection<TrackingEventDocument>("tracking_events");
        _notifications = db.GetCollection<NotificationDocument>("notifications");
        _outbox = db.GetCollection<OutboxMessage>("message_outbox");
    }

    public async Task EnsureIndexesAsync()
    {
        var nullIdFilter = new BsonDocument("_id", BsonNull.Value);
        await _readModels.DeleteManyAsync(nullIdFilter);
        await _events.DeleteManyAsync(nullIdFilter);
        await _notifications.DeleteManyAsync(nullIdFilter);

        var codeIndex = new CreateIndexModel<TrackingReadModel>(
            Builders<TrackingReadModel>.IndexKeys.Ascending(x => x.TrackingCode),
            new CreateIndexOptions { Unique = true }
        );
        await _readModels.Indexes.CreateOneAsync(codeIndex);

        await _notifications.Indexes.CreateOneAsync(new CreateIndexModel<NotificationDocument>(
            Builders<NotificationDocument>.IndexKeys.Ascending(x => x.TargetUserCode).Descending(x => x.CreatedAt)));
        await _outbox.Indexes.CreateOneAsync(new CreateIndexModel<OutboxMessage>(
            Builders<OutboxMessage>.IndexKeys.Ascending(x => x.Status).Ascending(x => x.NextAttemptAt)));
    }

    public async Task<TrackingReadModel?> GetByTrackingCodeAsync(string trackingCode)
    {
        var normalized = trackingCode.Trim().ToUpperInvariant();
        return await _readModels.Find(x => x.TrackingCode == normalized).FirstOrDefaultAsync();
    }

    public async Task<List<TrackingReadModel>> GetRecentAsync(int limit = 20)
    {
        return await _readModels.Find(_ => true)
            .SortByDescending(x => x.UpdatedAt)
            .Limit(limit)
            .ToListAsync();
    }

    public async Task<List<TrackingReadModel>> GetEtaRiskCandidatesAsync(string throughDate, int limit = 1000)
    {
        var activeStatuses = new[]
        {
            "CREATED", "WAITING_FOR_PICKUP", "PICKED_UP", "IN_TRANSIT", "OUT_FOR_DELIVERY", "FAILED"
        };
        var filter = Builders<TrackingReadModel>.Filter.In(x => x.CurrentStatus, activeStatuses)
                    & Builders<TrackingReadModel>.Filter.Ne(x => x.EstimatedDeliveryTo, null)
                    & Builders<TrackingReadModel>.Filter.Lte(x => x.EstimatedDeliveryTo, throughDate);
        return await _readModels.Find(filter).SortBy(x => x.EstimatedDeliveryTo).Limit(limit).ToListAsync();
    }

    public async Task UpsertReadModelAsync(TrackingReadModel model)
    {
        model.TrackingCode = model.TrackingCode.Trim().ToUpperInvariant();
        var existing = await GetByTrackingCodeAsync(model.TrackingCode);
        if (existing != null && !string.IsNullOrEmpty(existing.MongoId))
        {
            model.MongoId = existing.MongoId;
        }
        else if (string.IsNullOrEmpty(model.MongoId))
        {
            model.MongoId = ObjectId.GenerateNewId().ToString();
        }
        await _readModels.ReplaceOneAsync(
            x => x.TrackingCode == model.TrackingCode,
            model,
            new ReplaceOptions { IsUpsert = true }
        );
    }

    public async Task<bool> EventExistsAsync(string eventId)
    {
        if (string.IsNullOrWhiteSpace(eventId)) return false;
        return await _events.Find(x => x.EventId == eventId).AnyAsync();
    }

    public async Task AppendEventAsync(TrackingEventDocument evt)
    {
        await _events.InsertOneAsync(evt);
    }

    public async Task InsertNotificationAsync(NotificationDocument notification)
    {
        await _notifications.InsertOneAsync(notification);
    }

    public async Task<List<NotificationDocument>> GetNotificationsByUserAsync(string userCode)
    {
        return await _notifications.Find(x => x.TargetUserCode == userCode)
            .SortByDescending(x => x.CreatedAt)
            .Limit(50)
            .ToListAsync();
    }

    public async Task<long> CountUnreadAsync(string userCode)
    {
        return await _notifications.CountDocumentsAsync(x => x.TargetUserCode == userCode && !x.IsRead);
    }

    public async Task<NotificationDocument?> GetNotificationAsync(string notificationId)
    {
        return await _notifications.Find(x => x.NotificationId == notificationId).FirstOrDefaultAsync();
    }

    public async Task MarkReadAsync(string notificationId, DateTime readAt)
    {
        var update = Builders<NotificationDocument>.Update.Set(x => x.IsRead, true).Set(x => x.ReadAt, readAt);
        await _notifications.UpdateOneAsync(x => x.NotificationId == notificationId && !x.IsRead, update);
    }

    public async Task<long> MarkAllReadAsync(string userCode, DateTime readAt)
    {
        var update = Builders<NotificationDocument>.Update.Set(x => x.IsRead, true).Set(x => x.ReadAt, readAt);
        var result = await _notifications.UpdateManyAsync(x => x.TargetUserCode == userCode && !x.IsRead, update);
        return result.ModifiedCount;
    }

    public async Task InsertOutboxAsync(OutboxMessage message)
    {
        await _outbox.InsertOneAsync(message);
    }

    public async Task<OutboxMessage?> GetOutboxAsync(string messageId)
    {
        return await _outbox.Find(x => x.MessageId == messageId).FirstOrDefaultAsync();
    }

    public async Task UpdateOutboxAsync(OutboxMessage message)
    {
        await _outbox.ReplaceOneAsync(x => x.MessageId == message.MessageId, message);
    }

    public async Task<List<OutboxMessage>> GetDueOutboxAsync(DateTime now, int limit)
    {
        return await _outbox.Find(x => x.Status == OutboxStatuses.Pending && x.NextAttemptAt <= now)
            .SortBy(x => x.NextAttemptAt)
            .Limit(limit)
            .ToListAsync();
    }

    public async Task<List<OutboxMessage>> QueryOutboxAsync(string? channel, string? status, string? trackingCode, int limit)
    {
        var b = Builders<OutboxMessage>.Filter;
        var filter = b.Empty;
        if (!string.IsNullOrWhiteSpace(channel)) filter &= b.Eq(x => x.Channel, channel);
        if (!string.IsNullOrWhiteSpace(status)) filter &= b.Eq(x => x.Status, status);
        if (!string.IsNullOrWhiteSpace(trackingCode)) filter &= b.Eq(x => x.TrackingCode, trackingCode);
        return await _outbox.Find(filter).SortByDescending(x => x.CreatedAt).Limit(limit).ToListAsync();
    }
}
