package vn.ptit.spx.geocoding.service;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import vn.ptit.spx.geocoding.catalog.DistrictCatalog;
import vn.ptit.spx.geocoding.domain.GeoMath;
import vn.ptit.spx.geocoding.domain.GeocodeResult;
import vn.ptit.spx.geocoding.domain.GeocodeResult.Accuracy;
import vn.ptit.spx.geocoding.domain.WardDirectory;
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

        @Override public List<Hit> search(String query) {
            queries.add(query);
            return answer.apply(query).map(List::of).orElse(List.of());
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
        assertEquals(2, none.queries.size(), "có tên quận + không tên quận, lần sau lấy cache");

        // Khớp nhầm sang Hà Nội trong khi đơn ở Quận 1 -> loại
        FakeProvider far = new FakeProvider(q -> Optional.of(new Hit(21.0285, 105.8542, "Hà Nội")));
        GeocodeResult r2 = service(far).geocode("1 Lê Lợi", "Quận 1");
        assertEquals("OUT_OF_AREA", r2.fallbackReason());
        assertTrue(GeoMath.districtBoundsOffsetKm(r2.lat(), r2.lng(), 10.7769, 106.7009) < 1.0);
    }

    @Test
    void notFoundWithDistrict_retriesWithoutDistrict() {
        // Sau sáp nhập, bản đồ không còn "Thủ Đức" -> lượt 1 trống, lượt 2 (bỏ tên quận) tìm ra
        FakeProvider p = new FakeProvider(q -> q.contains("Thủ Đức")
                ? Optional.empty()
                : Optional.of(new Hit(10.8477107, 106.7856729, "97 Man Thiện, Phường Tăng Nhơn Phú")));
        GeocodeResult r = service(p).geocode("97 Man Thiện", "TP. Thủ Đức");
        assertEquals(Accuracy.EXACT, r.accuracy());
        assertEquals(10.847711, r.lat());
        assertEquals(List.of("97 Man Thiện, TP. Thủ Đức, Hồ Chí Minh, Việt Nam",
                "97 Man Thiện, Hồ Chí Minh, Việt Nam"), p.queries);
    }

    @Test
    void retryWithoutDistrict_stillRejectsFarAwayMatch() {
        // Lượt 2 khớp "Lê Lợi" ở TP.HCM, cách Vũng Tàu > 25 km -> vẫn loại
        FakeProvider p = new FakeProvider(q -> q.startsWith("50 Lê Lợi, Vũng Tàu,")
                ? Optional.empty()
                : Optional.of(new Hit(10.7735, 106.7008, "Lê Lợi, Phường Sài Gòn")));
        GeocodeResult r = service(p).geocode("50 Lê Lợi", "Vũng Tàu - Bà Rịa Vũng Tàu");
        assertEquals(2, p.queries.size());
        assertEquals(Accuracy.APPROXIMATE, r.accuracy());
        assertEquals("OUT_OF_AREA", r.fallbackReason());
    }

    @Test
    void fuzzyMatchOnAnotherStreet_isRejected() {
        // Nominatim tìm mờ: "58 Trường Sơn" trả về đường Trường Chinh -> không nhận là EXACT
        FakeProvider p = new FakeProvider(q -> Optional.of(
                new Hit(10.8023, 106.6364, "Trường Chinh, Phường Tân Sơn Nhì, Thành phố Hồ Chí Minh")));
        GeocodeResult r = service(p).geocode("58 Trường Sơn", "Quận Tân Bình");
        assertEquals(Accuracy.APPROXIMATE, r.accuracy());
        assertEquals("STREET_MISMATCH", r.fallbackReason());
    }

    @Test
    void sameStreetInSeveralWards_picksTheOneNearestTheDistrict() {
        // Có 2 đường Trường Sơn: Tân Bình (gần sân bay) và Hòa Hưng (quận 10 cũ); Nominatim xếp Hòa Hưng trước
        GeocodingProvider p = new GeocodingProvider() {
            @Override public String name() { return "NOMINATIM"; }
            @Override public List<Hit> search(String query) {
                return List.of(
                        new Hit(10.78166, 106.66303, "Trường Sơn, Cư xá Bắc Hải, Phường Hòa Hưng"),
                        new Hit(10.81552, 106.63232, "Trường Chinh, Phường Tân Sơn"),
                        new Hit(10.80813, 106.66470, "Trường Sơn, Phường Tân Sơn Hòa"));
            }
        };
        GeocodeResult r = service(p).geocode("58 Trường Sơn", "Quận Tân Bình");
        assertEquals(Accuracy.EXACT, r.accuracy());
        assertEquals(10.80813, r.lat());
        assertEquals("Trường Sơn, Phường Tân Sơn Hòa", r.matchedAddress());
    }

    @Test
    void candidateWithExactHouseNumber_winsOverNearerRoadSegment() {
        // Đường dài: đoạn đường gần tâm quận hơn, nhưng điểm có đúng số nhà 135 mới là đích
        GeocodingProvider p = new GeocodingProvider() {
            @Override public String name() { return "NOMINATIM"; }
            @Override public List<Hit> search(String query) {
                return List.of(
                        new Hit(10.7770, 106.7000, "Nam Kỳ Khởi Nghĩa, Phường Sài Gòn"),
                        new Hit(10.7770, 106.6953, "Dinh Độc Lập, 135, Nam Kỳ Khởi Nghĩa, Phường Bến Thành"));
            }
        };
        GeocodeResult r = service(p).geocode("135 Nam Kỳ Khởi Nghĩa", "Quận 1");
        assertEquals(106.6953, r.lng());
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
    void googleMapsAddress_stripsPostalCodeCountry_expandsAbbr_andHandlesLotSegment() {
        FakeProvider p = new FakeProvider(q -> q.startsWith("Lô E2a-7 Đường D1")
                ? Optional.of(new Hit(10.8414168, 106.8100745, "Trường Đại học FPT Thành phố Hồ Chí Minh, Lô E2a-7, Đường D1, Tăng Nhơn Phú"))
                : Optional.empty());
        GeocodeResult r = service(p).geocode("Lô E2a, 7 Đ. D1, Tăng Nhơn Phú, Hồ Chí Minh 700000, Việt Nam", "TP. Thủ Đức");
        assertEquals(Accuracy.EXACT, r.accuracy());
        assertEquals(10.841417, r.lat());
        assertEquals(106.810075, r.lng());
        assertFalse(p.queries.get(0).contains("700000"));
        assertFalse(p.queries.get(0).contains("TP. Thủ Đức"), "không lặp lại quận/thành phố khi địa chỉ đã có Hồ Chí Minh");
        assertEquals("Lô E2a, 7 Đường D1, Tăng Nhơn Phú, Hồ Chí Minh, Việt Nam", p.queries.get(0));
        assertEquals("Lô E2a-7 Đường D1, Tăng Nhơn Phú, Hồ Chí Minh, Việt Nam", p.queries.get(1));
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
        assertTrue(GeoMath.districtBoundsOffsetKm(p[0], p[1], 10.7769, 106.7009) < 0.9);
        assertEquals("Quận 1", DistrictCatalog.findOrDefault("Huyện chưa hỗ trợ").name());
    }

    @Test
    void addressFoundOnlyInAnotherDistrict_isReported() {
        String vvn = "Võ Văn Ngân, Khu phố 15, Phường Thủ Đức, Thành phố Hồ Chí Minh, 71319, Việt Nam";
        FakeProvider p = new FakeProvider(q -> Optional.of(new Hit(10.850616, 106.765382, vvn)));
        GeocodeResult wrong = service(p).geocode("180 Võ Văn Ngân", "Quận 7");
        assertEquals("TP. Thủ Đức", wrong.otherDistrict());
        assertEquals(2, p.queries.size(), "thử cả truy vấn không có tên quận trước khi kết luận");
        assertNull(service(p).geocode("180 Võ Văn Ngân", "TP. Thủ Đức").otherDistrict());
    }

    @Test
    void matchInsideTheChosenDistrict_winsOverHouseNumberElsewhere() {
        GeocodingProvider p = new GeocodingProvider() {
            @Override public String name() { return "NOMINATIM"; }
            @Override public List<Hit> search(String query) {
                return List.of(
                        new Hit(10.7735, 106.7008, "50, Lê Lợi, Phường Bến Thành, Thành phố Hồ Chí Minh"),
                        new Hit(10.8220, 106.6860, "Lê Lợi, Phường Hạnh Thông, Thành phố Hồ Chí Minh"));
            }
        };
        GeocodeResult r = service(p).geocode("50 Lê Lợi", "Quận Gò Vấp");
        assertEquals(10.8220, r.lat());
        assertNull(r.otherDistrict());
    }

    @Test
    void wardDirectory_matchesWholeNamesOnly_andStaysSilentWhenUnsure() {
        assertEquals("Quận Tân Bình", WardDirectory.districtOf("A, Phường Tân Sơn Hòa, Thành phố Hồ Chí Minh"));
        assertEquals("Quận 7", WardDirectory.districtOf("A, Phường Bình Thuận, Quận 7, Thành phố Hồ Chí Minh"));
        assertEquals("Quận 10", WardDirectory.districtOf("A, Phường Tân Mỹ, Quận 10, Thành phố Hồ Chí Minh"));
        assertEquals("Cầu Giấy - Hà Nội", WardDirectory.districtOf("Xuân Thủy, Phường Cầu Giấy, Thành phố Hà Nội"));
        assertNull(WardDirectory.districtOf("A, Phường Khánh Hội, Thành phố Hồ Chí Minh"), "Quận 4 cũ không có trong danh mục");
        assertNull(WardDirectory.districtOf("A, Phường An Khánh, Thành phố Cần Thơ"));
        assertNull(WardDirectory.districtOf(null));
        java.util.Set<String> known = new java.util.HashSet<>();
        DistrictCatalog.all().forEach(d -> known.add(d.name()));
        assertTrue(known.contains(WardDirectory.districtOf("Phường An Khánh, Hồ Chí Minh")));
    }
}
