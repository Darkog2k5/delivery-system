using System.Text.Json;
using TrackingService.Models;

namespace TrackingService.Repositories;

/// <summary>
/// Thread-safe JSON file-backed CQRS repository for standalone local mode without Docker/MongoDB.
/// </summary>
public class FileTrackingRepository : ITrackingRepository
{
    private readonly string _filePath;
    private readonly SemaphoreSlim _lock = new(1, 1);
    private FileStoreState _state = new();

    private class FileStoreState
    {
        public Dictionary<string, TrackingReadModel> ReadModels { get; set; } = new(StringComparer.OrdinalIgnoreCase);
        public List<TrackingEventDocument> Events { get; set; } = new();
        public List<NotificationDocument> Notifications { get; set; } = new();
        public List<OutboxMessage> Outbox { get; set; } = new();
    }

    public FileTrackingRepository(string directoryPath)
    {
        Directory.CreateDirectory(directoryPath);
        _filePath = Path.Combine(directoryPath, "tracking_db.json");
        if (File.Exists(_filePath))
        {
            var json = File.ReadAllText(_filePath);
            var loaded = JsonSerializer.Deserialize<FileStoreState>(json);
            if (loaded != null)
            {
                _state = loaded;
            }
        }
    }

    public Task EnsureIndexesAsync() => Task.CompletedTask;

    public async Task<TrackingReadModel?> GetByTrackingCodeAsync(string trackingCode)
    {
        await _lock.WaitAsync();
        try
        {
            var key = trackingCode.Trim().ToUpperInvariant();
            return _state.ReadModels.TryGetValue(key, out var model) ? Clone(model) : null;
        }
        finally
        {
            _lock.Release();
        }
    }

    public async Task<List<TrackingReadModel>> GetRecentAsync(int limit = 20)
    {
        await _lock.WaitAsync();
        try
        {
            return _state.ReadModels.Values
                .OrderByDescending(x => x.UpdatedAt)
                .Take(limit)
                .Select(Clone)
                .ToList();
        }
        finally
        {
            _lock.Release();
        }
    }

    public async Task<List<TrackingReadModel>> GetEtaRiskCandidatesAsync(string throughDate, int limit = 1000)
    {
        var activeStatuses = new HashSet<string>(StringComparer.OrdinalIgnoreCase)
        {
            "CREATED", "WAITING_FOR_PICKUP", "PICKED_UP", "IN_TRANSIT", "OUT_FOR_DELIVERY", "FAILED"
        };
        await _lock.WaitAsync();
        try
        {
            return _state.ReadModels.Values
                .Where(x => activeStatuses.Contains(x.CurrentStatus)
                    && !string.IsNullOrWhiteSpace(x.EstimatedDeliveryTo)
                    && string.CompareOrdinal(x.EstimatedDeliveryTo, throughDate) <= 0)
                .OrderBy(x => x.EstimatedDeliveryTo)
                .Take(limit)
                .Select(Clone)
                .ToList();
        }
        finally
        {
            _lock.Release();
        }
    }

    public async Task UpsertReadModelAsync(TrackingReadModel model)
    {
        await _lock.WaitAsync();
        try
        {
            var key = model.TrackingCode.Trim().ToUpperInvariant();
            model.TrackingCode = key;
            _state.ReadModels[key] = Clone(model);
            await PersistAsync();
        }
        finally
        {
            _lock.Release();
        }
    }

    public async Task<bool> EventExistsAsync(string eventId)
    {
        if (string.IsNullOrWhiteSpace(eventId)) return false;
        await _lock.WaitAsync();
        try
        {
            return _state.Events.Any(e => e.EventId == eventId);
        }
        finally
        {
            _lock.Release();
        }
    }

    public async Task AppendEventAsync(TrackingEventDocument evt)
    {
        await _lock.WaitAsync();
        try
        {
            _state.Events.Add(evt);
            await PersistAsync();
        }
        finally
        {
            _lock.Release();
        }
    }

    public async Task InsertNotificationAsync(NotificationDocument notification)
    {
        await _lock.WaitAsync();
        try
        {
            _state.Notifications.Add(notification);
            await PersistAsync();
        }
        finally
        {
            _lock.Release();
        }
    }

    public async Task<List<NotificationDocument>> GetNotificationsByUserAsync(string userCode)
    {
        await _lock.WaitAsync();
        try
        {
            return _state.Notifications
                .Where(n => string.Equals(n.TargetUserCode, userCode, StringComparison.OrdinalIgnoreCase))
                .OrderByDescending(n => n.CreatedAt)
                .Take(50)
                .Select(CloneOf)
                .ToList();
        }
        finally
        {
            _lock.Release();
        }
    }

    public Task<long> CountUnreadAsync(string userCode) => Locked(() =>
        (long)_state.Notifications.Count(n => !n.IsRead && string.Equals(n.TargetUserCode, userCode, StringComparison.OrdinalIgnoreCase)));

    public Task<NotificationDocument?> GetNotificationAsync(string notificationId) => Locked(() =>
        _state.Notifications.FirstOrDefault(n => n.NotificationId == notificationId) is { } n ? CloneOf(n) : null);

    public Task MarkReadAsync(string notificationId, DateTime readAt) => LockedWrite(() =>
    {
        var n = _state.Notifications.FirstOrDefault(x => x.NotificationId == notificationId);
        if (n != null && !n.IsRead) { n.IsRead = true; n.ReadAt = readAt; }
        return 0L;
    });

    public Task<long> MarkAllReadAsync(string userCode, DateTime readAt) => LockedWrite(() =>
    {
        long count = 0;
        foreach (var n in _state.Notifications.Where(x => !x.IsRead && string.Equals(x.TargetUserCode, userCode, StringComparison.OrdinalIgnoreCase)))
        {
            n.IsRead = true; n.ReadAt = readAt; count++;
        }
        return count;
    });

    public Task InsertOutboxAsync(OutboxMessage message) => LockedWrite(() => { _state.Outbox.Add(CloneOf(message)); return 0L; });

    public Task<OutboxMessage?> GetOutboxAsync(string messageId) => Locked(() =>
        _state.Outbox.FirstOrDefault(m => m.MessageId == messageId) is { } m ? CloneOf(m) : null);

    public Task UpdateOutboxAsync(OutboxMessage message) => LockedWrite(() =>
    {
        var idx = _state.Outbox.FindIndex(m => m.MessageId == message.MessageId);
        if (idx >= 0) _state.Outbox[idx] = CloneOf(message);
        return 0L;
    });

    public Task<List<OutboxMessage>> GetDueOutboxAsync(DateTime now, int limit) => Locked(() =>
        _state.Outbox.Where(m => m.Status == OutboxStatuses.Pending && m.NextAttemptAt <= now)
            .OrderBy(m => m.NextAttemptAt).Take(limit).Select(CloneOf).ToList());

    public Task<List<OutboxMessage>> QueryOutboxAsync(string? channel, string? status, string? trackingCode, int limit) => Locked(() =>
        _state.Outbox
            .Where(m => string.IsNullOrWhiteSpace(channel) || m.Channel == channel)
            .Where(m => string.IsNullOrWhiteSpace(status) || m.Status == status)
            .Where(m => string.IsNullOrWhiteSpace(trackingCode) || string.Equals(m.TrackingCode, trackingCode, StringComparison.OrdinalIgnoreCase))
            .OrderByDescending(m => m.CreatedAt).Take(limit).Select(CloneOf).ToList());

    private async Task<T> Locked<T>(Func<T> fn)
    {
        await _lock.WaitAsync();
        try { return fn(); }
        finally { _lock.Release(); }
    }

    private async Task<long> LockedWrite(Func<long> fn)
    {
        await _lock.WaitAsync();
        try
        {
            var result = fn();
            await PersistAsync();
            return result;
        }
        finally { _lock.Release(); }
    }

    private static T CloneOf<T>(T src)
    {
        var json = JsonSerializer.Serialize(src);
        return JsonSerializer.Deserialize<T>(json)!;
    }

    private async Task PersistAsync()
    {
        var json = JsonSerializer.Serialize(_state, new JsonSerializerOptions { WriteIndented = false });
        await File.WriteAllTextAsync(_filePath, json);
    }

    private static TrackingReadModel Clone(TrackingReadModel src)
    {
        var json = JsonSerializer.Serialize(src);
        return JsonSerializer.Deserialize<TrackingReadModel>(json)!;
    }
}
