package vn.ptit.spx.gateway.security;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Giới hạn số lần gọi các endpoint công khai (tra cứu vận đơn, vị trí tài xế) theo IP – cửa sổ cố định 60 giây.
 * Mục đích: chặn dò mã vận đơn hàng loạt (mã chỉ có 5 chữ số ngẫu nhiên mỗi ngày).
 * Lưu trong bộ nhớ của Gateway (đủ cho 1 instance; nhiều instance thì chuyển sang Redis).
 */
@Component
public class PublicRateLimiter {

    private static final long WINDOW_MS = 60_000L;
    private static final int MAX_TRACKED_CLIENTS = 10_000;

    private final int limitPerMinute;
    private final LongSupplier clock;
    private final Map<String, long[]> windows = new ConcurrentHashMap<>();

    @Autowired
    public PublicRateLimiter(@Value("${gateway.public-rate-limit-per-minute:30}") int limitPerMinute) {
        this(limitPerMinute, System::currentTimeMillis);
    }

    PublicRateLimiter(int limitPerMinute, LongSupplier clock) {
        this.limitPerMinute = limitPerMinute;
        this.clock = clock;
    }

    public int getLimitPerMinute() {
        return limitPerMinute;
    }

    /** @return số giây phải chờ nếu vượt giới hạn, 0 nếu được phép. Giới hạn ≤ 0 nghĩa là tắt. */
    public long tryAcquire(String clientKey) {
        if (limitPerMinute <= 0) {
            return 0;
        }
        long now = clock.getAsLong();
        if (windows.size() > MAX_TRACKED_CLIENTS) {
            windows.entrySet().removeIf(e -> now - e.getValue()[0] >= WINDOW_MS);
        }
        long[] w = windows.compute(clientKey, (k, cur) -> {
            if (cur == null || now - cur[0] >= WINDOW_MS) {
                return new long[]{now, 1};
            }
            cur[1]++;
            return cur;
        });
        if (w[1] <= limitPerMinute) {
            return 0;
        }
        return Math.max(1, (w[0] + WINDOW_MS - now + 999) / 1000);
    }
}
