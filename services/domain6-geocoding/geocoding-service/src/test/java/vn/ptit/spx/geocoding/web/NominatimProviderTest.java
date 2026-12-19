package vn.ptit.spx.geocoding.web;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import vn.ptit.spx.geocoding.provider.GeocodingProvider.ProviderUnavailableException;
import vn.ptit.spx.geocoding.provider.NominatimProvider;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

/** Adapter Nominatim: tham số truy vấn, User-Agent, phân tích kết quả và lỗi (không gọi mạng thật). */
class NominatimProviderTest {

    @Test
    void parsesFirstHit_sendsUserAgent_and_mapsErrors() {
        RestClient.Builder builder = RestClient.builder()
                .baseUrl("https://nominatim.test")
                .defaultHeader("User-Agent", "FDeli-Test/1.0");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        server.expect(requestTo(org.hamcrest.Matchers.startsWith("https://nominatim.test/search?q=")))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("User-Agent", "FDeli-Test/1.0"))
                .andExpect(queryParam("countrycodes", "vn"))
                .andExpect(queryParam("format", "jsonv2"))
                .andExpect(queryParam("limit", "5"))
                .andRespond(withSuccess("[{\"lat\":\"10.8506\",\"lon\":\"106.7720\",\"display_name\":\"Võ Văn Ngân\"},"
                        + "{\"lat\":\"10.85\",\"lon\":\"106.76\",\"display_name\":\"Võ Văn Ngân 2\"}]",
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo(org.hamcrest.Matchers.startsWith("https://nominatim.test/search")))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
        server.expect(requestTo(org.hamcrest.Matchers.startsWith("https://nominatim.test/search")))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        NominatimProvider p = new NominatimProvider(builder.build(), 0);
        var hits = p.search("88 Võ Văn Ngân, TP. Thủ Đức, Hồ Chí Minh, Việt Nam");
        assertEquals(2, hits.size());
        var hit = hits.get(0);
        assertEquals(10.8506, hit.lat());
        assertEquals(106.7720, hit.lng());
        assertTrue(p.search("không có").isEmpty());
        assertThrows(ProviderUnavailableException.class, () -> p.search("lỗi"));
        server.verify();
    }
}
