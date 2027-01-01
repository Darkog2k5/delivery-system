package vn.ptit.spx.geocoding.service;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import vn.ptit.spx.geocoding.domain.DistanceMatrixResult;
import vn.ptit.spx.geocoding.domain.LatLng;
import vn.ptit.spx.geocoding.domain.RouteResult;
import vn.ptit.spx.geocoding.provider.RoutingProvider;
import vn.ptit.spx.geocoding.provider.RoutingProvider.RoutingUnavailableException;

import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

/**
 * Dịch vụ định tuyến đường bộ thực tế (OSRM), bọc Cache LRU và Resilience4j Circuit Breaker.
 * Không dùng khoảng cách đường chim bay (Haversine).
 */
@Service
public class RoutingService {

    private static final Logger log = LoggerFactory.getLogger(RoutingService.class);

    private final RoutingProvider provider;
    private final Map<String, RouteResult> routeCache;
    private final Map<String, DistanceMatrixResult> matrixCache;
    private final CircuitBreaker circuitBreaker;

    private final AtomicLong providerCalls = new AtomicLong();
    private final AtomicLong cacheHits = new AtomicLong();

    public RoutingService(
            ObjectProvider<RoutingProvider> provider,
            @Value("${routing.cache-max-entries:5000}") int cacheMaxEntries
    ) {
        this.provider = provider.getIfAvailable();
        this.routeCache = lruMap(cacheMaxEntries);
        this.matrixCache = lruMap(Math.max(200, cacheMaxEntries / 5));
        this.circuitBreaker = CircuitBreaker.of("osrm-routing", CircuitBreakerConfig.custom()
                .slidingWindowSize(10)
                .minimumNumberOfCalls(3)
                .failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofSeconds(30))
                .permittedNumberOfCallsInHalfOpenState(1)
                .recordExceptions(RoutingUnavailableException.class)
                .build());
        circuitBreaker.getEventPublisher().onStateTransition(e ->
                log.warn("Circuit breaker OSRM routing: {}", e.getStateTransition()));
        log.info("Routing provider: {}", this.provider == null ? "DISABLED" : this.provider.name());
    }

    public RouteResult route(List<LatLng> waypoints) {
        if (waypoints == null || waypoints.size() < 2) {
            throw new IllegalArgumentException("Cần ít nhất 2 điểm để định tuyến đường bộ");
        }
        String key = cacheKey(waypoints);
        RouteResult hit = routeCache.get(key);
        if (hit != null) {
            cacheHits.incrementAndGet();
            return hit.asCached();
        }
        if (provider == null) {
            throw new RoutingUnavailableException("Dịch vụ định tuyến OSRM đang tắt");
        }
        try {
            providerCalls.incrementAndGet();
            RouteResult result = circuitBreaker.executeSupplier(() -> provider.route(waypoints));
            routeCache.put(key, result);
            return result;
        } catch (CallNotPermittedException open) {
            throw new RoutingUnavailableException("Circuit breaker OSRM đang mở, tạm thời không thể định tuyến", open);
        }
    }

    public DistanceMatrixResult matrix(List<LatLng> points) {
        if (points == null || points.size() < 2) {
            throw new IllegalArgumentException("Cần ít nhất 2 điểm để tính ma trận khoảng cách đường bộ");
        }
        String key = cacheKey(points);
        DistanceMatrixResult hit = matrixCache.get(key);
        if (hit != null) {
            cacheHits.incrementAndGet();
            return hit.asCached();
        }
        if (provider == null) {
            throw new RoutingUnavailableException("Dịch vụ định tuyến OSRM đang tắt");
        }
        try {
            providerCalls.incrementAndGet();
            DistanceMatrixResult result = circuitBreaker.executeSupplier(() -> provider.matrix(points));
            matrixCache.put(key, result);
            return result;
        } catch (CallNotPermittedException open) {
            throw new RoutingUnavailableException("Circuit breaker OSRM đang mở, tạm thời không thể tính ma trận", open);
        }
    }

    public Map<String, Object> status() {
        return Map.of(
                "provider", provider == null ? "DISABLED" : provider.name(),
                "circuitBreaker", circuitBreaker.getState().name(),
                "routeCacheSize", routeCache.size(),
                "matrixCacheSize", matrixCache.size(),
                "providerCalls", providerCalls.get(),
                "cacheHits", cacheHits.get()
        );
    }

    public CircuitBreaker.State circuitState() {
        return circuitBreaker.getState();
    }

    private static String cacheKey(List<LatLng> points) {
        return points.stream()
                .map(p -> String.format(Locale.US, "%.5f,%.5f", p.lat(), p.lng()))
                .collect(Collectors.joining(";"));
    }

    private static <V> Map<String, V> lruMap(int maxEntries) {
        return Collections.synchronizedMap(new LinkedHashMap<>(256, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, V> eldest) {
                return size() > maxEntries;
            }
        });
    }
}
