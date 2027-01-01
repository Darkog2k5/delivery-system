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
import vn.ptit.spx.geocoding.provider.OsrmRoutingProvider;
import vn.ptit.spx.geocoding.provider.RoutingProvider;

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

    /** routing.provider=osrm (mặc định): tính khoảng cách & thời gian chạy đường bộ thực tế qua OSRM. */
    @Bean
    @ConditionalOnProperty(name = "routing.provider", havingValue = "osrm", matchIfMissing = true)
    public RoutingProvider osrmRoutingProvider(
            @Value("${routing.osrm.base-url:https://router.project-osrm.org}") String baseUrl,
            @Value("${geocoding.nominatim.user-agent:FDeli-Delivery-Demo/1.0 (student project)}") String userAgent,
            @Value("${routing.osrm.connect-timeout-ms:3000}") long connectTimeoutMs,
            @Value("${routing.osrm.read-timeout-ms:10000}") long readTimeoutMs
    ) {
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(connectTimeoutMs)).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        RestClient rest = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .defaultHeader(HttpHeaders.USER_AGENT, userAgent)
                .build();
        return new OsrmRoutingProvider(rest);
    }
}
