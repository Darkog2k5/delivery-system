package vn.ptit.spx.geocoding.service;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import vn.ptit.spx.geocoding.domain.DistanceMatrixResult;
import vn.ptit.spx.geocoding.domain.LatLng;
import vn.ptit.spx.geocoding.domain.RouteResult;
import vn.ptit.spx.geocoding.provider.RoutingProvider;
import vn.ptit.spx.geocoding.provider.RoutingProvider.RoutingUnavailableException;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class RoutingServiceTest {

    @SuppressWarnings("unchecked")
    private static RoutingService service(RoutingProvider provider) {
        ObjectProvider<RoutingProvider> op = org.mockito.Mockito.mock(ObjectProvider.class);
        org.mockito.Mockito.when(op.getIfAvailable()).thenReturn(provider);
        return new RoutingService(op, 100);
    }

    @Test
    void cachesRouteAndMatrixResponses() {
        AtomicInteger routeCalls = new AtomicInteger();
        AtomicInteger matrixCalls = new AtomicInteger();
        RoutingProvider provider = new RoutingProvider() {
            @Override public String name() { return "OSRM"; }

            @Override public RouteResult route(List<LatLng> waypoints) {
                routeCalls.incrementAndGet();
                return new RouteResult(11.78, 13.0, List.of(11.78), List.of(13.0), waypoints, "OSRM", false);
            }

            @Override public DistanceMatrixResult matrix(List<LatLng> points) {
                matrixCalls.incrementAndGet();
                return new DistanceMatrixResult(
                        new double[][]{{0, 11.78}, {11.89, 0}},
                        new double[][]{{0, 13.0}, {13.5, 0}},
                        "OSRM", false
                );
            }
        };

        RoutingService s = service(provider);
        List<LatLng> pts = List.of(new LatLng(10.7769, 106.7009), new LatLng(10.8494, 106.7537));

        RouteResult r1 = s.route(pts);
        RouteResult r2 = s.route(pts);
        assertFalse(r1.cached());
        assertTrue(r2.cached());
        assertEquals(1, routeCalls.get());

        DistanceMatrixResult m1 = s.matrix(pts);
        DistanceMatrixResult m2 = s.matrix(pts);
        assertFalse(m1.cached());
        assertTrue(m2.cached());
        assertEquals(1, matrixCalls.get());
    }

    @Test
    void opensCircuitBreakerWhenOsrmFails_withoutFallingBackToHaversine() {
        AtomicInteger calls = new AtomicInteger();
        RoutingProvider down = new RoutingProvider() {
            @Override public String name() { return "OSRM"; }

            @Override public RouteResult route(List<LatLng> waypoints) {
                calls.incrementAndGet();
                throw new RoutingUnavailableException("OSRM down");
            }

            @Override public DistanceMatrixResult matrix(List<LatLng> points) {
                calls.incrementAndGet();
                throw new RoutingUnavailableException("OSRM down");
            }
        };

        RoutingService s = service(down);
        for (int i = 0; i < 3; i++) {
            int idx = i;
            assertThrows(RoutingUnavailableException.class, () ->
                    s.route(List.of(new LatLng(10.77 + idx * 0.01, 106.70), new LatLng(10.85, 106.75))));
        }
        assertEquals(CircuitBreaker.State.OPEN, s.circuitState());
        int before = calls.get();
        assertThrows(RoutingUnavailableException.class, () ->
                s.route(List.of(new LatLng(10.71, 106.70), new LatLng(10.85, 106.75))));
        assertEquals(before, calls.get(), "Khi mạch mở, không gọi tiếp sang OSRM");
    }
}
