package vn.ptit.spx.geocoding;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Domain 6 – Geocoding Service.
 * Dịch vụ dùng chung chuyển địa chỉ thành tọa độ: bọc dịch vụ bản đồ bên ngoài (OpenStreetMap Nominatim)
 * sau một hợp đồng REST riêng, có cache, giới hạn tần suất, circuit breaker và dự phòng tọa độ theo quận.
 */
@SpringBootApplication
public class GeocodingServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(GeocodingServiceApplication.class, args);
    }
}
