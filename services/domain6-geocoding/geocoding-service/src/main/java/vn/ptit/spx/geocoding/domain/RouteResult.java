package vn.ptit.spx.geocoding.domain;

import java.util.List;

/** Kết quả định tuyến đường bộ thực tế từ OSRM (khoảng cách, thời gian chạy xe, tọa độ đường đi). */
public record RouteResult(
        double distanceKm,
        double durationMinutes,
        List<Double> legDistancesKm,
        List<Double> legDurationsMinutes,
        List<LatLng> geometry,
        String provider,
        boolean cached
) {
    public RouteResult asCached() {
        return new RouteResult(distanceKm, durationMinutes, legDistancesKm, legDurationsMinutes, geometry, provider, true);
    }
}
