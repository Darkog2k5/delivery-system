package vn.ptit.spx.partner.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

/**
 * HTTP client tới API Gateway.
 * <ul>
 *   <li>Có Consul ({@code spring.cloud.consul.discovery.enabled=true}): builder được đánh dấu {@code @LoadBalanced},
 *       URL {@code http://api-gateway} được phân giải qua Service Registry (client-side discovery + load balancing).</li>
 *   <li>Không có Consul: dùng builder mặc định của Spring Boot với URL tĩnh (vd. http://localhost:8080).</li>
 * </ul>
 */
@Configuration
public class HttpClientConfig {

    @Bean
    @LoadBalanced
    @ConditionalOnProperty(name = "spring.cloud.consul.discovery.enabled", havingValue = "true")
    public RestClient.Builder loadBalancedRestClientBuilder() {
        return RestClient.builder();
    }

    @Bean
    public RestClient fdeliRestClient(RestClient.Builder builder,
                                      @Value("${partner.gateway-url}") String gatewayUrl,
                                      @Value("${partner.connect-timeout-ms:2000}") int connectTimeoutMs,
                                      @Value("${partner.read-timeout-ms:10000}") int readTimeoutMs) {
        // java.net.http.HttpClient: đọc được body của phản hồi 401/4xx (HttpURLConnection ném HttpRetryException)
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(connectTimeoutMs)).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(readTimeoutMs);
        return builder.baseUrl(gatewayUrl).requestFactory(factory).build();
    }
}
