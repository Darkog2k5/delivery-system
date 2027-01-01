package vn.ptit.spx.orderservice.service;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import vn.ptit.spx.orderservice.dto.CreateOrderRequest;
import vn.ptit.spx.orderservice.dto.ExtendedDtos.*;
import vn.ptit.spx.orderservice.dto.OrderDto;
import vn.ptit.spx.orderservice.exception.ApiException;
import vn.ptit.spx.orderservice.repository.EtaFeedbackRepository;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** Đối chiếu dự báo ETA với thực tế và gửi đơn đã giao đi học lại (ETA Service giả bằng HttpServer). */
@SpringBootTest
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:eta_feedback_test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
        "rabbitmq.enabled=false",
        "settlement.auto-enabled=false",
        "integration.dispatch-event-url=http://127.0.0.1:1/none",
        "integration.tracking-event-url=http://127.0.0.1:1/none",
        "integration.notification-url=http://127.0.0.1:1/none"
})
class EtaFeedbackTest {

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final AtomicReference<String> retrainBody = new AtomicReference<>();
    private static volatile boolean etaDown = false;
    private static HttpServer eta;

    @DynamicPropertySource
    static void etaUrl(DynamicPropertyRegistry registry) throws IOException {
        LocalDate today = LocalDate.now(VN);
        eta = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        eta.createContext("/api/eta/predict", ex -> reply(ex, etaDown ? 500 : 200,
                "{\"data\":{\"estimatedDeliveryFrom\":\"" + today.plusDays(2) + "\",\"estimatedDeliveryTo\":\""
                        + today.plusDays(4) + "\",\"routeType\":\"INTRA_PROVINCE\"}}"));
        eta.createContext("/api/eta/internal/retrain", ex -> {
            retrainBody.set(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            reply(ex, 422, "{\"message\":\"Chưa đủ đơn\",\"data\":{\"errorCode\":\"ERR_NOT_ENOUGH_FEEDBACK\"}}");
        });
        eta.start();
        registry.add("integration.eta-predict-url", () -> "http://127.0.0.1:" + eta.getAddress().getPort() + "/api/eta/predict");
    }

    private static void reply(com.sun.net.httpserver.HttpExchange ex, int status, String json) throws IOException {
        byte[] b = json.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(status, b.length);
        ex.getResponseBody().write(b);
        ex.close();
    }

    @AfterAll
    static void stop() {
        eta.stop(0);
    }

    @Autowired private OrderService orderService;
    @Autowired private EtaFeedbackService feedbackService;
    @Autowired private EtaFeedbackRepository repository;

    @BeforeEach
    void clean() {
        repository.deleteAll();
        etaDown = false;
    }

    private OrderDto newOrder() {
        return orderService.createOrder(new CreateOrderRequest(null, null, "120 Lê Lợi", "Quận 1",
                "Người nhận", "0909111222", "88 Võ Văn Ngân", "TP. Thủ Đức", "Áo thun",
                800, null, null, 20.0, 15.0, 10.0, 0L, null), "SHOP_E", "Shop", "0988000099");
    }

    private void deliverAfter(OrderDto o, Duration d) {
        orderService.syncFromDispatchEvent(o.trackingCode(), "DELIVERED", "SHIPPER_01", 1, null, null, null,
                o.createdAt().plus(d).toString());
    }

    @Test
    void classifiesOnTimeEarlyLate_andCountsPerRoute() {
        deliverAfter(newOrder(), Duration.ofDays(3));
        deliverAfter(newOrder(), Duration.ofDays(1));
        deliverAfter(newOrder(), Duration.ofDays(6));

        EtaAccuracyReport r = feedbackService.accuracy("ORDER");
        assertEquals(3, r.overall().total());
        assertEquals(1, r.overall().onTime());
        assertEquals(1, r.overall().early());
        assertEquals(1, r.overall().late());
        assertEquals(1 / 3.0, r.overall().onTimeRate(), 1e-9);
        assertEquals(3, r.byRoute().get(0).total());
        assertNull(r.byRoute().get(3).onTimeRate(), "Tuyến chưa có đơn thì không có tỷ lệ");
        assertEquals(0, feedbackService.accuracy("SIMULATED").overall().total());
    }

    @Test
    void windowBoundariesAreInclusive() {
        LocalDate from = LocalDate.of(2026, 12, 10), to = LocalDate.of(2026, 12, 12);
        assertEquals("ON_TIME", EtaFeedbackService.outcome(from, from, to));
        assertEquals("ON_TIME", EtaFeedbackService.outcome(to, from, to));
        assertEquals("EARLY", EtaFeedbackService.outcome(from.minusDays(1), from, to));
        assertEquals("LATE", EtaFeedbackService.outcome(to.plusDays(1), from, to));
    }

    @Test
    void instantTestDelivery_isRecordedButNotCountedOrTrained() {
        deliverAfter(newOrder(), Duration.ofSeconds(2));
        EtaAccuracyReport r = feedbackService.accuracy("ORDER");
        assertEquals(0, r.overall().total());
        assertEquals(1, r.excludedTestOrders());
        assertEquals(0, r.trainableOrders());
        assertFalse(r.recent().get(0).plausible());
        assertFalse(EtaFeedbackService.isPlausible(10, 1143), "1.143 km trong 10 giờ là phi lý");
        assertTrue(EtaFeedbackService.isPlausible(24, 1143));
    }

    @Test
    void duplicateDeliveredEvent_isRecordedOnce() {
        OrderDto o = newOrder();
        deliverAfter(o, Duration.ofDays(3));
        deliverAfter(o, Duration.ofDays(9));
        assertEquals(1, repository.count());
        assertEquals("ON_TIME", repository.findAll().get(0).getOutcome());
    }

    @Test
    void fallbackPrediction_isNotCountedAsAiAccuracy() {
        etaDown = true;
        deliverAfter(newOrder(), Duration.ofDays(1));
        EtaAccuracyReport r = feedbackService.accuracy("ORDER");
        assertEquals(0, r.overall().total());
        assertEquals(1, r.notFromModel());
        assertEquals(1, r.trainableOrders(), "Thời gian giao thật vẫn có ích để học");
    }

    @Test
    void retrainSendsOnlyPlausibleOrders_andForwardsEtaError() {
        OrderDto good = newOrder();
        OrderDto instant = newOrder();
        deliverAfter(good, Duration.ofDays(3));
        deliverAfter(instant, Duration.ofSeconds(1));

        ApiException ex = assertThrows(ApiException.class, () -> feedbackService.retrain("ORDER"));
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, ex.getStatus());
        assertEquals("ERR_NOT_ENOUGH_FEEDBACK", ex.getErrorCode());
        assertEquals("Chưa đủ đơn", ex.getMessage());
        assertTrue(retrainBody.get().contains(good.trackingCode()));
        assertFalse(retrainBody.get().contains(instant.trackingCode()));
        assertEquals("ERR_INVALID_SOURCE", assertThrows(ApiException.class, () -> feedbackService.retrain("X")).getErrorCode());
    }
}
