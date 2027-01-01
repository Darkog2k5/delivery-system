package vn.ptit.spx.geocoding.domain;

/** Ma trận khoảng cách và thời gian chạy đường bộ thực tế N x N từ OSRM Table API. */
public record DistanceMatrixResult(
        double[][] distancesKm,
        double[][] durationsMinutes,
        String provider,
        boolean cached
) {
    public DistanceMatrixResult asCached() {
        return new DistanceMatrixResult(distancesKm, durationsMinutes, provider, true);
    }
}
