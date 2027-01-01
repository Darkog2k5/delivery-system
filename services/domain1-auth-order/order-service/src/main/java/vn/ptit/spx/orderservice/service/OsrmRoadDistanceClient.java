package vn.ptit.spx.orderservice.service;

import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;
import vn.ptit.spx.orderservice.domain.LocationCatalog.DistrictLocation;
import vn.ptit.spx.orderservice.domain.OsrmRoadDistanceMatrix;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lấy khoảng cách đường bộ thực tế (km) bằng OSRM:
 * 1. Nếu có địa chỉ chi tiết người gửi & người nhận (đặc biệt khi giao nội quận/nội thành),
 *    gọi Geocoding Service (/api/geo/geocode) lấy tọa độ thực tế rồi gọi OSRM (/api/geo/route).
 *    Chấm dứt lỗi khoảng cách 0 km cho 2 địa chỉ khác nhau trong cùng một quận/TP.
 * 2. Khi không có địa chỉ chi tiết (hoặc chỉ tra theo cặp quận/tỉnh), gọi OSRM giữa 2 tâm khu vực;
 *    nếu dịch vụ chưa chạy / mất mạng thì tra ma trận đường bộ OSRM 28x28 (không dùng Haversine).
 */
@Service
public class OsrmRoadDistanceClient {

    private static final Logger log = LoggerFactory.getLogger(OsrmRoadDistanceClient.class);

    private record GeoCoord(double lat, double lng, boolean exact) {}

    private final RestClient restClient;
    private final String geoRoutingUrl;
    private final String geoGeocodeUrl;
    private final Map<String, Double> routeCache = new ConcurrentHashMap<>();
    private final Map<String, GeoCoord> geocodeCache = new ConcurrentHashMap<>();

    public OsrmRoadDistanceClient(String geoRoutingUrl) {
        this(geoRoutingUrl, deriveGeocodeUrl(geoRoutingUrl));
    }

    @Autowired
    public OsrmRoadDistanceClient(
            @Value("${integration.geo-routing-url:http://localhost:8087/api/geo/route}") String geoRoutingUrl,
            @Value("${integration.geo-geocode-url:http://localhost:8087/api/geo/geocode}") String geoGeocodeUrl
    ) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(3000);
        factory.setReadTimeout(15000);
        this.restClient = RestClient.builder().requestFactory(factory).build();
        this.geoRoutingUrl = geoRoutingUrl;
        this.geoGeocodeUrl = geoGeocodeUrl;
    }

    public double roadDistanceKm(DistrictLocation origin, DistrictLocation dest) {
        return roadDistanceKm(origin, null, dest, null);
    }

    public double roadDistanceKm(
            DistrictLocation origin,
            String originAddress,
            DistrictLocation dest,
            String destAddress
    ) {
        boolean sameDistrict = origin.district().equalsIgnoreCase(dest.district());
        String normOrigin = normalizeAddress(originAddress);
        String normDest = normalizeAddress(destAddress);
        boolean hasBothAddresses = !normOrigin.isEmpty() && !normDest.isEmpty();

        if (sameDistrict) {
            if (!hasBothAddresses || normOrigin.equals(normDest)) {
                return 0.0;
            }
            String addrKey = "ADDR|" + origin.district() + "|" + normOrigin + "->" + dest.district() + "|" + normDest;
            Double cached = routeCache.get(addrKey);
            if (cached != null) {
                return cached;
            }
            GeoCoord from = geocode(originAddress, origin.district());
            GeoCoord to = geocode(destAddress, dest.district());
            if (from != null && to != null && (from.exact() || to.exact())) {
                Double liveKm = requestOsrmRouteKm(from.lat(), from.lng(), to.lat(), to.lng());
                if (liveKm != null) {
                    if (from.exact() && to.exact()) {
                        routeCache.put(addrKey, liveKm);
                    }
                    return liveKm;
                }
            }
            return 0.0;
        }

        // Khác quận/tỉnh: ưu tiên tọa độ chi tiết khi cả 2 tìm thấy EXACT trên bản đồ
        if (hasBothAddresses && geoGeocodeUrl != null && !geoGeocodeUrl.isBlank()) {
            String addrKey = "ADDR|" + origin.district() + "|" + normOrigin + "->" + dest.district() + "|" + normDest;
            Double cached = routeCache.get(addrKey);
            if (cached != null) {
                return cached;
            }
            GeoCoord from = geocode(originAddress, origin.district());
            GeoCoord to = geocode(destAddress, dest.district());
            if (from != null && to != null && from.exact() && to.exact()) {
                Double liveKm = requestOsrmRouteKm(from.lat(), from.lng(), to.lat(), to.lng());
                if (liveKm != null) {
                    routeCache.put(addrKey, liveKm);
                    return liveKm;
                }
            }
        }

        String districtKey = origin.district() + "->" + dest.district();
        Double cached = routeCache.get(districtKey);
        if (cached != null) {
            return cached;
        }
        Double liveKm = requestOsrmRouteKm(origin.lat(), origin.lng(), dest.lat(), dest.lng());
        if (liveKm != null) {
            routeCache.put(districtKey, liveKm);
            return liveKm;
        }
        double matrixKm = OsrmRoadDistanceMatrix.distanceKm(origin.district(), dest.district());
        routeCache.put(districtKey, matrixKm);
        return matrixKm;
    }

    private GeoCoord geocode(String address, String district) {
        if (geoGeocodeUrl == null || geoGeocodeUrl.isBlank()) {
            return null;
        }
        String cacheKey = district.trim().toLowerCase(Locale.ROOT) + "|" + normalizeAddress(address);
        GeoCoord cached = geocodeCache.get(cacheKey);
        if (cached != null) {
            return cached;
        }
        try {
            URI uri = UriComponentsBuilder.fromHttpUrl(geoGeocodeUrl)
                    .queryParam("address", address.trim())
                    .queryParam("district", district.trim())
                    .build()
                    .encode()
                    .toUri();
            JsonNode res = restClient.get()
                    .uri(uri)
                    .retrieve()
                    .body(JsonNode.class);
            JsonNode data = res != null ? res.path("data") : null;
            if (data != null && data.hasNonNull("lat") && data.hasNonNull("lng")) {
                boolean exact = "EXACT".equalsIgnoreCase(data.path("accuracy").asText());
                GeoCoord coord = new GeoCoord(data.path("lat").asDouble(), data.path("lng").asDouble(), exact);
                if (exact) {
                    geocodeCache.put(cacheKey, coord);
                }
                return coord;
            }
        } catch (Exception ex) {
            log.debug("Không geocode được '{}' ({}): {}", address, district, ex.getMessage());
        }
        return null;
    }

    private Double requestOsrmRouteKm(double lat1, double lng1, double lat2, double lng2) {
        if (geoRoutingUrl == null || geoRoutingUrl.isBlank()) {
            return null;
        }
        try {
            Map<String, Object> body = Map.of(
                    "waypoints", List.of(
                            Map.of("lat", lat1, "lng", lng1),
                            Map.of("lat", lat2, "lng", lng2)
                    )
            );
            JsonNode res = restClient.post()
                    .uri(geoRoutingUrl)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(JsonNode.class);
            JsonNode distNode = res != null ? res.path("data").path("distanceKm") : null;
            if (distNode != null && distNode.isNumber() && distNode.asDouble() >= 0) {
                return Math.round(distNode.asDouble() * 100.0) / 100.0;
            }
        } catch (Exception ex) {
            log.debug("Chưa gọi được live OSRM tại {} ({})", geoRoutingUrl, ex.getMessage());
        }
        return null;
    }

    private static String normalizeAddress(String address) {
        if (address == null) return "";
        return address.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    private static String deriveGeocodeUrl(String routingUrl) {
        if (routingUrl == null || routingUrl.isBlank()) return "";
        if (routingUrl.endsWith("/route")) {
            return routingUrl.substring(0, routingUrl.length() - "/route".length()) + "/geocode";
        }
        return "";
    }
}
