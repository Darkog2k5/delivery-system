package vn.ptit.spx.gateway.fallback;

import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * SOA – Circuit Breaker fallback: khi dịch vụ phía sau không phản hồi (sập, quá thời gian)
 * hoặc mạch đang mở, Gateway trả ngay 503 theo đúng định dạng {status, message, data}
 * thay vì để client chờ và để lỗi lan ra cả hệ thống.
 */
@RestController
public class FallbackController {

    private static final Map<String, String> SERVICE_LABEL = Map.of(
            "user-service", "Tài khoản",
            "order-service", "Vận đơn",
            "dispatch-service", "Điều phối",
            "tracking-service", "Tra cứu & Thông báo",
            "eta-service", "Dự báo ETA",
            "partner-service", "Tích hợp đối tác (SOAP)",
            "geocoding-service", "Định vị địa chỉ");

    @RequestMapping("/fallback/{service}")
    public ResponseEntity<Map<String, Object>> fallback(@PathVariable String service, ServerWebExchange exchange) {
        Throwable cause = exchange.getAttribute(ServerWebExchangeUtils.CIRCUITBREAKER_EXECUTION_EXCEPTION_ATTR);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("errorCode", "ERR_SERVICE_UNAVAILABLE");
        data.put("service", service);
        data.put("reason", cause == null ? "UNKNOWN" : cause.getClass().getSimpleName());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", HttpStatus.SERVICE_UNAVAILABLE.value());
        body.put("message", "Dịch vụ " + SERVICE_LABEL.getOrDefault(service, service)
                + " tạm thời không khả dụng, vui lòng thử lại sau ít phút");
        body.put("data", data);
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body);
    }
}
