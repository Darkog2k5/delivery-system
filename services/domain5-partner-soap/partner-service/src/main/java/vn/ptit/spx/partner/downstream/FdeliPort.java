package vn.ptit.spx.partner.downstream;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.Map;

/**
 * Cổng (port) tới các dịch vụ nội bộ FDeli. Mọi lời gọi đi qua API Gateway (REST/JSON),
 * nên Partner Service không biết và không phụ thuộc địa chỉ từng dịch vụ – đúng nguyên lý loose coupling.
 * Mỗi phương thức trả về phần {@code data} của chuẩn phản hồi {status, message, data};
 * lỗi được ném ra dưới dạng {@link DownstreamException}.
 */
public interface FdeliPort {

    record Session(String token, String userCode, String role) {}

    /** user-service: POST /api/auth/login */
    Session login(String username, String password);

    /** order-service: POST /api/orders/calculate-fee */
    JsonNode calculateFee(Map<String, Object> body);

    /** eta-service: POST /api/eta/predict */
    JsonNode predictEta(Map<String, Object> body);

    /** order-service: POST /api/orders */
    JsonNode createOrder(String token, Map<String, Object> body);

    /** order-service: POST /api/orders/{code}/payments */
    JsonNode createPayment(String token, String trackingCode);

    /** order-service: GET /api/orders/{code}/label */
    JsonNode getLabel(String token, String trackingCode);

    /** order-service: POST /api/orders/{code}/cancel */
    JsonNode cancelOrder(String token, String trackingCode, String reason);

    /** tracking-service: GET /api/tracking/{code} */
    JsonNode track(String trackingCode);
}
