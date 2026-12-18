package vn.ptit.spx.orderservice.service;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** SOA – Circuit Breaker: ETA Service không phản hồi thì mạch mở và Order vẫn trả ETA dự phòng. */
class EtaCircuitBreakerTest {

    @Test
    void circuitOpensAfterRepeatedFailures_andFallbackStillReturned() {
        // Cổng 1 không có dịch vụ nào lắng nghe -> mỗi lần gọi đều lỗi kết nối
        EtaPredictionClient client = new EtaPredictionClient("http://127.0.0.1:1/api/eta/predict");
        assertEquals(CircuitBreaker.State.CLOSED, client.circuitState());

        for (int i = 0; i < 4; i++) {
            EtaPredictionClient.EtaWindow w = client.predictOrFallback("Quận 1", "Quận 5", 500, 20, 15, 10, "INTRA_PROVINCE");
            assertNotNull(w.estimatedDeliveryFrom(), "Luôn có ETA dự phòng");
            assertEquals("INTRA_PROVINCE", w.routeType());
        }
        assertEquals(CircuitBreaker.State.OPEN, client.circuitState(), "4/4 lần lỗi -> mạch mở");

        // Mạch mở: không gọi mạng nữa, trả dự phòng ngay lập tức
        long start = System.nanoTime();
        EtaPredictionClient.EtaWindow fast = client.predictOrFallback("Quận 1", "Hoàn Kiếm - Hà Nội", 500, 20, 15, 10, "CROSS_COUNTRY");
        long ms = (System.nanoTime() - start) / 1_000_000;
        assertEquals("CROSS_COUNTRY", fast.routeType());
        assertTrue(ms < 500, "Mạch mở phải trả ngay, mất " + ms + "ms");
    }
}
