package vn.ptit.spx.orderservice.payment;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import vn.ptit.spx.orderservice.exception.ApiException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/**
 * UC30: Cổng thanh toán Sandbox (mô phỏng luồng VNPay) – đóng vai một hệ thống bên ngoài.
 * - Merchant ký tham số thanh toán bằng HMAC-SHA512 với khóa bí mật dùng chung.
 * - Cổng kiểm tra chữ ký trước khi hiển thị trang thanh toán và khi khách xác nhận.
 * - Thẻ test (giống tài liệu VNPay Sandbox):
 *     9704198526191432198 – NGUYEN VAN A – 07/15 – OTP 123456 → thành công (00)
 *     9704195798459170488 – NGUYEN VAN A – 07/15 → không đủ số dư (51)
 *     OTP sai → 13; thẻ không tồn tại / sai thông tin → 05
 * - Kết quả được ký lại và gửi về IPN của merchant (bất biến với giả mạo).
 */
@Component
public class SandboxPaymentGateway {

    public static final String PROVIDER = "SPX-SANDBOX (VNPay mô phỏng)";
    public static final String SUCCESS_CARD = "9704198526191432198";
    public static final String NO_FUND_CARD = "9704195798459170488";
    public static final String TEST_HOLDER = "NGUYEN VAN A";
    public static final String TEST_ISSUE_DATE = "07/15";
    public static final String TEST_OTP = "123456";

    private final String secret;
    private final String merchantCode;

    public SandboxPaymentGateway(
            @Value("${payment.sandbox.secret:SPX-SANDBOX-HASH-SECRET-2026-PTIT-NHOM24}") String secret,
            @Value("${payment.sandbox.merchant-code:SPXCLONE}") String merchantCode) {
        this.secret = secret;
        this.merchantCode = merchantCode;
    }

    public String merchantCode() { return merchantCode; }

    /** Chuỗi ký chuẩn: các tham số sắp xếp theo khóa, nối key=value bằng &. */
    public String sign(Map<String, String> params) {
        StringBuilder data = new StringBuilder();
        new TreeMap<>(params).forEach((k, v) -> {
            if (v == null || "secureHash".equals(k)) return;
            if (data.length() > 0) data.append('&');
            data.append(k).append('=').append(v);
        });
        try {
            Mac mac = Mac.getInstance("HmacSHA512");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
            return HexFormat.of().formatHex(mac.doFinal(data.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("Không ký được tham số thanh toán", e);
        }
    }

    public boolean verify(Map<String, String> params, String secureHash) {
        if (secureHash == null) return false;
        return MessageDigest.isEqual(sign(params).getBytes(StandardCharsets.UTF_8),
                secureHash.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
    }

    public static Map<String, String> requestParams(String merchant, String txnRef, long amount, long expire) {
        Map<String, String> p = new LinkedHashMap<>();
        p.put("merchant", merchant);
        p.put("txnRef", txnRef);
        p.put("amount", String.valueOf(amount));
        p.put("expire", String.valueOf(expire));
        return p;
    }

    /** Cổng xác thực chữ ký yêu cầu (khi mở trang thanh toán / khi khách bấm thanh toán). */
    public void assertValidRequest(String txnRef, long amount, long expire, String secureHash) {
        if (!verify(requestParams(merchantCode, txnRef, amount, expire), secureHash)) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Chữ ký yêu cầu thanh toán không hợp lệ (dữ liệu đã bị thay đổi)", "ERR_PAYMENT_INVALID_SIGNATURE");
        }
        if (Instant.now().getEpochSecond() > expire) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Phiên thanh toán đã hết hạn, vui lòng tạo lại giao dịch", "ERR_PAYMENT_EXPIRED");
        }
    }

    /** Kết quả cổng gửi về merchant (IPN). */
    public record GatewayResult(Map<String, String> params, String secureHash) {
        public String responseCode() { return params.get("responseCode"); }
    }

    /** Mô phỏng ngân hàng phát hành xử lý thẻ. */
    public GatewayResult processCard(String txnRef, long amount, String cardNumber, String cardHolder, String issueDate, String otp) {
        String card = cardNumber == null ? "" : cardNumber.replaceAll("\\s", "");
        String holder = cardHolder == null ? "" : cardHolder.trim().toUpperCase(Locale.ROOT);
        String code;
        if (!(SUCCESS_CARD.equals(card) || NO_FUND_CARD.equals(card))
                || !TEST_HOLDER.equals(holder) || !TEST_ISSUE_DATE.equals(issueDate == null ? "" : issueDate.trim())) {
            code = "05";
        } else if (NO_FUND_CARD.equals(card)) {
            code = "51";
        } else if (!TEST_OTP.equals(otp == null ? "" : otp.trim())) {
            code = "13";
        } else {
            code = "00";
        }
        return result(txnRef, amount, code, card);
    }

    public GatewayResult cancel(String txnRef, long amount) {
        return result(txnRef, amount, "24", "");
    }

    private GatewayResult result(String txnRef, long amount, String code, String card) {
        Map<String, String> p = new LinkedHashMap<>();
        p.put("merchant", merchantCode);
        p.put("txnRef", txnRef);
        p.put("amount", String.valueOf(amount));
        p.put("responseCode", code);
        p.put("bankCode", "NCB");
        p.put("cardMasked", card.length() >= 8 ? card.substring(0, 6) + "******" + card.substring(card.length() - 4) : "");
        p.put("transactionNo", "00".equals(code) ? String.valueOf(14_000_000 + ThreadLocalRandom.current().nextInt(1_000_000)) : "0");
        p.put("payDate", String.valueOf(Instant.now().getEpochSecond()));
        return new GatewayResult(p, sign(p));
    }

    public static String describe(String code) {
        return switch (code) {
            case "00" -> "Giao dịch thành công";
            case "05" -> "Thông tin thẻ không hợp lệ";
            case "13" -> "Sai mã OTP xác thực giao dịch";
            case "24" -> "Khách hàng hủy giao dịch";
            case "51" -> "Tài khoản không đủ số dư";
            default -> "Giao dịch không thành công";
        };
    }
}
