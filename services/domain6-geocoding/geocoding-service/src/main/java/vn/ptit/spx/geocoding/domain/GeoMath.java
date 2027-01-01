package vn.ptit.spx.geocoding.domain;

import vn.ptit.spx.geocoding.catalog.DistrictCatalog.District;

import java.util.Locale;

/** Tính toán địa lý dùng chung. */
public final class GeoMath {

    private GeoMath() {
    }

    /**
     * Kiểm tra phạm vi tọa độ quanh tâm quận (chiếu phẳng equirectangular) chỉ để loại kết quả
     * tìm địa chỉ Nominatim bị trùng tên ở tỉnh khác. KHÔNG dùng để tính khoảng cách giao hàng
     * (khoảng cách giao hàng do {@code RoutingService} tính qua OSRM đường bộ thực tế).
     */
    public static double districtBoundsOffsetKm(double lat1, double lng1, double lat2, double lng2) {
        double meanLatRad = Math.toRadians((lat1 + lat2) / 2.0);
        double dyKm = (lat2 - lat1) * 111.32;
        double dxKm = (lng2 - lng1) * 111.32 * Math.cos(meanLatRad);
        return Math.hypot(dxKm, dyKm);
    }

    /**
     * Tọa độ xấp xỉ: tâm quận lệch tối đa ~600 m theo giá trị băm FNV-1a của địa chỉ.
     * Cùng thuật toán với {@code approximateCoordinates} của Dispatch Service nên hai nơi cho cùng kết quả.
     */
    public static double[] approximate(District district, String address) {
        String key = (address == null ? "" : address.trim().toLowerCase(Locale.ROOT)) + "|" + district.name();
        int h = 0x811C9DC5; // 2166136261
        for (int i = 0; i < key.length(); i++) {
            h ^= key.charAt(i);
            h *= 16777619;
        }
        long u = h & 0xFFFFFFFFL;
        double dLat = (((u & 0xFFFF) / (double) 0xFFFF) - 0.5) * 0.011;
        double dLng = ((((u >>> 16) & 0xFFFF) / (double) 0xFFFF) - 0.5) * 0.011;
        return new double[]{round6(district.lat() + dLat), round6(district.lng() + dLng)};
    }

    public static double round6(double v) {
        return Math.round(v * 1_000_000d) / 1_000_000d;
    }
}
