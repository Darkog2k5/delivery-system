using System.Collections.Concurrent;
using System.Text.Json;
using TrackingService.Models;

namespace TrackingService.Services;

public interface IContactResolver
{
    Task<ContactInfo?> ResolveAsync(string userCode);
}

/// <summary>
/// Lấy SĐT/email của tài khoản qua endpoint nội bộ của User Service (không đi qua Gateway).
/// Có cache ngắn hạn để tránh gọi lặp khi một sự kiện sinh nhiều tin nhắn.
/// </summary>
public class HttpContactResolver : IContactResolver
{
    private static readonly TimeSpan CacheTtl = TimeSpan.FromMinutes(5);
    private readonly HttpClient _http;
    private readonly ILogger<HttpContactResolver> _logger;
    private readonly string _baseUrl;
    private static readonly ConcurrentDictionary<string, (ContactInfo? Info, DateTime At)> _cache = new(StringComparer.OrdinalIgnoreCase);

    public HttpContactResolver(HttpClient http, ILogger<HttpContactResolver> logger, IConfiguration config)
    {
        _http = http;
        _http.Timeout = TimeSpan.FromSeconds(3);
        _logger = logger;
        _baseUrl = (config["USER_CONTACT_URL"] ?? Environment.GetEnvironmentVariable("USER_CONTACT_URL")
                    ?? "http://localhost:8081/api/users/internal").TrimEnd('/');
    }

    public async Task<ContactInfo?> ResolveAsync(string userCode)
    {
        if (string.IsNullOrWhiteSpace(userCode)) return null;
        if (_cache.TryGetValue(userCode, out var hit) && DateTime.UtcNow - hit.At < CacheTtl) return hit.Info;
        try
        {
            using var res = await _http.GetAsync($"{_baseUrl}/{Uri.EscapeDataString(userCode)}/contact");
            if (!res.IsSuccessStatusCode)
            {
                _cache[userCode] = (null, DateTime.UtcNow);
                return null;
            }
            using var doc = JsonDocument.Parse(await res.Content.ReadAsStringAsync());
            if (!doc.RootElement.TryGetProperty("data", out var data) || data.ValueKind != JsonValueKind.Object) return null;
            var info = new ContactInfo(
                userCode,
                Str(data, "fullName"),
                Str(data, "phone"),
                Str(data, "email"));
            _cache[userCode] = (info, DateTime.UtcNow);
            return info;
        }
        catch (Exception ex)
        {
            _logger.LogWarning("Không lấy được liên hệ của {UserCode}: {Message}", userCode, ex.Message);
            return null;
        }
    }

    private static string? Str(JsonElement el, string name) =>
        el.TryGetProperty(name, out var v) && v.ValueKind == JsonValueKind.String ? v.GetString() : null;
}

/// <summary>Resolver cố định dùng cho test / chế độ offline.</summary>
public class StaticContactResolver : IContactResolver
{
    private readonly Dictionary<string, ContactInfo> _contacts;

    public StaticContactResolver(IEnumerable<ContactInfo> contacts)
    {
        _contacts = contacts.ToDictionary(c => c.UserCode, StringComparer.OrdinalIgnoreCase);
    }

    public Task<ContactInfo?> ResolveAsync(string userCode) =>
        Task.FromResult(_contacts.TryGetValue(userCode, out var c) ? c : null);
}
