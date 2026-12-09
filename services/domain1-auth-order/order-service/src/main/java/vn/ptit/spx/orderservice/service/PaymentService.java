package vn.ptit.spx.orderservice.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.ptit.spx.orderservice.domain.WaybillStateMachine;
import vn.ptit.spx.orderservice.dto.ExtendedDtos.*;
import vn.ptit.spx.orderservice.entity.Order;
import vn.ptit.spx.orderservice.entity.PaymentTransaction;
import vn.ptit.spx.orderservice.exception.ApiException;
import vn.ptit.spx.orderservice.messaging.OrderEventPublisher;
import vn.ptit.spx.orderservice.payment.SandboxPaymentGateway;
import vn.ptit.spx.orderservice.payment.SandboxPaymentGateway.GatewayResult;
import vn.ptit.spx.orderservice.repository.OrderRepository;
import vn.ptit.spx.orderservice.repository.PaymentTransactionRepository;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * UC30: Shop thanh toán trực tuyến cước vận chuyển qua cổng Sandbox (vai trò merchant).
 * Đơn đã thanh toán online sẽ không bị trừ cước khi kết toán COD (UC29).
 */
@Service
public class PaymentService {

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    private final OrderRepository orderRepository;
    private final PaymentTransactionRepository txnRepository;
    private final SandboxPaymentGateway gateway;
    private final OrderEventPublisher publisher;
    private final String webBaseUrl;
    private final long expireMinutes;

    public PaymentService(OrderRepository orderRepository, PaymentTransactionRepository txnRepository,
                          SandboxPaymentGateway gateway, OrderEventPublisher publisher,
                          @Value("${integration.web-base-url:http://localhost:3000}") String webBaseUrl,
                          @Value("${payment.sandbox.expire-minutes:15}") long expireMinutes) {
        this.orderRepository = orderRepository;
        this.txnRepository = txnRepository;
        this.gateway = gateway;
        this.publisher = publisher;
        this.webBaseUrl = webBaseUrl.replaceAll("/$", "");
        this.expireMinutes = expireMinutes;
    }

    /** Bước 1 (merchant): tạo giao dịch và URL chuyển hướng sang cổng thanh toán. */
    @Transactional
    public CreatePaymentResponse createPayment(String trackingCode, String actorCode) {
        Order order = orderRepository.findByTrackingCodeIgnoreCase(trackingCode.trim())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Không tìm thấy vận đơn với mã: " + trackingCode, "ERR_ORDER_NOT_FOUND"));
        if (actorCode == null || !actorCode.equalsIgnoreCase(order.getCustomerCode())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Bạn chỉ thanh toán được vận đơn của Shop mình", "ERR_NOT_ORDER_OWNER");
        }
        if (WaybillStateMachine.CANCELLED.equals(order.getOrderStatus())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Vận đơn đã hủy, không cần thanh toán cước", "ERR_ORDER_CANCELLED");
        }
        if (order.isPaidOnline()) {
            throw new ApiException(HttpStatus.CONFLICT, "Cước vận chuyển của đơn này đã được thanh toán", "ERR_ALREADY_PAID");
        }
        if (order.getSettlementCode() != null) {
            throw new ApiException(HttpStatus.CONFLICT, "Cước của đơn đã được cấn trừ trong kỳ kết toán COD " + order.getSettlementCode(), "ERR_ALREADY_SETTLED");
        }

        // Hủy các phiên đang chờ cũ để chỉ còn một giao dịch hợp lệ cho mỗi đơn
        for (PaymentTransaction old : txnRepository.findByTrackingCodeIgnoreCaseAndStatus(order.getTrackingCode(), PaymentTransaction.PENDING)) {
            old.setStatus(PaymentTransaction.EXPIRED);
            old.setMessage("Được thay thế bởi giao dịch mới");
            old.setCompletedAt(Instant.now());
            txnRepository.save(old);
        }

        Instant expiresAt = Instant.now().plus(expireMinutes, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.SECONDS);
        PaymentTransaction txn = new PaymentTransaction();
        txn.setTxnRef(nextTxnRef());
        txn.setTrackingCode(order.getTrackingCode());
        txn.setCustomerCode(order.getCustomerCode());
        txn.setAmount(order.getShippingFee());
        txn.setStatus(PaymentTransaction.PENDING);
        txn.setProvider(SandboxPaymentGateway.PROVIDER);
        txn.setExpiresAt(expiresAt);
        PaymentTransaction saved = txnRepository.save(txn);

        long expire = expiresAt.getEpochSecond();
        Map<String, String> params = SandboxPaymentGateway.requestParams(gateway.merchantCode(), saved.getTxnRef(), saved.getAmount(), expire);
        String hash = gateway.sign(params);
        String url = webBaseUrl + "/payment/sandbox?txnRef=" + enc(saved.getTxnRef()) + "&amount=" + saved.getAmount()
                + "&expire=" + expire + "&orderInfo=" + enc("Thanh toan cuoc van don " + order.getTrackingCode())
                + "&secureHash=" + hash;
        return new CreatePaymentResponse(saved.getTxnRef(), order.getTrackingCode(), saved.getAmount(), expiresAt, url);
    }

    /** Trang cổng thanh toán: xác thực chữ ký và trả thông tin phiên. */
    public Map<String, Object> sandboxSession(SandboxSignedParams p) {
        gateway.assertValidRequest(p.txnRef(), p.amount(), p.expire(), p.secureHash());
        PaymentTransaction txn = requireTxn(p.txnRef());
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("provider", SandboxPaymentGateway.PROVIDER);
        m.put("merchant", gateway.merchantCode());
        m.put("txnRef", txn.getTxnRef());
        m.put("trackingCode", txn.getTrackingCode());
        m.put("amount", txn.getAmount());
        m.put("status", txn.getStatus());
        m.put("expiresAt", txn.getExpiresAt());
        m.put("testCards", List.of(
                Map.of("cardNumber", SandboxPaymentGateway.SUCCESS_CARD, "cardHolder", SandboxPaymentGateway.TEST_HOLDER,
                        "issueDate", SandboxPaymentGateway.TEST_ISSUE_DATE, "otp", SandboxPaymentGateway.TEST_OTP, "result", "Thành công"),
                Map.of("cardNumber", SandboxPaymentGateway.NO_FUND_CARD, "cardHolder", SandboxPaymentGateway.TEST_HOLDER,
                        "issueDate", SandboxPaymentGateway.TEST_ISSUE_DATE, "otp", SandboxPaymentGateway.TEST_OTP, "result", "Không đủ số dư")));
        return m;
    }

    /** Khách nhập thẻ trên cổng → cổng xử lý → gửi kết quả đã ký về IPN của merchant. */
    @Transactional
    public PaymentStatusDto sandboxPay(SandboxPayRequest req) {
        gateway.assertValidRequest(req.txnRef(), req.amount(), req.expire(), req.secureHash());
        GatewayResult result = gateway.processCard(req.txnRef(), req.amount(), req.cardNumber(), req.cardHolder(), req.issueDate(), req.otp());
        return handleIpn(result.params(), result.secureHash());
    }

    @Transactional
    public PaymentStatusDto sandboxCancel(SandboxSignedParams p) {
        gateway.assertValidRequest(p.txnRef(), p.amount(), p.expire(), p.secureHash());
        GatewayResult result = gateway.cancel(p.txnRef(), p.amount());
        return handleIpn(result.params(), result.secureHash());
    }

    /**
     * IPN (merchant): kiểm tra chữ ký, số tiền, trạng thái giao dịch; xử lý lũy đẳng (gọi lại không ghi đè kết quả).
     */
    @Transactional
    public PaymentStatusDto handleIpn(Map<String, String> params, String secureHash) {
        if (!gateway.verify(params, secureHash)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Chữ ký kết quả thanh toán không hợp lệ", "ERR_PAYMENT_INVALID_SIGNATURE");
        }
        PaymentTransaction txn = requireTxn(params.get("txnRef"));
        if (!String.valueOf(txn.getAmount()).equals(params.get("amount"))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Số tiền thanh toán không khớp giao dịch", "ERR_PAYMENT_AMOUNT_MISMATCH");
        }
        if (!PaymentTransaction.PENDING.equals(txn.getStatus())) {
            return PaymentStatusDto.from(txn, returnUrl(txn)); // đã xử lý trước đó
        }
        if (Instant.now().isAfter(txn.getExpiresAt())) {
            txn.setStatus(PaymentTransaction.EXPIRED);
            txn.setMessage("Phiên thanh toán đã hết hạn");
            txn.setCompletedAt(Instant.now());
            return PaymentStatusDto.from(txnRepository.save(txn), returnUrl(txn));
        }

        String code = params.get("responseCode");
        txn.setResponseCode(code);
        txn.setMessage(SandboxPaymentGateway.describe(code));
        txn.setBankCode(params.get("bankCode"));
        txn.setCardMasked(params.get("cardMasked"));
        txn.setGatewayTransactionNo(params.get("transactionNo"));
        txn.setCompletedAt(Instant.now());
        if ("00".equals(code)) {
            Order order = orderRepository.findByTrackingCodeIgnoreCase(txn.getTrackingCode()).orElseThrow();
            if (order.isPaidOnline() || order.getSettlementCode() != null) {
                // Hiếm: đơn đã được thanh toán bằng kênh khác trong lúc chờ → ghi nhận để hoàn tiền thủ công
                txn.setStatus(PaymentTransaction.FAILED);
                txn.setMessage("Đơn đã được thanh toán trước đó – giao dịch sẽ được hoàn tiền");
            } else {
                txn.setStatus(PaymentTransaction.SUCCESS);
                order.setPaymentStatus("PAID");
                order.setPaymentMethod("ONLINE");
                order.setPaymentTxnRef(txn.getTxnRef());
                order.setPaidAt(Instant.now());
                orderRepository.save(order);
                publisher.publishNotification(order.getCustomerCode(), "Thanh toán cước thành công",
                        String.format("Đã thanh toán %,dđ cước vận đơn %s (mã GD %s).", txn.getAmount(), order.getTrackingCode(), txn.getGatewayTransactionNo()).replace(',', '.'),
                        order.getTrackingCode(), "PAYMENT", List.of());
            }
        } else {
            txn.setStatus("24".equals(code) ? PaymentTransaction.CANCELLED : PaymentTransaction.FAILED);
        }
        PaymentTransaction saved = txnRepository.save(txn);
        return PaymentStatusDto.from(saved, returnUrl(saved));
    }

    public PaymentStatusDto getStatus(String txnRef, String actorCode, String actorRole) {
        PaymentTransaction txn = requireTxn(txnRef);
        if (!"ROLE_ADMIN".equals(actorRole) && (actorCode == null || !actorCode.equalsIgnoreCase(txn.getCustomerCode()))) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Bạn không có quyền xem giao dịch này", "ERR_NOT_ORDER_OWNER");
        }
        return PaymentStatusDto.from(txn, returnUrl(txn));
    }

    private String returnUrl(PaymentTransaction txn) {
        String result = PaymentTransaction.SUCCESS.equals(txn.getStatus()) ? "success" : "failed";
        return webBaseUrl + "/shop?payment=" + result + "&txnRef=" + enc(txn.getTxnRef());
    }

    private PaymentTransaction requireTxn(String txnRef) {
        return txnRepository.findByTxnRef(txnRef == null ? "" : txnRef.trim())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Không tìm thấy giao dịch " + txnRef, "ERR_PAYMENT_NOT_FOUND"));
    }

    private String nextTxnRef() {
        String stamp = LocalDateTime.now(VN).format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
        String ref;
        do {
            ref = "PAY" + stamp + ThreadLocalRandom.current().nextInt(1000, 9999);
        } while (txnRepository.existsByTxnRef(ref));
        return ref;
    }

    private static String enc(String v) {
        return URLEncoder.encode(v, StandardCharsets.UTF_8);
    }
}
