package vn.ptit.spx.geocoding.provider;

import java.util.List;

/**
 * Cổng tới dịch vụ bản đồ bên ngoài. Đổi nhà cung cấp (Nominatim, Google, Goong...) chỉ cần thêm
 * một cài đặt mới; các dịch vụ khác của FDeli không bị ảnh hưởng.
 */
public interface GeocodingProvider {

    String name();

    /**
     * @return các điểm khớp (tối đa vài kết quả, khớp nhất trước), rỗng nếu bản đồ không tìm thấy
     * @throws ProviderUnavailableException khi không kết nối được / dịch vụ bản đồ lỗi
     */
    List<Hit> search(String query);

    record Hit(double lat, double lng, String displayName) {}

    class ProviderUnavailableException extends RuntimeException {
        public ProviderUnavailableException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
