package vn.ptit.spx.orderservice.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;
import vn.ptit.spx.orderservice.dto.ExtendedDtos.*;
import vn.ptit.spx.orderservice.entity.EtaFeedback;
import vn.ptit.spx.orderservice.entity.Order;
import vn.ptit.spx.orderservice.exception.ApiException;
import vn.ptit.spx.orderservice.repository.EtaFeedbackRepository;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Vòng phản hồi của mô hình ETA: đối chiếu dự báo với thực tế, thống kê cho Admin và gửi đơn đã giao đi học lại. */
@Service
public class EtaFeedbackService {

    private static final Logger log = LoggerFactory.getLogger(EtaFeedbackService.class);
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final List<String> ROUTES = List.of("INTRA_PROVINCE", "INTRA_REGION", "ADJACENT_REGION", "CROSS_COUNTRY");
    private static final Set<String> DATA_SOURCES = Set.of(EtaFeedback.SOURCE_ORDER, EtaFeedback.SOURCE_SIMULATED);
    private static final int RECENT_LIMIT = 10;

    /** Ngưỡng đơn thử: nhanh hơn 2 giờ, hoặc nhanh hơn xe chạy thẳng không nghỉ ở 80 km/h. */
    static final double MIN_HOURS = 2.0;
    static final double MAX_SPEED_KMH = 80.0;

    private final EtaFeedbackRepository repository;
    private final ObjectMapper objectMapper;
    private final RestTemplate restTemplate;
    private final String retrainUrl;

    public EtaFeedbackService(
            EtaFeedbackRepository repository,
            ObjectMapper objectMapper,
            @Value("${integration.eta-predict-url:http://127.0.0.1:8085/api/eta/predict}") String etaPredictUrl
    ) {
        this.repository = repository;
        this.objectMapper = objectMapper;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(1500);
        factory.setReadTimeout(10000);
        this.restTemplate = new RestTemplate(factory);
        this.retrainUrl = etaPredictUrl.replaceFirst("/predict/?$", "/internal/retrain");
    }

    /** Ghi một lần khi đơn giao thành công. Thiếu dữ liệu dự báo thì bỏ qua, không được làm hỏng việc cập nhật đơn. */
    public void recordDelivered(Order order, Instant deliveredAt) {
        if (order.getCreatedAt() == null || order.getRouteType() == null
                || repository.existsByTrackingCode(order.getTrackingCode())) {
            return;
        }
        LocalDate from;
        LocalDate to;
        try {
            from = LocalDate.parse(String.valueOf(order.getEstimatedDeliveryFrom()));
            to = LocalDate.parse(String.valueOf(order.getEstimatedDeliveryTo()));
        } catch (DateTimeParseException ex) {
            log.debug("Vận đơn {} không có khoảng ngày dự báo hợp lệ", order.getTrackingCode());
            return;
        }
        double hours = Math.max(0, Duration.between(order.getCreatedAt(), deliveredAt).toMillis() / 3_600_000.0);
        repository.save(new EtaFeedback(order, deliveredAt, hours, from, to,
                outcome(deliveredAt.atZone(VN).toLocalDate(), from, to), isPlausible(hours, order.getDistanceKm())));
    }

    static String outcome(LocalDate delivered, LocalDate from, LocalDate to) {
        if (delivered.isBefore(from)) return "EARLY";
        return delivered.isAfter(to) ? "LATE" : "ON_TIME";
    }

    static boolean isPlausible(double hours, double distanceKm) {
        return hours >= Math.max(MIN_HOURS, distanceKm / MAX_SPEED_KMH);
    }

    public EtaAccuracyReport accuracy(String dataSource) {
        List<EtaFeedback> all = repository.findByDataSourceOrderByDeliveredAtDesc(requireSource(dataSource));
        List<EtaFeedback> counted = all.stream().filter(f -> f.isPlausible() && "MODEL".equals(f.getEtaSource())).toList();
        return new EtaAccuracyReport(
                dataSource,
                EtaAccuracyRow.of("ALL", counted),
                ROUTES.stream().map(r -> EtaAccuracyRow.of(r, counted.stream().filter(f -> r.equals(f.getRouteType())).toList())).toList(),
                all.stream().filter(f -> !f.isPlausible()).count(),
                all.stream().filter(f -> f.isPlausible() && !"MODEL".equals(f.getEtaSource())).count(),
                all.stream().filter(EtaFeedback::isPlausible).count(),
                all.stream().limit(RECENT_LIMIT).map(EtaFeedbackDto::from).toList());
    }

    public Object retrain(String dataSource) {
        List<Map<String, Object>> orders = repository
                .findTop5000ByDataSourceAndPlausibleTrueOrderByDeliveredAtDesc(requireSource(dataSource))
                .stream().map(f -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("trackingCode", f.getTrackingCode());
                    m.put("senderDistrict", f.getSenderDistrict());
                    m.put("receiverDistrict", f.getReceiverDistrict());
                    m.put("actualWeightGram", f.getActualWeightGram());
                    m.put("lengthCm", f.getLengthCm());
                    m.put("widthCm", f.getWidthCm());
                    m.put("heightCm", f.getHeightCm());
                    m.put("orderedAt", f.getOrderedAt().toString());
                    m.put("actualHours", f.getActualHours());
                    return m;
                }).toList();
        return callEta(retrainUrl, Map.of("source", dataSource, "orders", orders));
    }

    public Object resetModel() {
        return callEta(retrainUrl + "/reset", Map.of());
    }

    private Object callEta(String url, Object body) {
        try {
            Map<?, ?> resp = restTemplate.postForObject(url, body, Map.class);
            return resp != null ? resp.get("data") : null;
        } catch (RestClientResponseException ex) {
            // ETA trả lỗi có chủ đích (chưa đủ đơn, đang huấn luyện): chuyển nguyên mã và thông báo cho Admin
            JsonNode node = parse(ex.getResponseBodyAsString());
            HttpStatus status = ex.getStatusCode().is4xxClientError()
                    ? HttpStatus.valueOf(ex.getStatusCode().value()) : HttpStatus.BAD_GATEWAY;
            throw new ApiException(status, node.path("message").asText("Dịch vụ dự báo ETA báo lỗi"),
                    node.path("data").path("errorCode").asText("ERR_ETA_SERVICE"));
        } catch (RestClientException ex) {
            log.warn("Không gọi được ETA Service: {}", ex.getMessage());
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Dịch vụ dự báo ETA tạm thời không khả dụng, vui lòng thử lại sau", "ERR_ETA_UNAVAILABLE");
        }
    }

    private JsonNode parse(String body) {
        try {
            return objectMapper.readTree(body);
        } catch (Exception ex) {
            return objectMapper.createObjectNode();
        }
    }

    private static String requireSource(String dataSource) {
        if (!DATA_SOURCES.contains(dataSource)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Nguồn dữ liệu phải là ORDER hoặc SIMULATED", "ERR_INVALID_SOURCE", "source");
        }
        return dataSource;
    }
}
