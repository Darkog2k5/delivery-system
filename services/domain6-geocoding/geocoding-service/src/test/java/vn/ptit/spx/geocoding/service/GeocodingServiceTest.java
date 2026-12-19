package vn.ptit.spx.geocoding.service;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import vn.ptit.spx.geocoding.catalog.DistrictCatalog;
import vn.ptit.spx.geocoding.domain.GeoMath;
import vn.ptit.spx.geocoding.domain.GeocodeResult;
import vn.ptit.spx.geocoding.domain.GeocodeResult.Accuracy;
import vn.ptit.spx.geocoding.provider.GeocodingProvider;
import vn.ptit.spx.geocoding.provider.GeocodingProvider.Hit;
import vn.ptit.spx.geocoding.provider.GeocodingProvider.ProviderUnavailableException;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

class GeocodingServiceTest {

    /** Nhà cung cấp giả: ghi lại các truy vấn và trả lời theo hàm cấu hình. */
    static class FakeProvider implements GeocodingProvider {
        final List<String> queries = new ArrayList<>();
        Function<String, Optional<Hit>> answer;

        FakeProvider(Function<String, Optional<Hit>> answer) { this.answer = answer; }

        @Override public String name() { return "NOMINATIM"; }

        @Override public Optional<Hit> search(String query) {
            queries.add(query);
            return answer.apply(query);
        }
    }

    @SuppressWarnings("unchecked")
    private static GeocodingService service(GeocodingProvider provider) {
        ObjectProvider<GeocodingProvider> op = org.mockito.Mockito.mock(ObjectProvider.class);
        org.mockito.Mockito.when(op.getIfAvailable()).thenReturn(provider);
        return new GeocodingService(op, 25, 100);
    }

    @Test
    void exactResult_isCached_andQueryIncludesDistrictAndProvince() {
        FakeProvider p = new FakeProvider(q -> Optional.of(new Hit(10.8506, 106.7720, "88 Võ Văn Ngân, Thủ Đức")));
        GeocodingService s = service(p);

        GeocodeResult r1 = s.geocode("88 Võ Văn Ngân", "TP. Thủ Đức");
        assertEquals(Accuracy.EXACT, r1.accuracy());
        assertEquals(10.8506, r1.lat());
        assertFalse(r1.cached());
        assertEquals("88 Võ Văn Ngân, TP. Thủ Đức, Hồ Chí Minh, Việt Nam", p.queries.get(0));

        // cùng địa chỉ, khác khoảng trắng / hoa thường -> lấy từ cache
        GeocodeResult r2 = s.geocode("  88  võ văn ngân ", "TP. Thủ Đức");
        assertTrue(r2.cached());
        assertEquals(1, p.queries.size());
    }

    @Test
    void districtWithProvinceSuffix_usesShortNameInQuery() {
        FakeProvider p = new FakeProvider(q -> Optional.of(new Hit(21.03, 105.85, "Hà Nội")));
        service(p).geocode("12 Hàng Bạc", "Hoàn Kiếm - Hà Nội");
        assertEquals("12 Hàng Bạc, Hoàn Kiếm, Hà Nội, Việt Nam", p.queries.get(0));
    }

    @Test
    void notFound_andOutOfArea_fallBackToApproximate_andAreCached() {
        FakeProvider none = new FakeProvider(q -> Optional.empty());
        GeocodingService s1 = service(none);
        GeocodeResult r = s1.geocode("Hẻm không tồn tại", "Quận 5");
        assertEquals(Accuracy.APPROXIMATE, r.accuracy());
        assertEquals("NOT_FOUND", r.fallbackReason());
        assertTrue(s1.geocode("Hẻm không tồn tại", "Quận 5").cached());
        assertEquals(1, none.queries.size());

        // Khớp nhầm sang Hà Nội trong khi đơn ở Quận 1 -> loại
        FakeProvider far = new FakeProvider(q -> Optional.of(new Hit(21.0285, 105.8542, "Hà Nội")));
        GeocodeResult r2 = service(far).geocode("1 Lê Lợi", "Quận 1");
        assertEquals("OUT_OF_AREA", r2.fallbackReason());
        assertTrue(GeoMath.haversineKm(r2.lat(), r2.lng(), 10.7769, 106.7009) < 1.0);
    }

    @Test
    void providerDown_fallsBack_notCached_thenCircuitOpens() {
        FakeProvider down = new FakeProvider(q -> { throw new ProviderUnavailableException("timeout", null); });
        GeocodingService s = service(down);

        for (int i = 0; i < 3; i++) {
            GeocodeResult r = s.geocode("120 Lê Lợi " + i, "Quận 1");
            assertEquals("PROVIDER_UNAVAILABLE", r.fallbackReason());
        }
        assertEquals(CircuitBreaker.State.OPEN, s.circuitState());
        int callsBefore = down.queries.size();
        GeocodeResult r = s.geocode("Địa chỉ mới", "Quận 1");
        assertEquals("CIRCUIT_OPEN", r.fallbackReason());
        assertEquals(callsBefore, down.queries.size(), "mạch mở thì không gọi dịch vụ bản đồ");
    }

    @Test
    void offlineMode_andEmptyAddress_useApproximate() {
        GeocodingService offline = service(null);
        assertEquals("PROVIDER_DISABLED", offline.geocode("120 Lê Lợi", "Quận 1").fallbackReason());
        assertEquals("EMPTY_ADDRESS", offline.geocode("  ", "Quận 1").fallbackReason());
    }

    @Test
    void approximation_matchesDispatchServiceAlgorithm() {
        // Giá trị tham chiếu tính bằng approximateCoordinates() của Dispatch (TypeScript)
        double[] p = GeoMath.approximate(DistrictCatalog.findOrDefault("Quận 1"), "120 Lê Lợi");
        assertArrayEquals(new double[]{10.778216, 106.699184}, p);
        assertArrayEquals(new double[]{10.848699, 106.753346},
                GeoMath.approximate(DistrictCatalog.findOrDefault("TP. Thủ Đức"), "88 Võ Văn Ngân"));
        double[] again = GeoMath.approximate(DistrictCatalog.findOrDefault("Quận 1"), "  120 LÊ LỢI ");
        assertArrayEquals(p, again, "cùng địa chỉ luôn ra cùng điểm");
        assertTrue(GeoMath.haversineKm(p[0], p[1], 10.7769, 106.7009) < 0.9);
        assertEquals("Quận 1", DistrictCatalog.findOrDefault("Huyện chưa hỗ trợ").name());
    }
}
