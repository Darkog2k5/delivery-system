package vn.ptit.spx.geocoding.provider;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import vn.ptit.spx.geocoding.domain.DistanceMatrixResult;
import vn.ptit.spx.geocoding.domain.LatLng;
import vn.ptit.spx.geocoding.domain.RouteResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * Adapter gọi OSRM (Open Source Routing Machine) trên dữ liệu mạng lưới đường bộ OpenStreetMap.
 * Trả về khoảng cách đường bộ thực tế (tính cầu, sông, đường một chiều), thời gian chạy xe và polyline bám phố.
 */
public class OsrmRoutingProvider implements RoutingProvider {

    private final RestClient rest;

    public OsrmRoutingProvider(RestClient rest) {
        this.rest = rest;
    }

    @Override
    public String name() {
        return "OSRM";
    }

    @Override
    public RouteResult route(List<LatLng> waypoints) {
        if (waypoints == null || waypoints.size() < 2) {
            throw new IllegalArgumentException("Cần ít nhất 2 điểm để định tuyến đường bộ");
        }
        String coords = formatCoords(waypoints);
        try {
            JsonNode res = rest.get()
                    .uri("/route/v1/driving/" + coords + "?overview=simplified&geometries=geojson")
                    .header(HttpHeaders.ACCEPT, "application/json")
                    .retrieve()
                    .body(JsonNode.class);

            if (res == null || !"Ok".equalsIgnoreCase(res.path("code").asText())) {
                String code = res == null ? "EMPTY" : res.path("code").asText("UNKNOWN");
                throw new RoutingUnavailableException("OSRM không tìm được tuyến đường bộ: " + code);
            }
            JsonNode routes = res.path("routes");
            if (!routes.isArray() || routes.isEmpty()) {
                throw new RoutingUnavailableException("OSRM không trả về tuyến đường hợp lệ");
            }
            JsonNode best = routes.get(0);
            double distanceKm = round2(best.path("distance").asDouble() / 1000.0);
            double durationMinutes = round1(best.path("duration").asDouble() / 60.0);

            List<Double> legDistances = new ArrayList<>();
            List<Double> legDurations = new ArrayList<>();
            JsonNode legs = best.path("legs");
            if (legs.isArray()) {
                for (JsonNode leg : legs) {
                    legDistances.add(round2(leg.path("distance").asDouble() / 1000.0));
                    legDurations.add(round1(leg.path("duration").asDouble() / 60.0));
                }
            }

            List<LatLng> geometry = new ArrayList<>();
            JsonNode geomCoords = best.path("geometry").path("coordinates");
            if (geomCoords.isArray()) {
                for (JsonNode pt : geomCoords) {
                    if (pt.isArray() && pt.size() >= 2) {
                        // GeoJSON theo thứ tự [lng, lat]
                        geometry.add(new LatLng(round6(pt.get(1).asDouble()), round6(pt.get(0).asDouble())));
                    }
                }
            }

            return new RouteResult(distanceKm, durationMinutes, legDistances, legDurations, geometry, name(), false);
        } catch (RestClientException e) {
            throw new RoutingUnavailableException("Không thể kết nối OSRM Route API: " + e.getMessage(), e);
        }
    }

    @Override
    public DistanceMatrixResult matrix(List<LatLng> points) {
        if (points == null || points.size() < 2) {
            throw new IllegalArgumentException("Cần ít nhất 2 điểm để tính ma trận khoảng cách đường bộ");
        }
        String coords = formatCoords(points);
        try {
            JsonNode res = rest.get()
                    .uri("/table/v1/driving/" + coords + "?annotations=distance,duration")
                    .header(HttpHeaders.ACCEPT, "application/json")
                    .retrieve()
                    .body(JsonNode.class);

            if (res == null || !"Ok".equalsIgnoreCase(res.path("code").asText())) {
                String code = res == null ? "EMPTY" : res.path("code").asText("UNKNOWN");
                throw new RoutingUnavailableException("OSRM không tính được ma trận đường bộ: " + code);
            }
            JsonNode distances = res.path("distances");
            JsonNode durations = res.path("durations");
            int n = points.size();
            if (!distances.isArray() || distances.size() != n || !durations.isArray() || durations.size() != n) {
                throw new RoutingUnavailableException("Ma trận OSRM trả về không đủ kích thước");
            }

            double[][] distKm = new double[n][n];
            double[][] durMin = new double[n][n];
            for (int i = 0; i < n; i++) {
                JsonNode dRow = distances.get(i);
                JsonNode tRow = durations.get(i);
                for (int j = 0; j < n; j++) {
                    JsonNode dVal = dRow.get(j);
                    JsonNode tVal = tRow.get(j);
                    if (dVal == null || dVal.isNull() || tVal == null || tVal.isNull()) {
                        throw new RoutingUnavailableException("Không tồn tại đường bộ nối giữa điểm " + i + " và " + j);
                    }
                    distKm[i][j] = round2(dVal.asDouble() / 1000.0);
                    durMin[i][j] = round1(tVal.asDouble() / 60.0);
                }
            }
            return new DistanceMatrixResult(distKm, durMin, name(), false);
        } catch (RestClientException e) {
            throw new RoutingUnavailableException("Không thể kết nối OSRM Table API: " + e.getMessage(), e);
        }
    }

    private static String formatCoords(List<LatLng> points) {
        return points.stream()
                .map(p -> String.format(Locale.US, "%.6f,%.6f", p.lng(), p.lat()))
                .collect(Collectors.joining(";"));
    }

    private static double round1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private static double round6(double v) {
        return Math.round(v * 1_000_000.0) / 1_000_000.0;
    }
}
