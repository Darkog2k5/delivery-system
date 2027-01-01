package vn.ptit.spx.orderservice.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import vn.ptit.spx.orderservice.exception.ApiException;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Optional;

public final class LocationCatalog {

    public record DistrictLocation(
            String district,
            String province,
            String region,
            double lat,
            double lng,
            String hubCode,
            String hubName
    ) {}

    private static final List<DistrictLocation> LOCATIONS = List.of(
            // Miền Nam - TP. Hồ Chí Minh (10 Quận/Huyện gốc)
            new DistrictLocation("Quận 1", "TP. Hồ Chí Minh", "NAM", 10.7769, 106.7009, "HUB-Q1", "Bưu cục Trung tâm Quận 1"),
            new DistrictLocation("TP. Thủ Đức", "TP. Hồ Chí Minh", "NAM", 10.8494, 106.7537, "HUB-TD", "Trạm Trung Chuyển TP. Thủ Đức"),
            new DistrictLocation("Quận Tân Bình", "TP. Hồ Chí Minh", "NAM", 10.8014, 106.6528, "HUB-TB", "Bưu cục Tân Bình"),
            new DistrictLocation("Quận Bình Thạnh", "TP. Hồ Chí Minh", "NAM", 10.8106, 106.7091, "HUB-BT", "Bưu cục Bình Thạnh"),
            new DistrictLocation("Quận 3", "TP. Hồ Chí Minh", "NAM", 10.7844, 106.6844, "HUB-Q1", "Bưu cục Trung tâm Quận 1"),
            new DistrictLocation("Quận 5", "TP. Hồ Chí Minh", "NAM", 10.7540, 106.6634, "HUB-Q1", "Bưu cục Trung tâm Quận 1"),
            new DistrictLocation("Quận 7", "TP. Hồ Chí Minh", "NAM", 10.7340, 106.7218, "HUB-Q1", "Bưu cục Trung tâm Quận 1"),
            new DistrictLocation("Quận 10", "TP. Hồ Chí Minh", "NAM", 10.7746, 106.6675, "HUB-TB", "Bưu cục Tân Bình"),
            new DistrictLocation("Quận Gò Vấp", "TP. Hồ Chí Minh", "NAM", 10.8387, 106.6653, "HUB-TB", "Bưu cục Tân Bình"),
            new DistrictLocation("Quận Phú Nhuận", "TP. Hồ Chí Minh", "NAM", 10.7992, 106.6803, "HUB-BT", "Bưu cục Bình Thạnh"),

            // Miền Nam - Đông Nam Bộ & ĐBSCL
            new DistrictLocation("Thủ Dầu Một - Bình Dương", "Bình Dương", "NAM", 10.9804, 106.6519, "HUB-TD", "Trạm Trung Chuyển TP. Thủ Đức"),
            new DistrictLocation("Biên Hòa - Đồng Nai", "Đồng Nai", "NAM", 10.9574, 106.8427, "HUB-TD", "Trạm Trung Chuyển TP. Thủ Đức"),
            new DistrictLocation("Vũng Tàu - Bà Rịa Vũng Tàu", "Bà Rịa - Vũng Tàu", "NAM", 10.3460, 107.0843, "HUB-TD", "Trạm Trung Chuyển TP. Thủ Đức"),
            new DistrictLocation("Ninh Kiều - Cần Thơ", "Cần Thơ", "NAM", 10.0452, 105.7469, "HUB-CT", "Trung tâm Khai thác ĐBSCL - Cần Thơ"),
            new DistrictLocation("Mỹ Tho - Tiền Giang", "Tiền Giang", "NAM", 10.3600, 106.3600, "HUB-CT", "Trung tâm Khai thác ĐBSCL - Cần Thơ"),
            new DistrictLocation("Rạch Giá - Kiên Giang", "Kiên Giang", "NAM", 10.0125, 105.0809, "HUB-CT", "Trung tâm Khai thác ĐBSCL - Cần Thơ"),

            // Miền Trung & Tây Nguyên
            new DistrictLocation("Hải Châu - Đà Nẵng", "Đà Nẵng", "TRUNG", 16.0544, 108.2022, "HUB-DN", "Trung tâm Khai thác Miền Trung - Đà Nẵng"),
            new DistrictLocation("Huế - Thừa Thiên Huế", "Thừa Thiên Huế", "TRUNG", 16.4637, 107.5909, "HUB-DN", "Trung tâm Khai thác Miền Trung - Đà Nẵng"),
            new DistrictLocation("Vinh - Nghệ An", "Nghệ An", "TRUNG", 18.6796, 105.6813, "HUB-DN", "Trung tâm Khai thác Miền Trung - Đà Nẵng"),
            new DistrictLocation("Quy Nhơn - Bình Định", "Bình Định", "TRUNG", 13.7830, 109.2197, "HUB-DN", "Trung tâm Khai thác Miền Trung - Đà Nẵng"),
            new DistrictLocation("Nha Trang - Khánh Hòa", "Khánh Hòa", "TRUNG", 12.2388, 109.1967, "HUB-DN", "Trung tâm Khai thác Miền Trung - Đà Nẵng"),
            new DistrictLocation("Đà Lạt - Lâm Đồng", "Lâm Đồng", "TRUNG", 11.9404, 108.4583, "HUB-DN", "Trung tâm Khai thác Miền Trung - Đà Nẵng"),

            // Miền Bắc
            new DistrictLocation("Hoàn Kiếm - Hà Nội", "Hà Nội", "BAC", 21.0285, 105.8542, "HUB-HN", "Trung tâm Khai thác Miền Bắc - Hà Nội"),
            new DistrictLocation("Cầu Giấy - Hà Nội", "Hà Nội", "BAC", 21.0362, 105.7906, "HUB-HN", "Trung tâm Khai thác Miền Bắc - Hà Nội"),
            new DistrictLocation("Hồng Bàng - Hải Phòng", "Hải Phòng", "BAC", 20.8561, 106.6822, "HUB-HP", "Bưu cục Duyên hải Bắc Bộ - Hải Phòng"),
            new DistrictLocation("Hạ Long - Quảng Ninh", "Quảng Ninh", "BAC", 20.9599, 107.0425, "HUB-HP", "Bưu cục Duyên hải Bắc Bộ - Hải Phòng"),
            new DistrictLocation("TP. Bắc Ninh", "Bắc Ninh", "BAC", 21.1861, 106.0763, "HUB-HN", "Trung tâm Khai thác Miền Bắc - Hà Nội"),
            new DistrictLocation("TP. Thái Nguyên", "Thái Nguyên", "BAC", 21.5942, 105.8482, "HUB-HN", "Trung tâm Khai thác Miền Bắc - Hà Nội")
    );

    private static final double[][] ROAD_KM = loadRoadDistances();

    private LocationCatalog() {}

    public static List<DistrictLocation> getAll() {
        return LOCATIONS;
    }

    public static DistrictLocation resolveOrThrow(String districtName, String fieldName) {
        if (districtName == null || districtName.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Vui lòng chọn khu vực/tỉnh thành hợp lệ",
                    "ERR_INVALID_LOCATION",
                    fieldName);
        }
        String normalized = districtName.trim().toLowerCase();
        Optional<DistrictLocation> exact = LOCATIONS.stream()
                .filter(l -> l.district().toLowerCase().equals(normalized))
                .findFirst();
        if (exact.isPresent()) {
            return exact.get();
        }
        Optional<DistrictLocation> byDistrict = LOCATIONS.stream()
                .filter(l -> normalized.contains(l.district().toLowerCase()) || l.district().toLowerCase().contains(normalized))
                .findFirst();
        if (byDistrict.isPresent()) {
            return byDistrict.get();
        }
        return LOCATIONS.stream()
                .filter(l -> normalized.contains(l.province().toLowerCase()) || l.province().toLowerCase().contains(normalized))
                .findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST,
                        "Không xác định được tọa độ cho khu vực: " + districtName,
                        "ERR_UNKNOWN_DISTRICT",
                        fieldName));
    }

    public static String classifyRoute(DistrictLocation origin, DistrictLocation dest) {
        if (origin.province().equalsIgnoreCase(dest.province())) {
            return "INTRA_PROVINCE";
        }
        if (origin.region().equalsIgnoreCase(dest.region())) {
            return "INTRA_REGION";
        }
        if ("TRUNG".equalsIgnoreCase(origin.region()) || "TRUNG".equalsIgnoreCase(dest.region())) {
            return "ADJACENT_REGION";
        }
        return "CROSS_COUNTRY";
    }

    public static String routeLabel(String routeType) {
        if (routeType == null) return "Nội tỉnh / Nội thành";
        return switch (routeType) {
            case "INTRA_REGION" -> "Nội miền";
            case "ADJACENT_REGION" -> "Cận miền";
            case "CROSS_COUNTRY" -> "Liên miền Bắc - Nam";
            default -> "Nội tỉnh / Nội thành";
        };
    }

    /** Quãng đường bộ (km) giữa hai khu vực trong danh mục. */
    public static double roadDistanceKm(DistrictLocation origin, DistrictLocation dest) {
        return ROAD_KM[LOCATIONS.indexOf(origin)][LOCATIONS.indexOf(dest)];
    }

    /** Đọc bảng do scripts/build-road-distances.py tạo (cùng nội dung với bảng của ETA Service). */
    private static double[][] loadRoadDistances() {
        try (InputStream in = LocationCatalog.class.getResourceAsStream("/road_distances_km.json")) {
            RoadDistances table = new ObjectMapper().readValue(in, RoadDistances.class);
            if (!table.districts().equals(LOCATIONS.stream().map(DistrictLocation::district).toList())) {
                throw new IllegalStateException(
                        "Bảng quãng đường không khớp danh mục, chạy lại scripts/build-road-distances.py");
            }
            return table.km();
        } catch (IOException e) {
            throw new UncheckedIOException("Không đọc được road_distances_km.json", e);
        }
    }

    private record RoadDistances(String source, String fetchedOn, List<String> districts, double[][] km) {}
}
