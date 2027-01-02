package vn.ptit.spx.orderservice.service;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Gọi đồng bộ sang ETA Service (Python) để dự báo khoảng ngày giao.
 * SOA – Circuit Breaker (Resilience4j): ETA lỗi liên tục thì mạch MỞ, các lần gọi sau trả ngay
 * kết quả dự phòng theo tuyến (không chờ timeout); sau 20s mạch NỬA MỞ để thử lại.
 */
@Component
public class EtaPredictionClient {

    private static final Logger log = LoggerFactory.getLogger(EtaPredictionClient.class);
    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    public record EtaWindow(String estimatedDeliveryFrom, String estimatedDeliveryTo, String routeType, String source) {}

    private final RestTemplate restTemplate;
    private final String etaPredictUrl;
    private final CircuitBreaker circuitBreaker;

    public EtaPredictionClient(
            @Value("${integration.eta-predict-url:http://127.0.0.1:8085/api/eta/predict}") String etaPredictUrl
    ) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(1500);
        factory.setReadTimeout(2000);
        this.restTemplate = new RestTemplate(factory);
        this.etaPredictUrl = etaPredictUrl;
        this.circuitBreaker = CircuitBreaker.of("eta-service", CircuitBreakerConfig.custom()
                .slidingWindowSize(10)
                .minimumNumberOfCalls(4)
                .failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofSeconds(20))
                .permittedNumberOfCallsInHalfOpenState(2)
                .build());
        this.circuitBreaker.getEventPublisher().onStateTransition(e ->
                log.warn("[CircuitBreaker eta-service] {}", e.getStateTransition()));
    }

    /** Trạng thái mạch hiện tại (CLOSED / OPEN / HALF_OPEN) – dùng cho kiểm thử và giám sát. */
    public CircuitBreaker.State circuitState() {
        return circuitBreaker.getState();
    }

    public EtaWindow predictOrFallback(
            String senderDistrict,
            String receiverDistrict,
            int actualWeightGram,
            double lengthCm,
            double widthCm,
            double heightCm,
            String fallbackRouteType
    ) {
        return predictOrFallback(senderDistrict, receiverDistrict, actualWeightGram, lengthCm, widthCm, heightCm, fallbackRouteType, null);
    }

    @SuppressWarnings("unchecked")
    public EtaWindow predictOrFallback(
            String senderDistrict,
            String receiverDistrict,
            int actualWeightGram,
            double lengthCm,
            double widthCm,
            double heightCm,
            String fallbackRouteType,
            Double distanceKm
    ) {
        return predictOrFallback(senderDistrict, receiverDistrict, actualWeightGram, lengthCm, widthCm,
                heightCm, fallbackRouteType, distanceKm, Instant.now());
    }

    @SuppressWarnings("unchecked")
    public EtaWindow predictOrFallback(String senderDistrict, String receiverDistrict, int actualWeightGram,
            double lengthCm, double widthCm, double heightCm, String fallbackRouteType,
            Double distanceKm, Instant referenceTime) {
        if (referenceTime == null) referenceTime = Instant.now();
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("senderDistrict", senderDistrict);
            body.put("receiverDistrict", receiverDistrict);
            body.put("actualWeightGram", actualWeightGram);
            body.put("lengthCm", lengthCm);
            body.put("widthCm", widthCm);
            body.put("heightCm", heightCm);
            body.put("orderTimestamp", referenceTime.atZone(VN_ZONE).toOffsetDateTime().toString());
            if (distanceKm != null && distanceKm > 0) {
                body.put("distanceKm", distanceKm);
            }

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);

            Map<String, Object> resp = circuitBreaker.executeSupplier(() -> restTemplate.postForObject(
                    etaPredictUrl,
                    new HttpEntity<>(body, headers),
                    Map.class
            ));
            if (resp != null && resp.get("data") instanceof Map<?, ?> dataMap) {
                Object from = dataMap.get("estimatedDeliveryFrom");
                Object to = dataMap.get("estimatedDeliveryTo");
                Object rt = dataMap.get("routeType");
                if (from != null && to != null) {
                    return new EtaWindow(
                            String.valueOf(from),
                            String.valueOf(to),
                            rt != null ? String.valueOf(rt) : fallbackRouteType,
                            "MODEL"
                    );
                }
            }
        } catch (CallNotPermittedException open) {
            log.debug("ETA circuit OPEN – skip remote call, using route fallback");
        } catch (Exception ex) {
            log.debug("ETA service unavailable, using deterministic route fallback: {}", ex.getMessage());
        }

        return deterministicFallback(fallbackRouteType, referenceTime.atZone(VN_ZONE).toLocalDate());
    }

    public static EtaWindow deterministicFallback(String routeType, LocalDate baseDate) {
        int minDays;
        int maxDays;
        String rt = routeType != null ? routeType : "INTRA_PROVINCE";
        switch (rt) {
            case "INTRA_REGION" -> {
                minDays = 1;
                maxDays = 3;
            }
            case "ADJACENT_REGION" -> {
                minDays = 2;
                maxDays = 4;
            }
            case "CROSS_COUNTRY" -> {
                minDays = 3;
                maxDays = 5;
            }
            default -> {
                minDays = 1;
                maxDays = 2;
            }
        }
        return new EtaWindow(
                baseDate.plusDays(minDays).toString(),
                baseDate.plusDays(maxDays).toString(),
                rt,
                "FALLBACK"
        );
    }
}
