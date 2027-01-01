package vn.ptit.spx.geocoding.web;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import vn.ptit.spx.geocoding.domain.DistanceMatrixResult;
import vn.ptit.spx.geocoding.domain.LatLng;
import vn.ptit.spx.geocoding.domain.RouteResult;
import vn.ptit.spx.geocoding.provider.OsrmRoutingProvider;
import vn.ptit.spx.geocoding.provider.RoutingProvider.RoutingUnavailableException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Adapter OSRM: kiểm tra phân tích route, ma trận đường bộ N x N và lỗi mạng (không gọi mạng thật). */
class OsrmRoutingProviderTest {

    @Test
    void parsesOsrmRouteAndGeometry_andConvertsGeoJsonToLatLng() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://osrm.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        String body = """
                {
                  "code": "Ok",
                  "routes": [{
                    "distance": 11780.9,
                    "duration": 777.6,
                    "legs": [{"distance": 11780.9, "duration": 777.6}],
                    "geometry": {
                      "type": "LineString",
                      "coordinates": [[106.7009, 10.7769], [106.73, 10.81], [106.7537, 10.8494]]
                    }
                  }]
                }
                """;

        server.expect(requestTo("https://osrm.test/route/v1/driving/106.700900,10.776900;106.753700,10.849400?overview=simplified&geometries=geojson"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));

        OsrmRoutingProvider provider = new OsrmRoutingProvider(builder.build());
        RouteResult res = provider.route(List.of(new LatLng(10.7769, 106.7009), new LatLng(10.8494, 106.7537)));

        assertEquals(11.78, res.distanceKm());
        assertEquals(13.0, res.durationMinutes());
        assertEquals(List.of(11.78), res.legDistancesKm());
        assertEquals(3, res.geometry().size());
        assertEquals(10.7769, res.geometry().get(0).lat());
        assertEquals(106.7009, res.geometry().get(0).lng());
        assertEquals("OSRM", res.provider());
        server.verify();
    }

    @Test
    void parsesAsymmetricOsrmTableMatrix_andMapsErrors() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://osrm.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        String tableBody = """
                {
                  "code": "Ok",
                  "distances": [[0, 11780.9], [11890.0, 0]],
                  "durations": [[0, 777.6], [810.0, 0]]
                }
                """;
        server.expect(requestTo("https://osrm.test/table/v1/driving/106.700900,10.776900;106.753700,10.849400?annotations=distance,duration"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(tableBody, MediaType.APPLICATION_JSON));
        server.expect(requestTo(org.hamcrest.Matchers.startsWith("https://osrm.test/table/v1/driving/")))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        OsrmRoutingProvider provider = new OsrmRoutingProvider(builder.build());
        List<LatLng> pts = List.of(new LatLng(10.7769, 106.7009), new LatLng(10.8494, 106.7537));
        DistanceMatrixResult m = provider.matrix(pts);

        assertEquals(11.78, m.distancesKm()[0][1]);
        assertEquals(11.89, m.distancesKm()[1][0]);
        assertEquals(13.0, m.durationsMinutes()[0][1]);
        assertEquals(13.5, m.durationsMinutes()[1][0]);
        assertThrows(RoutingUnavailableException.class, () -> provider.matrix(pts));
        server.verify();
    }
}
