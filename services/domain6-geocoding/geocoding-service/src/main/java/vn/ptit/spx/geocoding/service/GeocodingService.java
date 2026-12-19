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
import vn.ptit.spx.geocoding.provider.GeocodingProvider;
import vn.ptit.spx.geocoding.provider.GeocodingProvider.Hit;
import vn.ptit.spx.geocoding.provider.GeocodingProvider.ProviderUnavailableException;

import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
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

        String query = addr + ", " + district.searchName() + ", " + district.province() + ", Việt Nam";
        Optional<Hit> found;
        try {
            providerCalls.incrementAndGet();
            found = circuitBreaker.executeSupplier(() -> provider.search(query));
        } catch (CallNotPermittedException open) {
            return approximate(addr, district, "CIRCUIT_OPEN");
        } catch (ProviderUnavailableException down) {
            log.warn("Không tra được tọa độ '{}': {}", query, down.getMessage());
            return approximate(addr, district, "PROVIDER_UNAVAILABLE");
        }

        GeocodeResult result;
        if (found.isEmpty()) {
            result = approximate(addr, district, "NOT_FOUND");
        } else {
            Hit h = found.get();
            double km = GeoMath.haversineKm(h.lat(), h.lng(), district.lat(), district.lng());
            if (km > maxDistanceKm) {
                // Bản đồ khớp nhầm sang nơi khác (trùng tên đường ở tỉnh khác...)
                result = approximate(addr, district, "OUT_OF_AREA");
            } else {
                exactResults.incrementAndGet();
                result = new GeocodeResult(addr, district.name(), GeoMath.round6(h.lat()), GeoMath.round6(h.lng()),
                        Accuracy.EXACT, provider.name(), h.displayName(), null, false);
            }
        }
        cache.put(key, result);
        return result;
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
