package vn.ptit.spx.orderservice.service;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import vn.ptit.spx.orderservice.dto.CreateOrderRequest;
import vn.ptit.spx.orderservice.dto.ExtendedDtos.*;
import vn.ptit.spx.orderservice.dto.OrderDto;
import vn.ptit.spx.orderservice.exception.ApiException;
import vn.ptit.spx.orderservice.payment.SandboxPaymentGateway;

import java.net.URI;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** UC30: Thanh toán cước qua cổng Sandbox (chữ ký HMAC, thẻ test, IPN lũy đẳng, kết toán không trừ cước). */
@SpringBootTest
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:order_payment_test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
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
class PaymentSandboxTest {

    @Autowired private OrderService orderService;
    @Autowired private PaymentService paymentService;
    @Autowired private SettlementService settlementService;
    @Autowired private SandboxPaymentGateway gateway;

    private OrderDto newOrder(String shop, long cod) {
        return orderService.createOrder(new CreateOrderRequest(null, null, "120 Lê Lợi", "Quận 1",
                "Người nhận", "0909111222", "88 Võ Văn Ngân", "TP. Thủ Đức", "Sách",
                700, null, null, 20.0, 15.0, 10.0, cod, null), shop, "Shop", "0988000099");
    }

    private static Map<String, String> query(String url) {
        Map<String, String> m = new HashMap<>();
        for (String kv : URI.create(url).getRawQuery().split("&")) {
            String[] p = kv.split("=", 2);
            m.put(p[0], java.net.URLDecoder.decode(p[1], java.nio.charset.StandardCharsets.UTF_8));
        }
        return m;
    }

    private SandboxPayRequest pay(Map<String, String> q, String card, String otp) {
        return new SandboxPayRequest(q.get("txnRef"), Long.parseLong(q.get("amount")), Long.parseLong(q.get("expire")),
                q.get("secureHash"), card, "Nguyen Van A", "07/15", otp);
    }

    @Test
    void successfulPaymentMarksOrderPaidAndSettlementDoesNotDeductFee() {
        OrderDto o = newOrder("SHOP_P1", 400_000);
        CreatePaymentResponse created = paymentService.createPayment(o.trackingCode(), "SHOP_P1");
        assertEquals(o.shippingFee(), created.amount());
        Map<String, String> q = query(created.paymentUrl());

        Map<String, Object> session = paymentService.sandboxSession(new SandboxSignedParams(q.get("txnRef"),
                Long.parseLong(q.get("amount")), Long.parseLong(q.get("expire")), q.get("secureHash")));
        assertEquals("PENDING", session.get("status"));

        PaymentStatusDto wrongOtp = paymentService.sandboxPay(pay(q, SandboxPaymentGateway.SUCCESS_CARD, "000000"));
        assertEquals("FAILED", wrongOtp.status());
        assertEquals("13", wrongOtp.responseCode());

        // Giao dịch đã kết thúc -> tạo giao dịch mới rồi thanh toán đúng
        Map<String, String> q2 = query(paymentService.createPayment(o.trackingCode(), "SHOP_P1").paymentUrl());
        PaymentStatusDto ok = paymentService.sandboxPay(pay(q2, SandboxPaymentGateway.SUCCESS_CARD, "123456"));
        assertEquals("SUCCESS", ok.status());
        assertEquals("970419******2198", ok.cardMasked());
        assertTrue(ok.returnUrl().contains("payment=success"));

        OrderDto paid = orderService.getOrderByTrackingCode(o.trackingCode());
        assertEquals("PAID", paid.paymentStatus());
        assertEquals("ONLINE", paid.paymentMethod());
        ApiException again = assertThrows(ApiException.class, () -> paymentService.createPayment(o.trackingCode(), "SHOP_P1"));
        assertEquals("ERR_ALREADY_PAID", again.getErrorCode());

        // IPN gửi lặp lại không đổi kết quả (lũy đẳng)
        PaymentStatusDto replay = paymentService.sandboxPay(pay(q2, SandboxPaymentGateway.NO_FUND_CARD, "123456"));
        assertEquals("SUCCESS", replay.status());

        orderService.syncFromDispatchEvent(o.trackingCode(), "DELIVERED", "SHIPPER_01", 1, null, null, null);
        settlementService.markCodRemitted(List.of(o.trackingCode()), "COD-TEST");
        SettlementDto s = settlementService.runSettlement("SHOP_P1", "ADMIN_01").get(0);
        assertEquals(0L, s.totalShippingFee());
        assertEquals(400_000L, s.netAmount());
    }

    @Test
    void rejectsTamperedAmountsForgedResultsAndOtherShops() {
        OrderDto o = newOrder("SHOP_P2", 0);
        ApiException notOwner = assertThrows(ApiException.class, () -> paymentService.createPayment(o.trackingCode(), "SHOP_X"));
        assertEquals("ERR_NOT_ORDER_OWNER", notOwner.getErrorCode());

        Map<String, String> q = query(paymentService.createPayment(o.trackingCode(), "SHOP_P2").paymentUrl());
        ApiException tampered = assertThrows(ApiException.class, () -> paymentService.sandboxSession(new SandboxSignedParams(
                q.get("txnRef"), 1L, Long.parseLong(q.get("expire")), q.get("secureHash"))));
        assertEquals("ERR_PAYMENT_INVALID_SIGNATURE", tampered.getErrorCode());

        Map<String, String> forged = new HashMap<>(Map.of("merchant", "SPXCLONE", "txnRef", q.get("txnRef"),
                "amount", q.get("amount"), "responseCode", "00"));
        ApiException fake = assertThrows(ApiException.class, () -> paymentService.handleIpn(forged, "deadbeef"));
        assertEquals("ERR_PAYMENT_INVALID_SIGNATURE", fake.getErrorCode());

        PaymentStatusDto noFund = paymentService.sandboxPay(pay(q, SandboxPaymentGateway.NO_FUND_CARD, "123456"));
        assertEquals("51", noFund.responseCode());
        assertEquals("UNPAID", orderService.getOrderByTrackingCode(o.trackingCode()).paymentStatus());

        Map<String, String> q2 = query(paymentService.createPayment(o.trackingCode(), "SHOP_P2").paymentUrl());
        PaymentStatusDto cancelled = paymentService.sandboxCancel(new SandboxSignedParams(q2.get("txnRef"),
                Long.parseLong(q2.get("amount")), Long.parseLong(q2.get("expire")), q2.get("secureHash")));
        assertEquals("CANCELLED", cancelled.status());
        assertEquals("24", cancelled.responseCode());
        assertTrue(gateway.verify(SandboxPaymentGateway.requestParams("SPXCLONE", q2.get("txnRef"),
                Long.parseLong(q2.get("amount")), Long.parseLong(q2.get("expire"))), q2.get("secureHash")));
    }
}
