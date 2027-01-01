package vn.ptit.spx.orderservice.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * Ma trận khoảng cách đường bộ thực tế (km) giữa 28 khu vực toàn quốc,
 * được trích xuất trực tiếp từ OSRM Table API (OpenStreetMap road network).
 * Thay thế hoàn toàn công thức đường chim bay (Haversine).
 */
public final class OsrmRoadDistanceMatrix {

    private static final String RESOURCE_PATH = "/osrm_road_matrix.json";
    private static final Map<String, Integer> DISTRICT_INDEX = new HashMap<>();
    private static final double[][] DISTANCES_KM;
    private static final double[][] DURATIONS_MIN;

    static {
        try (InputStream is = OsrmRoadDistanceMatrix.class.getResourceAsStream(RESOURCE_PATH)) {
            if (is == null) {
                throw new IllegalStateException("Không tìm thấy tệp dữ liệu đường bộ OSRM: " + RESOURCE_PATH);
            }
            ObjectMapper mapper = new ObjectMapper();
            JsonNode root = mapper.readTree(is);
            JsonNode districts = root.path("districts");
            int n = districts.size();
            for (int i = 0; i < n; i++) {
                DISTRICT_INDEX.put(districts.get(i).asText().trim().toLowerCase(), i);
            }
            DISTANCES_KM = new double[n][n];
            DURATIONS_MIN = new double[n][n];
            JsonNode distRows = root.path("distancesKm");
            JsonNode durRows = root.path("durationsMin");
            for (int i = 0; i < n; i++) {
                for (int j = 0; j < n; j++) {
                    DISTANCES_KM[i][j] = distRows.get(i).get(j).asDouble();
                    DURATIONS_MIN[i][j] = durRows.get(i).get(j).asDouble();
                }
            }
        } catch (IOException e) {
            throw new ExceptionInInitializerError("Không thể nạp ma trận khoảng cách đường bộ OSRM: " + e.getMessage());
        }
    }

    private OsrmRoadDistanceMatrix() {}

    /** Lấy chiều ngắn hơn để cước đi và về bằng nhau, không phụ thuộc điểm đại diện nằm bên nào của đường một chiều. */
    public static double distanceKm(String originDistrict, String destDistrict) {
        Integer i = DISTRICT_INDEX.get(originDistrict.trim().toLowerCase());
        Integer j = DISTRICT_INDEX.get(destDistrict.trim().toLowerCase());
        if (i == null || j == null) {
            throw new IllegalArgumentException(
                    "Không có dữ liệu khoảng cách đường bộ OSRM cho tuyến: " + originDistrict + " -> " + destDistrict);
        }
        return Math.min(DISTANCES_KM[i][j], DISTANCES_KM[j][i]);
    }

    public static double durationMinutes(String originDistrict, String destDistrict) {
        Integer i = DISTRICT_INDEX.get(originDistrict.trim().toLowerCase());
        Integer j = DISTRICT_INDEX.get(destDistrict.trim().toLowerCase());
        if (i == null || j == null) {
            throw new IllegalArgumentException(
                    "Không có dữ liệu thời gian chạy xe OSRM cho tuyến: " + originDistrict + " -> " + destDistrict);
        }
        return DURATIONS_MIN[i][j];
    }
}
