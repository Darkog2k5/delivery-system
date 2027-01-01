package vn.ptit.spx.geocoding.domain;

import java.util.HashMap;
import java.util.Map;

/**
 * Nhận ra khu vực FDeli của một kết quả bản đồ, để phát hiện shop chọn nhầm quận.
 * Sau khi bỏ cấp quận (07/2025), bản đồ chỉ còn ghi tên phường mới, nên cần bảng phường -> quận cũ.
 * Phường không có trong bảng thì trả về null (không kết luận), tránh cảnh báo sai.
 */
public final class WardDirectory {

    private static final Map<String, String> HO_CHI_MINH = new HashMap<>();
    private static final Map<String, String> HA_NOI = new HashMap<>();

    static {
        add(HO_CHI_MINH, "Quận 1", "Sài Gòn", "Tân Định", "Bến Thành", "Cầu Ông Lãnh");
        add(HO_CHI_MINH, "Quận 3", "Bàn Cờ", "Xuân Hòa", "Nhiêu Lộc");
        add(HO_CHI_MINH, "Quận 5", "Chợ Quán", "An Đông", "Chợ Lớn");
        add(HO_CHI_MINH, "Quận 7", "Phú Thuận", "Tân Mỹ", "Tân Thuận", "Tân Hưng");
        add(HO_CHI_MINH, "Quận 10", "Diên Hồng", "Vườn Lài", "Hòa Hưng");
        add(HO_CHI_MINH, "Quận Bình Thạnh", "Gia Định", "Bình Thạnh", "Bình Lợi Trung", "Thạnh Mỹ Tây", "Bình Quới");
        add(HO_CHI_MINH, "Quận Phú Nhuận", "Đức Nhuận", "Cầu Kiệu", "Phú Nhuận");
        add(HO_CHI_MINH, "Quận Gò Vấp", "Hạnh Thông", "An Nhơn", "Gò Vấp", "An Hội Đông", "Thông Tây Hội", "An Hội Tây");
        add(HO_CHI_MINH, "Quận Tân Bình", "Tân Sơn Hòa", "Tân Sơn Nhất", "Tân Hòa", "Bảy Hiền", "Tân Bình", "Tân Sơn");
        add(HO_CHI_MINH, "TP. Thủ Đức", "Hiệp Bình", "Thủ Đức", "Tam Bình", "Linh Xuân", "Tăng Nhơn Phú", "Long Bình",
                "Long Phước", "Long Trường", "Cát Lái", "Bình Trưng", "Phước Long", "An Khánh");
        // Bản đồ có thể còn giữ tên quận cũ; tên quận luôn được ưu tiên hơn tên phường
        for (String q : new String[]{"Quận 1", "Quận 3", "Quận 5", "Quận 7", "Quận 10", "Quận Bình Thạnh",
                "Quận Phú Nhuận", "Quận Gò Vấp", "Quận Tân Bình"}) {
            HO_CHI_MINH.put(StreetMatcher.normalize(q), q);
        }
        HO_CHI_MINH.put("thanh pho thu duc", "TP. Thủ Đức");

        add(HA_NOI, "Hoàn Kiếm - Hà Nội", "Hoàn Kiếm");
        add(HA_NOI, "Cầu Giấy - Hà Nội", "Cầu Giấy", "Nghĩa Đô", "Yên Hòa");
        HA_NOI.put("quan hoan kiem", "Hoàn Kiếm - Hà Nội");
        HA_NOI.put("quan cau giay", "Cầu Giấy - Hà Nội");
    }

    private WardDirectory() {
    }

    /** Khu vực chứa địa chỉ bản đồ trả về, hoặc null nếu không đủ căn cứ. */
    public static String districtOf(String displayName) {
        String whole = " " + StreetMatcher.normalize(displayName) + " ";
        Map<String, String> areas = whole.contains(" ho chi minh ") ? HO_CHI_MINH
                : whole.contains(" ha noi ") ? HA_NOI : Map.of();
        String byWard = null;
        for (String part : displayName == null ? new String[0] : displayName.split(",")) {
            String name = StreetMatcher.normalize(part);
            String district = areas.get(name);
            if (district == null) continue;
            if (!name.startsWith("phuong ")) return district;
            if (byWard == null) byWard = district;
        }
        return byWard;
    }

    private static void add(Map<String, String> map, String district, String... wards) {
        for (String ward : wards) map.put("phuong " + StreetMatcher.normalize(ward), district);
    }
}
