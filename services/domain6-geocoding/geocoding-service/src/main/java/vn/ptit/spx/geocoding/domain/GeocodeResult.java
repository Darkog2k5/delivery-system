package vn.ptit.spx.geocoding.domain;

/**
 * Kết quả tra tọa độ.
 *
 * @param accuracy       EXACT = tìm thấy địa chỉ trên bản đồ; APPROXIMATE = tọa độ xấp xỉ trong quận
 * @param provider       NOMINATIM hoặc DISTRICT_CATALOG
 * @param matchedAddress địa chỉ đầy đủ mà bản đồ khớp được (chỉ khi EXACT)
 * @param fallbackReason lý do dùng tọa độ xấp xỉ: NOT_FOUND, OUT_OF_AREA, PROVIDER_UNAVAILABLE,
 *                       CIRCUIT_OPEN, PROVIDER_DISABLED, EMPTY_ADDRESS (null khi EXACT)
 * @param otherDistrict  khu vực thật của địa chỉ khi nó KHÔNG thuộc khu vực đã chọn (null = khớp hoặc không rõ)
 * @param cached         true nếu lấy từ cache, không gọi dịch vụ bản đồ
 */
public record GeocodeResult(
        String address,
        String district,
        double lat,
        double lng,
        Accuracy accuracy,
        String provider,
        String matchedAddress,
        String fallbackReason,
        String otherDistrict,
        boolean cached
) {
    public enum Accuracy { EXACT, APPROXIMATE }

    public GeocodeResult asCached() {
        return new GeocodeResult(address, district, lat, lng, accuracy, provider, matchedAddress, fallbackReason, otherDistrict, true);
    }
}
