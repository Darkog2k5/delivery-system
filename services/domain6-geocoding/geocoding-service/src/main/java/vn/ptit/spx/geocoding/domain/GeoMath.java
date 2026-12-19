package vn.ptit.spx.geocoding.domain;

import vn.ptit.spx.geocoding.catalog.DistrictCatalog.District;

import java.util.Locale;

/** Tính toán địa lý dùng chung. */
public final class GeoMath {

    private GeoMath() {
    }

    public static double haversineKm(double lat1, double lng1, double lat2, double lng2) {
        double r = 6371;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double h = Math.pow(Math.sin(dLat / 2), 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.pow(Math.sin(dLng / 2), 2);
        return 2 * r * Math.atan2(Math.sqrt(h), Math.sqrt(1 - h));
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
