package vn.ptit.spx.orderservice.service;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import vn.ptit.spx.orderservice.domain.LocationCatalog;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OsrmRoadDistanceClientTest {

    private HttpServer server;
    private int port;
    private final AtomicInteger matrixCalls = new AtomicInteger();

    @BeforeEach
    void startMockGeoService() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        port = server.getAddress().getPort();
        server.createContext("/api/geo/geocode", exchange -> {
            String query = exchange.getRequestURI().getQuery();
            String body;
            if (query != null && query.contains("Ngân")) {
                body = "{\"status\":200,\"data\":{\"lat\":10.850616,\"lng\":106.765382,\"accuracy\":\"EXACT\",\"otherDistrict\":\"TP. Thủ Đức\"}}";
            } else if (query != null && query.contains("Abc")) {
                body = "{\"status\":200,\"data\":{\"lat\":10.85,\"lng\":106.75,\"accuracy\":\"APPROXIMATE\",\"otherDistrict\":null}}";
            } else if (query != null && query.contains("Man")) {
                body = "{\"status\":200,\"message\":\"Success\",\"data\":{\"lat\":10.847711,\"lng\":106.785673,\"accuracy\":\"EXACT\"}}";
            } else {
                body = "{\"status\":200,\"message\":\"Success\",\"data\":{\"lat\":10.841417,\"lng\":106.810075,\"accuracy\":\"EXACT\"}}";
            }
            sendJson(exchange, body);
        });
        // Hai chiều khác nhau: chiều đi vòng 9 km, chiều về 5 km
        server.createContext("/api/geo/matrix", exchange -> {
            matrixCalls.incrementAndGet();
            sendJson(exchange, "{\"status\":200,\"data\":{\"distancesKm\":[[0,9.0],[5.0,0]],\"durationsMinutes\":[[0,12],[7,0]],\"provider\":\"OSRM\"}}");
        });
        server.start();
    }

    @AfterEach
    void stopMockGeoService() {
        if (server != null) server.stop(0);
    }

    @Test
    void sameDistrictWithDifferentStreetAddresses_usesGeocodingAndOsrmInsteadOfZero() {
        OsrmRoadDistanceClient client = new OsrmRoadDistanceClient(
                "http://127.0.0.1:" + port + "/api/geo/route",
                "http://127.0.0.1:" + port + "/api/geo/geocode"
        );
        LocationCatalog.DistrictLocation td = LocationCatalog.resolveOrThrow("TP. Thủ Đức", "senderDistrict");
        double km = client.roadDistanceKm(
                td, "97 Man Thiện, Tăng Nhơn Phú, Hồ Chí Minh 70000, Việt Nam",
                td, "Lô E2a, 7 Đ. D1, Tăng Nhơn Phú, Hồ Chí Minh 700000, Việt Nam"
        );
        assertEquals(5.0, km);
    }

    @Test
    void sameDistrictWithIdenticalAddresses_returnsZero() {
        OsrmRoadDistanceClient client = new OsrmRoadDistanceClient(
                "http://127.0.0.1:" + port + "/api/geo/route",
                "http://127.0.0.1:" + port + "/api/geo/geocode"
        );
        LocationCatalog.DistrictLocation td = LocationCatalog.resolveOrThrow("TP. Thủ Đức", "senderDistrict");
        assertEquals(0.0, client.roadDistanceKm(td, "97 Man Thiện", td, "  97 man thiện "));
    }

    @Test
    void addressInAnotherDistrict_isWarned_andNotUsedForTheDistance() {
        OsrmRoadDistanceClient client = new OsrmRoadDistanceClient("http://127.0.0.1:" + port + "/api/geo/route");
        var q1 = LocationCatalog.resolveOrThrow("Quận 1", "senderDistrict");
        var q7 = LocationCatalog.resolveOrThrow("Quận 7", "receiverDistrict");
        var road = client.measure(q1, "120 Lê Lợi", q7, "180 Võ Văn Ngân");
        assertEquals(1, road.warnings().size());
        assertTrue(road.warnings().get(0).contains("người nhận \"180 Võ Văn Ngân\" có vẻ thuộc TP. Thủ Đức, không phải Quận 7"));
        // Tính lại vẫn phải cảnh báo, không bị cache nuốt mất
        assertEquals(1, client.measure(q1, "120 Lê Lợi", q7, "180 Võ Văn Ngân").warnings().size());
        assertEquals(1, matrixCalls.get(), "chỉ đo giữa hai khu vực đã chọn");
    }

    @Test
    void sameDistrictWithUnknownAddress_usesDefaultInsteadOfZero() {
        OsrmRoadDistanceClient client = new OsrmRoadDistanceClient("http://127.0.0.1:" + port + "/api/geo/route");
        var td = LocationCatalog.resolveOrThrow("TP. Thủ Đức", "senderDistrict");
        var road = client.measure(td, "97 Man Thiện", td, "9 Hẻm Abc");
        assertEquals(LocationCatalog.SAME_DISTRICT_DEFAULT_KM, road.km());
        assertTrue(road.warnings().get(0).contains("tạm tính 3 km"));
        assertEquals(0, matrixCalls.get());
    }

    @Test
    void geoServiceDown_fallsBackToTheStaticTable_sameBothWays() {
        OsrmRoadDistanceClient client = new OsrmRoadDistanceClient("http://127.0.0.1:1/api/geo/route");
        var q1 = LocationCatalog.resolveOrThrow("Quận 1", "senderDistrict");
        var q7 = LocationCatalog.resolveOrThrow("Quận 7", "receiverDistrict");
        double km = client.roadDistanceKm(q7, q1);
        assertEquals(km, client.roadDistanceKm(q1, q7));
        assertTrue(km < 8, "không lấy chiều vòng qua cầu Phú Mỹ: " + km);
    }

    private static void sendJson(HttpExchange exchange, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json; charset=UTF-8");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
