using System.Collections.Concurrent;

namespace TrackingService.Services;

/// <summary>
/// Chặn dò 4 số cuối SĐT (chỉ có 10.000 khả năng): mỗi mã vận đơn chỉ được nhập sai
/// <see cref="MaxFailures"/> lần trong <see cref="Window"/>, sau đó khóa xác minh cho mã đó đến hết cửa sổ.
/// Đếm theo mã vận đơn (không theo IP) nên đổi IP cũng không dò tiếp được. Lưu trong bộ nhớ của instance.
/// </summary>
public class PhoneVerificationGuard
{
    public const int MaxFailures = 5;
    public static readonly TimeSpan Window = TimeSpan.FromMinutes(15);

    private readonly ConcurrentDictionary<string, Bucket> _buckets = new(StringComparer.OrdinalIgnoreCase);
    private readonly Func<DateTime> _clock;

    public PhoneVerificationGuard() : this(() => DateTime.UtcNow) { }

    public PhoneVerificationGuard(Func<DateTime> clock) => _clock = clock;

    private sealed class Bucket
    {
        public int Failures;
        public DateTime WindowStart;
    }

    /// <summary>Số giây còn bị khóa (0 = được thử).</summary>
    public int LockedSeconds(string trackingCode)
    {
        if (!_buckets.TryGetValue(trackingCode, out var b)) return 0;
        lock (b)
        {
            var remaining = b.WindowStart + Window - _clock();
            if (remaining <= TimeSpan.Zero) return 0;
            return b.Failures >= MaxFailures ? (int)Math.Ceiling(remaining.TotalSeconds) : 0;
        }
    }

    /// <summary>Ghi nhận một lần nhập sai; trả về số lần còn được thử trong cửa sổ hiện tại.</summary>
    public int RegisterFailure(string trackingCode)
    {
        var now = _clock();
        var b = _buckets.GetOrAdd(trackingCode, _ => new Bucket { WindowStart = now });
        lock (b)
        {
            if (now - b.WindowStart >= Window)
            {
                b.WindowStart = now;
                b.Failures = 0;
            }
            b.Failures++;
            return Math.Max(0, MaxFailures - b.Failures);
        }
    }

    public void Reset(string trackingCode) => _buckets.TryRemove(trackingCode, out _);
}
