package vn.ptit.spx.orderservice.service;

import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.Map;
import java.util.OptionalDouble;
import java.util.concurrent.ConcurrentHashMap;

/** Geocodes full addresses through FDeli's OSM geocoding service and gets road distance from OSRM. */
@Service
public class RoadDistanceService {

    private static final Logger log = LoggerFactory.getLogger(RoadDistanceService.class);
    private static final long CACHE_TTL_MS = 30 * 60 * 1000L;
    private final RestClient geocodingClient;
    private final RestClient routingClient;
    private final Map<String, CachedDistance> cache = new ConcurrentHashMap<>();

    public RoadDistanceService(
            @Value("${integration.geocoding-service-url:http://localhost:8087}") String geocodingBaseUrl,
            @Value("${integration.osrm-base-url:https://router.project-osrm.org}") String osrmBaseUrl
    ) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(3_000);
        requestFactory.setReadTimeout(20_000);
        this.geocodingClient = RestClient.builder().baseUrl(geocodingBaseUrl)
                .requestFactory(requestFactory).build();
        this.routingClient = RestClient.builder().baseUrl(osrmBaseUrl)
                .requestFactory(requestFactory).build();
    }

    public OptionalDouble distanceKm(String senderAddress, String senderDistrict,
                                     String receiverAddress, String receiverDistrict) {
        if (blank(senderAddress) || blank(receiverAddress)) return OptionalDouble.empty();

        String cacheKey = (senderAddress.trim() + "|" + senderDistrict.trim() + "|"
                + receiverAddress.trim() + "|" + receiverDistrict.trim()).toLowerCase();
        CachedDistance cached = cache.get(cacheKey);
        if (cached != null && System.currentTimeMillis() - cached.createdAtMs() < CACHE_TTL_MS) {
            return OptionalDouble.of(cached.distanceKm());
        }

        try {
            JsonNode origin = geocode(senderAddress, senderDistrict);
            JsonNode destination = geocode(receiverAddress, receiverDistrict);
            if (origin == null || destination == null) return OptionalDouble.empty();

            double originLat = origin.path("lat").asDouble(Double.NaN);
            double originLng = origin.path("lng").asDouble(Double.NaN);
            double destinationLat = destination.path("lat").asDouble(Double.NaN);
            double destinationLng = destination.path("lng").asDouble(Double.NaN);
            if (!validCoordinate(originLat, originLng) || !validCoordinate(destinationLat, destinationLng)) {
                log.warn("OSM geocoding returned invalid coordinates; using district estimate");
                return OptionalDouble.empty();
            }

            String coordinates = originLng + "," + originLat + ";" + destinationLng + "," + destinationLat;
            JsonNode response = routingClient.get()
                    .uri("/route/v1/driving/{coordinates}?overview=false&alternatives=false&steps=false", coordinates)
                    .retrieve()
                    .body(JsonNode.class);
            JsonNode routes = response == null ? null : response.path("routes");
            if (routes == null || !routes.isArray() || routes.isEmpty()
                    || !"Ok".equals(response.path("code").asText())) {
                log.warn("OSRM returned no route; using district estimate");
                return OptionalDouble.empty();
            }
            double meters = routes.get(0).path("distance").asDouble(-1);
            if (!Double.isFinite(meters) || meters < 0) return OptionalDouble.empty();

            double distanceKm = meters / 1000.0;
            cache.put(cacheKey, new CachedDistance(distanceKm, System.currentTimeMillis()));
            return OptionalDouble.of(distanceKm);
        } catch (RestClientException | IllegalArgumentException ex) {
            log.warn("OSM road distance lookup failed; using district estimate: {}", ex.getMessage());
            return OptionalDouble.empty();
        }
    }

    private JsonNode geocode(String address, String district) {
        JsonNode response = geocodingClient.get()
                .uri(uri -> uri.path("/api/geo/geocode")
                        .queryParam("address", address)
                        .queryParam("district", district)
                        .build())
                .retrieve()
                .body(JsonNode.class);
        JsonNode result = response == null ? null : response.path("data");
        if (result == null || !"EXACT".equals(result.path("accuracy").asText())) {
            log.info("Address '{}' in '{}' was not geocoded exactly; using district estimate", address, district);
            return null;
        }
        return result;
    }

    private static boolean validCoordinate(double lat, double lng) {
        return Double.isFinite(lat) && Double.isFinite(lng)
                && lat >= -90 && lat <= 90 && lng >= -180 && lng <= 180;
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private record CachedDistance(double distanceKm, long createdAtMs) {}
}
