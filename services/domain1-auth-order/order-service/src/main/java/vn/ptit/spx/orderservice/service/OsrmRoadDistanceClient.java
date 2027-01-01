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
import vn.ptit.spx.orderservice.domain.LocationCatalog;
import vn.ptit.spx.orderservice.domain.LocationCatalog.DistrictLocation;
import vn.ptit.spx.orderservice.domain.OsrmRoadDistanceMatrix;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lấy khoảng cách đường bộ thực tế (km) bằng OSRM, luôn lấy chiều ngắn hơn giữa đi và về:
 * 1. Cả hai địa chỉ tìm thấy trên bản đồ và đúng khu vực đã chọn: đo giữa hai địa chỉ.
 * 2. Địa chỉ nằm ở khu vực khác (shop chọn nhầm): cảnh báo và tính theo khu vực đã chọn.
 * 3. Không đủ địa chỉ: đo giữa 2 tâm khu vực (mất mạng thì tra ma trận OSRM 28x28);
 *    cùng khu vực thì tạm tính {@link LocationCatalog#SAME_DISTRICT_DEFAULT_KM}.
 */
@Service
public class OsrmRoadDistanceClient {

    private static final Logger log = LoggerFactory.getLogger(OsrmRoadDistanceClient.class);

    private record GeoCoord(double lat, double lng, boolean exact, String otherDistrict) {}

    public record RoadDistance(double km, List<String> warnings) {}

    private final RestClient restClient;
    private final String geoMatrixUrl;
    private final String geoGeocodeUrl;
    private final Map<String, Double> routeCache = new ConcurrentHashMap<>();
    private final Map<String, GeoCoord> geocodeCache = new ConcurrentHashMap<>();

    public OsrmRoadDistanceClient(String geoRoutingUrl) {
        this(geoRoutingUrl, siblingUrl(geoRoutingUrl, "/geocode"));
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
        this.geoMatrixUrl = siblingUrl(geoRoutingUrl, "/matrix");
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
        return measure(origin, originAddress, dest, destAddress).km();
    }

    /** Quãng đường tính cước kèm các điều shop cần kiểm tra lại. */
    public RoadDistance measure(
            DistrictLocation origin,
            String originAddress,
            DistrictLocation dest,
            String destAddress
    ) {
        boolean sameDistrict = origin.district().equalsIgnoreCase(dest.district());
        String normOrigin = normalizeAddress(originAddress);
        String normDest = normalizeAddress(destAddress);
        if (sameDistrict && !normOrigin.isEmpty() && normOrigin.equals(normDest)) {
            return new RoadDistance(0.0, List.of());
        }

        String addrKey = "ADDR|" + origin.district() + "|" + normOrigin + "->" + dest.district() + "|" + normDest;
        Double cached = routeCache.get(addrKey);
        if (cached != null) {
            return new RoadDistance(cached, List.of());
        }

        List<String> warnings = new ArrayList<>();
        GeoCoord from = locate(originAddress, origin, "người gửi", warnings);
        GeoCoord to = locate(destAddress, dest, "người nhận", warnings);
        // Chỉ đo theo địa chỉ khi cả hai tìm thấy đúng trong khu vực đã chọn
        if (from != null && to != null) {
            Double liveKm = requestOsrmRouteKm(from.lat(), from.lng(), to.lat(), to.lng());
            if (liveKm != null) {
                routeCache.put(addrKey, liveKm);
                return new RoadDistance(liveKm, List.of());
            }
        }
        if (sameDistrict) {
            warnings.add(String.format(Locale.ROOT,
                    "Chưa đo được quãng đường giữa hai địa chỉ cùng %s, tạm tính %.0f km.",
                    origin.district(), LocationCatalog.SAME_DISTRICT_DEFAULT_KM));
            return new RoadDistance(LocationCatalog.SAME_DISTRICT_DEFAULT_KM, warnings);
        }
        return new RoadDistance(betweenDistrictsKm(origin, dest), warnings);
    }

    private double betweenDistrictsKm(DistrictLocation origin, DistrictLocation dest) {
        String districtKey = origin.district() + "->" + dest.district();
        Double cached = routeCache.get(districtKey);
        if (cached != null) {
            return cached;
        }
        Double liveKm = requestOsrmRouteKm(origin.lat(), origin.lng(), dest.lat(), dest.lng());
        double km = liveKm != null ? liveKm : OsrmRoadDistanceMatrix.distanceKm(origin.district(), dest.district());
        routeCache.put(districtKey, km);
        return km;
    }

    /** Tọa độ chính xác trong khu vực đã chọn; null nếu không tìm thấy hoặc địa chỉ thuộc khu vực khác (kèm cảnh báo). */
    private GeoCoord locate(String address, DistrictLocation chosen, String who, List<String> warnings) {
        if (normalizeAddress(address).isEmpty()) {
            return null;
        }
        GeoCoord coord = geocode(address, chosen.district());
        if (coord == null || !coord.exact()) {
            return null;
        }
        if (coord.otherDistrict() != null) {
            warnings.add("Địa chỉ " + who + " \"" + address.trim() + "\" có vẻ thuộc " + coord.otherDistrict()
                    + ", không phải " + chosen.district() + ". Vui lòng kiểm tra lại; cước đang tính theo " + chosen.district() + ".");
            return null;
        }
        return coord;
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
                GeoCoord coord = new GeoCoord(data.path("lat").asDouble(), data.path("lng").asDouble(), exact,
                        data.hasNonNull("otherDistrict") ? data.path("otherDistrict").asText() : null);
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

    /** Hỏi cả hai chiều trong một lần gọi và lấy chiều ngắn hơn, để cước đi và về bằng nhau. */
    private Double requestOsrmRouteKm(double lat1, double lng1, double lat2, double lng2) {
        if (geoMatrixUrl.isEmpty()) {
            return null;
        }
        try {
            Map<String, Object> body = Map.of(
                    "points", List.of(
                            Map.of("lat", lat1, "lng", lng1),
                            Map.of("lat", lat2, "lng", lng2)
                    )
            );
            JsonNode res = restClient.post()
                    .uri(geoMatrixUrl)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(JsonNode.class);
            JsonNode km = res != null ? res.path("data").path("distancesKm") : null;
            if (km != null && km.path(0).path(1).isNumber() && km.path(1).path(0).isNumber()) {
                double shorter = Math.min(km.path(0).path(1).asDouble(), km.path(1).path(0).asDouble());
                return Math.round(shorter * 100.0) / 100.0;
            }
        } catch (Exception ex) {
            log.debug("Chưa gọi được live OSRM tại {} ({})", geoMatrixUrl, ex.getMessage());
        }
        return null;
    }

    private static String normalizeAddress(String address) {
        if (address == null) return "";
        return address.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    private static String siblingUrl(String routingUrl, String path) {
        if (routingUrl == null || routingUrl.isBlank()) return "";
        if (routingUrl.endsWith("/route")) {
            return routingUrl.substring(0, routingUrl.length() - "/route".length()) + path;
        }
        return "";
    }
}
