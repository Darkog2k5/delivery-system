package vn.ptit.spx.geocoding.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import vn.ptit.spx.geocoding.provider.GeocodingProvider;
import vn.ptit.spx.geocoding.provider.NominatimProvider;

import java.net.http.HttpClient;
import java.time.Duration;

@Configuration
public class GeocodingConfig {

    /** geocoding.provider=nominatim (mặc định). Khi = offline thì không có bean này -> chỉ dùng tọa độ xấp xỉ. */
    @Bean
    @ConditionalOnProperty(name = "geocoding.provider", havingValue = "nominatim", matchIfMissing = true)
    public GeocodingProvider nominatimProvider(
            @Value("${geocoding.nominatim.base-url}") String baseUrl,
            @Value("${geocoding.nominatim.user-agent}") String userAgent,
            @Value("${geocoding.nominatim.min-interval-ms:1100}") long minIntervalMs,
            @Value("${geocoding.nominatim.connect-timeout-ms:3000}") long connectTimeoutMs,
            @Value("${geocoding.nominatim.read-timeout-ms:6000}") long readTimeoutMs
    ) {
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(connectTimeoutMs)).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        RestClient rest = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .defaultHeader(HttpHeaders.USER_AGENT, userAgent)
                .build();
        return new NominatimProvider(rest, minIntervalMs);
    }
}
