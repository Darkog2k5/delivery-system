package vn.ptit.spx.geocoding.provider;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.Optional;

/**
 * OpenStreetMap Nominatim (miễn phí). Tuân thủ chính sách sử dụng:
 * User-Agent nêu rõ ứng dụng, tối đa 1 yêu cầu/giây (các yêu cầu đồng thời được xếp hàng),
 * kết quả được cache ở {@code GeocodingService} để không hỏi lại cùng một địa chỉ.
 */
public class NominatimProvider implements GeocodingProvider {

    private final RestClient rest;
    private final long minIntervalMs;
    private long lastCallAt = 0;

    public NominatimProvider(RestClient rest, long minIntervalMs) {
        this.rest = rest;
        this.minIntervalMs = minIntervalMs;
    }

    @Override
    public String name() {
        return "NOMINATIM";
    }

    @Override
    public Optional<Hit> search(String query) {
        throttle();
        try {
            JsonNode res = rest.get()
                    .uri(b -> b.path("/search")
                            .queryParam("q", query)
                            .queryParam("format", "jsonv2")
                            .queryParam("limit", 1)
                            .queryParam("countrycodes", "vn")
                            .queryParam("accept-language", "vi")
                            .build())
                    .header(HttpHeaders.ACCEPT, "application/json")
                    .retrieve()
                    .body(JsonNode.class);
            if (res == null || !res.isArray() || res.isEmpty()) return Optional.empty();
            JsonNode first = res.get(0);
            return Optional.of(new Hit(first.path("lat").asDouble(), first.path("lon").asDouble(),
                    first.path("display_name").asText(null)));
        } catch (RestClientException e) {
            throw new ProviderUnavailableException("Nominatim lỗi: " + e.getMessage(), e);
        }
    }

    /** Giãn cách tối thiểu giữa 2 lần gọi (giới hạn 1 yêu cầu/giây của Nominatim). */
    private synchronized void throttle() {
        long wait = lastCallAt + minIntervalMs - System.currentTimeMillis();
        if (wait > 0) {
            try {
                Thread.sleep(wait);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        lastCallAt = System.currentTimeMillis();
    }
}
