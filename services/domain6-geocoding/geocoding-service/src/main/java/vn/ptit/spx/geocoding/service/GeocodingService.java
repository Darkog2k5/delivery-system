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
import vn.ptit.spx.geocoding.domain.WardDirectory;
import vn.ptit.spx.geocoding.provider.GeocodingProvider;
import vn.ptit.spx.geocoding.provider.GeocodingProvider.Hit;
import vn.ptit.spx.geocoding.provider.GeocodingProvider.ProviderUnavailableException;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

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
        Hit wrongDistrict = null;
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
            List<Hit> inDistrict = new ArrayList<>();
            List<Hit> elsewhere = new ArrayList<>();
            for (Hit candidate : found) {
                if (offsetKm(candidate, district) > maxDistanceKm) {
                    reason = "OUT_OF_AREA";
                } else if (!StreetMatcher.mentions(candidate.displayName(), street)) {
                    reason = "STREET_MISMATCH";
                } else if (otherDistrict(candidate, district) == null) {
                    inDistrict.add(candidate);
                } else {
                    elsewhere.add(candidate);
                }
            }
            if (!inDistrict.isEmpty()) {
                result = exact(addr, district, best(inDistrict, houseNumber, district));
                break;
            }
            // Chỉ thấy ở quận khác: nhớ lại, thử hết các truy vấn rồi mới kết luận shop chọn nhầm quận
            if (wrongDistrict == null && !elsewhere.isEmpty()) {
                wrongDistrict = best(elsewhere, houseNumber, district);
            }
        }
        if (result == null && wrongDistrict != null) {
            result = exact(addr, district, wrongDistrict);
        }
        if (result == null) {
            result = approximate(addr, district, reason);
        }
        cache.put(key, result);
        return result;
    }

    /**
     * Ưu tiên kết quả có đúng số nhà (theo thứ tự xếp hạng của bản đồ); nếu không có, chỉ khớp được tới
     * con đường thì chọn đoạn gần tâm quận nhất (một tên đường có ở nhiều phường).
     */
    private static Hit best(List<Hit> hits, String houseNumber, District district) {
        return hits.stream()
                .filter(h -> StreetMatcher.mentionsHouseNumber(h.displayName(), houseNumber))
                .findFirst()
                .orElseGet(() -> Collections.min(hits, Comparator.comparingDouble(h -> offsetKm(h, district))));
    }

    private static double offsetKm(Hit h, District district) {
        return GeoMath.districtBoundsOffsetKm(h.lat(), h.lng(), district.lat(), district.lng());
    }

    private static String otherDistrict(Hit h, District chosen) {
        String actual = WardDirectory.districtOf(h.displayName());
        return actual == null || actual.equals(chosen.name()) ? null : actual;
    }

    private GeocodeResult exact(String addr, District district, Hit h) {
        exactResults.incrementAndGet();
        return new GeocodeResult(addr, district.name(), GeoMath.round6(h.lat()), GeoMath.round6(h.lng()),
                Accuracy.EXACT, provider.name(), h.displayName(), null, otherDistrict(h, district), false);
    }

    private static final Pattern TRAILING_COUNTRY = Pattern.compile("(?iu),?\\s*(việt nam|viet nam|vietnam)\\s*$");
    private static final Pattern POSTAL_CODE = Pattern.compile("\\s+\\d{5,6}(?=\\s*(,|$))");
    private static final Pattern ABBR_DUONG = Pattern.compile("(?iu)(^|[,\\s\\d])đ\\.\\s*");
    private static final Pattern LOT_COMMA_NUMBER = Pattern.compile("(?iu)^(lô\\s+[^,]+),\\s*(\\d+[a-z]?)\\s+");
    private static final Pattern LEADING_LOT_SEGMENT = Pattern.compile("(?iu)^lô\\s+[^,]+,\\s*");

    /**
     * Tạo danh sách truy vấn gửi Nominatim theo thứ tự ưu tiên:
     * - Địa chỉ ngắn (vd. "88 Võ Văn Ngân"): thử có tên quận trước, sau đó bỏ tên quận (do sau sắp xếp
     *   đơn vị hành chính, bản đồ có thể không còn tên quận cũ).
     * - Địa chỉ đầy đủ copy từ Google Maps (có mã bưu chính 70000/700000, "Việt Nam", "Đ.", "Lô E2a, 7 Đ. D1"):
     *   chuẩn hóa bỏ mã bưu chính/lặp tỉnh-quốc gia, mở rộng "Đ." -> "Đường", ghép "Lô E2a-7" và thử bỏ "Lô ...".
     * Mọi kết quả vẫn bị kiểm tra bán kính gần tâm quận để tránh khớp nhầm tỉnh khác.
     */
    static List<String> queriesFor(String addr, District district) {
        String cleaned = cleanAddress(addr);
        String cleanedLower = cleaned.toLowerCase(Locale.ROOT);
        String provinceLower = district.province().toLowerCase(Locale.ROOT);
        boolean alreadyHasProvince = cleanedLower.contains(provinceLower);

        Set<String> queries = new LinkedHashSet<>();
        if (alreadyHasProvince) {
            queries.add(cleaned + ", Việt Nam");
        } else {
            queries.add(cleaned + ", " + district.searchName() + ", " + district.province() + ", Việt Nam");
            queries.add(cleaned + ", " + district.province() + ", Việt Nam");
        }

        // Xử lý kiểu địa chỉ khu công nghệ / khu công nghiệp: "Lô E2a, 7 Đ. D1, ..." -> "Lô E2a-7 Đường D1, ..." / "7 Đường D1, ..."
        String lotJoined = LOT_COMMA_NUMBER.matcher(cleaned).replaceFirst("$1-$2 ");
        if (!lotJoined.equals(cleaned)) {
            queries.add(alreadyHasProvince ? lotJoined + ", Việt Nam" : lotJoined + ", " + district.province() + ", Việt Nam");
        }
        String withoutLot = LEADING_LOT_SEGMENT.matcher(cleaned).replaceFirst("").trim();
        if (!withoutLot.equals(cleaned) && !withoutLot.isEmpty()) {
            queries.add(alreadyHasProvince ? withoutLot + ", Việt Nam" : withoutLot + ", " + district.province() + ", Việt Nam");
        }
        return List.copyOf(queries);
    }

    static String cleanAddress(String raw) {
        String s = raw == null ? "" : raw.trim();
        s = TRAILING_COUNTRY.matcher(s).replaceAll("").trim();
        s = POSTAL_CODE.matcher(s).replaceAll("");
        s = ABBR_DUONG.matcher(s).replaceAll("$1Đường ");
        s = s.replaceAll("\\s*,\\s*", ", ").replaceAll("\\s{2,}", " ").replaceAll(",+$", "").trim();
        return s;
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
                "DISTRICT_CATALOG", null, reason, null, false);
    }

    private static String cacheKey(String addr, District district) {
        return addr.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ") + "|" + district.name();
    }
}
