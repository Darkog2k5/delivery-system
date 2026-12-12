package vn.ptit.spx.orderservice.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;

@Component
public class EtaPredictionClient {

    private static final Logger log = LoggerFactory.getLogger(EtaPredictionClient.class);
    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    public record EtaWindow(String estimatedDeliveryFrom, String estimatedDeliveryTo, String routeType) {}

    private final RestTemplate restTemplate;
    private final String etaPredictUrl;

    public EtaPredictionClient(
            @Value("${integration.eta-predict-url:http://127.0.0.1:8085/api/eta/predict}") String etaPredictUrl
    ) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(1500);
        factory.setReadTimeout(2000);
        this.restTemplate = new RestTemplate(factory);
        this.etaPredictUrl = etaPredictUrl;
    }

    @SuppressWarnings("unchecked")
    public EtaWindow predictOrFallback(
            String senderDistrict,
            String receiverDistrict,
            int actualWeightGram,
            double lengthCm,
            double widthCm,
            double heightCm,
            String fallbackRouteType
    ) {
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("senderDistrict", senderDistrict);
            body.put("receiverDistrict", receiverDistrict);
            body.put("actualWeightGram", actualWeightGram);
            body.put("lengthCm", lengthCm);
            body.put("widthCm", widthCm);
            body.put("heightCm", heightCm);

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);

            Map<String, Object> resp = restTemplate.postForObject(
                    etaPredictUrl,
                    new HttpEntity<>(body, headers),
                    Map.class
            );
            if (resp != null && resp.get("data") instanceof Map<?, ?> dataMap) {
                Object from = dataMap.get("estimatedDeliveryFrom");
                Object to = dataMap.get("estimatedDeliveryTo");
                Object rt = dataMap.get("routeType");
                if (from != null && to != null) {
                    return new EtaWindow(
                            String.valueOf(from),
                            String.valueOf(to),
                            rt != null ? String.valueOf(rt) : fallbackRouteType
                    );
                }
            }
        } catch (Exception ex) {
            log.debug("ETA service unavailable, using deterministic route fallback: {}", ex.getMessage());
        }

        return deterministicFallback(fallbackRouteType, LocalDate.now(VN_ZONE));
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
                rt
        );
    }
}
