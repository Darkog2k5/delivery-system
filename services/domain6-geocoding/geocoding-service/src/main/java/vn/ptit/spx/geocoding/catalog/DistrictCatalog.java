package vn.ptit.spx.geocoding.catalog;

import java.util.List;
import java.util.Optional;

/**
 * Danh mục khu vực FDeli phục vụ (đồng bộ với LocationCatalog của Order Service):
 * tâm quận/thành phố dùng để kiểm tra kết quả và làm tọa độ dự phòng.
 */
public final class DistrictCatalog {

    public record District(String name, String province, double lat, double lng) {

        /** "Hoàn Kiếm - Hà Nội" -> "Hoàn Kiếm" (phần dùng để tìm kiếm) */
        public String searchName() {
            int dash = name.indexOf(" - ");
            return dash > 0 ? name.substring(0, dash) : name;
        }
    }

    public static final String DEFAULT_DISTRICT = "Quận 1";

    private static final List<District> DISTRICTS = List.of(
            new District("Quận 1", "Hồ Chí Minh", 10.7769, 106.7009),
            new District("TP. Thủ Đức", "Hồ Chí Minh", 10.8494, 106.7537),
            new District("Quận Tân Bình", "Hồ Chí Minh", 10.8014, 106.6528),
            new District("Quận Bình Thạnh", "Hồ Chí Minh", 10.8106, 106.7091),
            new District("Quận 3", "Hồ Chí Minh", 10.7844, 106.6844),
            new District("Quận 5", "Hồ Chí Minh", 10.7540, 106.6634),
            new District("Quận 7", "Hồ Chí Minh", 10.7340, 106.7218),
            new District("Quận 10", "Hồ Chí Minh", 10.7746, 106.6675),
            new District("Quận Gò Vấp", "Hồ Chí Minh", 10.8387, 106.6653),
            new District("Quận Phú Nhuận", "Hồ Chí Minh", 10.7992, 106.6803),

            new District("Thủ Dầu Một - Bình Dương", "Bình Dương", 10.9804, 106.6519),
            new District("Biên Hòa - Đồng Nai", "Đồng Nai", 10.9574, 106.8427),
            new District("Vũng Tàu - Bà Rịa Vũng Tàu", "Bà Rịa - Vũng Tàu", 10.3460, 107.0843),
            new District("Ninh Kiều - Cần Thơ", "Cần Thơ", 10.0452, 105.7469),
            new District("Mỹ Tho - Tiền Giang", "Tiền Giang", 10.3600, 106.3600),
            new District("Rạch Giá - Kiên Giang", "Kiên Giang", 10.0125, 105.0809),

            new District("Hải Châu - Đà Nẵng", "Đà Nẵng", 16.0544, 108.2022),
            new District("Huế - Thừa Thiên Huế", "Thừa Thiên Huế", 16.4637, 107.5909),
            new District("Vinh - Nghệ An", "Nghệ An", 18.6796, 105.6813),
            new District("Quy Nhơn - Bình Định", "Bình Định", 13.7830, 109.2197),
            new District("Nha Trang - Khánh Hòa", "Khánh Hòa", 12.2388, 109.1967),
            new District("Đà Lạt - Lâm Đồng", "Lâm Đồng", 11.9404, 108.4583),

            new District("Hoàn Kiếm - Hà Nội", "Hà Nội", 21.0285, 105.8542),
            new District("Cầu Giấy - Hà Nội", "Hà Nội", 21.0362, 105.7906),
            new District("Hồng Bàng - Hải Phòng", "Hải Phòng", 20.8561, 106.6822),
            new District("Hạ Long - Quảng Ninh", "Quảng Ninh", 20.9599, 107.0425),
            new District("TP. Bắc Ninh", "Bắc Ninh", 21.1861, 106.0763),
            new District("TP. Thái Nguyên", "Thái Nguyên", 21.5942, 105.8482)
    );

    private DistrictCatalog() {
    }

    public static List<District> all() {
        return DISTRICTS;
    }

    public static Optional<District> find(String name) {
        if (name == null) return Optional.empty();
        String n = name.trim();
        return DISTRICTS.stream().filter(d -> d.name().equalsIgnoreCase(n)).findFirst();
    }

    /** Khu vực không có trong danh mục thì dùng Quận 1 (giống Dispatch Service). */
    public static District findOrDefault(String name) {
        return find(name).orElseGet(() -> find(DEFAULT_DISTRICT).orElseThrow());
    }
}
