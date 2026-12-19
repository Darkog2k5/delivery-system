package vn.ptit.spx.geocoding.service;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import vn.ptit.spx.geocoding.catalog.DistrictCatalog;
import vn.ptit.spx.geocoding.catalog.DistrictCatalog.District;
import vn.ptit.spx.geocoding.domain.GeoMath;
import vn.ptit.spx.geocoding.domain.GeocodeResult;
import vn.ptit.spx.geocoding.domain.GeocodeResult.Accuracy;
import vn.ptit.spx.geocoding.domain.StreetMatcher;
import vn.ptit.spx.geocoding.provider.GeocodingProvider;
import vn.ptit.spx.geocoding.provider.GeocodingProvider.Hit;
import vn.ptit.spx.geocoding.provider.GeocodingProvider.ProviderUnavailableException;

import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Địa chỉ -> tọa độ theo thứ tự:
 * <ol>
 *   <li>Cache (cùng địa chỉ không hỏi lại dịch vụ bản đồ)</li>
 *   <li>Dịch vụ bản đồ bên ngoài (Nominatim), bọc trong Circuit Breaker</li>
 *   <li>Dự phòng: tọa độ xấp xỉ trong quận – hệ thống không bao giờ dừng vì mất bản đồ</li>
 * </ol>
 * Chỉ cache kết quả chắc chắn (tìm thấy / bản đồ trả "không có"); lỗi tạm thời không cache để lần sau thử lại.
 */
@Service
public class GeocodingService {

    private static final Logger log = LoggerFactory.getLogger(GeocodingService.class);

    private final GeocodingProvider provider;
    private final double maxDistanceKm;
    private final Map<String, GeocodeResult> cache;
    private final CircuitBreaker circuitBreaker;

    private final AtomicLong providerCalls = new AtomicLong();
    private final AtomicLong cacheHits = new AtomicLong();
    private final AtomicLong exactResults = new AtomicLong();
    private final AtomicLong approximateResults = new AtomicLong();

    public GeocodingService(
            ObjectProvider<GeocodingProvider> provider,
            @Value("${geocoding.max-distance-from-district-km:25}") double maxDistanceKm,
            @Value("${geocoding.cache-max-entries:5000}") int cacheMaxEntries
    ) {
        this.provider = provider.getIfAvailable();
        this.maxDistanceKm = maxDistanceKm;
        this.cache = Collections.synchronizedMap(new LinkedHashMap<>(256, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, GeocodeResult> eldest) {
                return size() > cacheMaxEntries;
            }
        });
        this.circuitBreaker = CircuitBreaker.of("map-provider", CircuitBreakerConfig.custom()
                .slidingWindowSize(10)
                .minimumNumberOfCalls(3)
                .failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofSeconds(30))
                .permittedNumberOfCallsInHalfOpenState(1)
                .recordExceptions(ProviderUnavailableException.class)
                .build());
        circuitBreaker.getEventPublisher().onStateTransition(e ->
                log.warn("Circuit breaker dịch vụ bản đồ: {}", e.getStateTransition()));
        log.info("Geocoding provider: {}", this.provider == null ? "OFFLINE (chỉ tọa độ xấp xỉ)" : this.provider.name());
    }

    public GeocodeResult geocode(String address, String districtName) {
        String addr = address == null ? "" : address.trim();
        District district = DistrictCatalog.findOrDefault(districtName);

        if (addr.isEmpty()) {
            return approximate(addr, district, "EMPTY_ADDRESS");
        }
        if (provider == null) {
            return approximate(addr, district, "PROVIDER_DISABLED");
        }

        String key = cacheKey(addr, district);
        GeocodeResult hit = cache.get(key);
        if (hit != null) {
            cacheHits.incrementAndGet();
            return hit.asCached();
        }

        GeocodeResult result = null;
        String reason = "NOT_FOUND";
        String street = StreetMatcher.streetOf(addr);
        String houseNumber = StreetMatcher.houseNumberOf(addr);
        for (String query : queriesFor(addr, district)) {
            List<Hit> found;
            try {
                providerCalls.incrementAndGet();
                found = circuitBreaker.executeSupplier(() -> provider.search(query));
            } catch (CallNotPermittedException open) {
                return approximate(addr, district, "CIRCUIT_OPEN");
            } catch (ProviderUnavailableException down) {
                log.warn("Không tra được tọa độ '{}': {}", query, down.getMessage());
                return approximate(addr, district, "PROVIDER_UNAVAILABLE");
            }
            // Trong các kết quả: bỏ kết quả xa quận (trùng tên ở tỉnh khác) và sai tên đường (khớp mờ).
            // Ưu tiên kết quả có đúng số nhà (theo thứ tự xếp hạng của bản đồ); nếu không có, chỉ khớp
            // được tới con đường thì chọn đoạn gần tâm quận nhất (một tên đường có ở nhiều phường).
            Hit h = null;
            double bestKm = Double.MAX_VALUE;
            for (Hit candidate : found) {
                double km = GeoMath.haversineKm(candidate.lat(), candidate.lng(), district.lat(), district.lng());
                if (km > maxDistanceKm) {
                    reason = "OUT_OF_AREA";
                } else if (!StreetMatcher.mentions(candidate.displayName(), street)) {
                    reason = "STREET_MISMATCH";
                } else if (StreetMatcher.mentionsHouseNumber(candidate.displayName(), houseNumber)) {
                    h = candidate;
                    break;
                } else if (km < bestKm) {
                    h = candidate;
                    bestKm = km;
                }
            }
            if (h == null) {
                continue;
            }
            exactResults.incrementAndGet();
            result = new GeocodeResult(addr, district.name(), GeoMath.round6(h.lat()), GeoMath.round6(h.lng()),
                    Accuracy.EXACT, provider.name(), h.displayName(), null, false);
            break;
        }
        if (result == null) {
            result = approximate(addr, district, reason);
        }
        cache.put(key, result);
        return result;
    }

    /**
     * Lượt 1 có tên quận/huyện; lượt 2 bỏ tên quận. Sau khi sắp xếp đơn vị hành chính, bản đồ có thể
     * không còn tên cũ (vd. "TP. Thủ Đức" nay thuộc các phường của TP.HCM) nên lượt 1 không khớp.
     * Kết quả lượt 2 vẫn phải nằm gần tâm quận đã chọn, tránh khớp nhầm đường trùng tên ở nơi khác.
     */
    static List<String> queriesFor(String addr, District district) {
        String withDistrict = addr + ", " + district.searchName() + ", " + district.province() + ", Việt Nam";
        String withoutDistrict = addr + ", " + district.province() + ", Việt Nam";
        return withDistrict.equals(withoutDistrict) ? List.of(withDistrict) : List.of(withDistrict, withoutDistrict);
    }

    public Map<String, Object> status() {
        return Map.of(
                "provider", provider == null ? "OFFLINE" : provider.name(),
                "circuitBreaker", circuitBreaker.getState().name(),
                "cacheSize", cache.size(),
                "providerCalls", providerCalls.get(),
                "cacheHits", cacheHits.get(),
                "exactResults", exactResults.get(),
                "approximateResults", approximateResults.get()
        );
    }

    public CircuitBreaker.State circuitState() {
        return circuitBreaker.getState();
    }

    private GeocodeResult approximate(String addr, District district, String reason) {
        approximateResults.incrementAndGet();
        double[] p = GeoMath.approximate(district, addr);
        return new GeocodeResult(addr, district.name(), p[0], p[1], Accuracy.APPROXIMATE,
                "DISTRICT_CATALOG", null, reason, false);
    }

    private static String cacheKey(String addr, District district) {
        return addr.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ") + "|" + district.name();
    }
}
