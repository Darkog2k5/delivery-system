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

import static org.junit.jupiter.api.Assertions.assertEquals;

class OsrmRoadDistanceClientTest {

    private HttpServer server;
    private int port;

    @BeforeEach
    void startMockGeoService() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        port = server.getAddress().getPort();
        server.createContext("/api/geo/geocode", exchange -> {
            String query = exchange.getRequestURI().getQuery();
            String body;
            if (query != null && query.contains("Man")) {
                body = "{\"status\":200,\"message\":\"Success\",\"data\":{\"lat\":10.847711,\"lng\":106.785673,\"accuracy\":\"EXACT\"}}";
            } else {
                body = "{\"status\":200,\"message\":\"Success\",\"data\":{\"lat\":10.841417,\"lng\":106.810075,\"accuracy\":\"EXACT\"}}";
            }
            sendJson(exchange, body);
        });
        server.createContext("/api/geo/route", exchange ->
                sendJson(exchange, "{\"status\":200,\"message\":\"Success\",\"data\":{\"distanceKm\":5.0,\"durationMinutes\":7.1,\"provider\":\"OSRM\"}}"));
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

    private static void sendJson(HttpExchange exchange, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json; charset=UTF-8");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
