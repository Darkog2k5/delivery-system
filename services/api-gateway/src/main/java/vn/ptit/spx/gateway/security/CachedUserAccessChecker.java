package vn.ptit.spx.gateway.security;

import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.loadbalancer.reactive.ReactorLoadBalancerExchangeFilterFunction;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Hỏi User Service endpoint nội bộ GET /api/users/internal/{code}/access, cache kết quả vài giây
 * để không gọi chéo ở mọi request.
 *
 * <p>Khi chạy với Consul, USER_SERVICE_URL là {@code lb://user-service}: WebClient thường không hiểu
 * scheme {@code lb}, nên gắn bộ lọc cân bằng tải của Spring Cloud để tìm instance trong Service Registry.
 */
@Component
public class CachedUserAccessChecker implements UserAccessChecker {

    private static final Logger log = LoggerFactory.getLogger(CachedUserAccessChecker.class);

    private record Entry(boolean allowed, long expiresAt) {}

    private final WebClient webClient;
    private final long ttlMillis;
    private final Map<String, Entry> cache = new ConcurrentHashMap<>();

    public CachedUserAccessChecker(
            WebClient.Builder builder,
            ObjectProvider<ReactorLoadBalancerExchangeFilterFunction> loadBalancer,
            @Value("${USER_SERVICE_URL:http://localhost:8081}") String userServiceUrl,
            @Value("${gateway.access-check.ttl-seconds:15}") long ttlSeconds
    ) {
        WebClient.Builder client = builder.clone();
        String baseUrl = userServiceUrl;
        if (userServiceUrl.startsWith("lb://")) {
            ReactorLoadBalancerExchangeFilterFunction lb = loadBalancer.getIfAvailable();
            if (lb == null) {
                throw new IllegalStateException("USER_SERVICE_URL=" + userServiceUrl
                        + " cần Spring Cloud LoadBalancer (bật Consul discovery)");
            }
            client = client.filter(lb);
            baseUrl = "http://" + userServiceUrl.substring("lb://".length());
        }
        this.webClient = client.baseUrl(baseUrl).build();
        this.ttlMillis = ttlSeconds * 1000;
    }

    @Override
    public Mono<Boolean> isAllowed(String userCode) {
        if (userCode == null || userCode.isBlank()) {
            return Mono.just(true);
        }
        String key = userCode.toUpperCase();
        Entry cached = cache.get(key);
        long now = System.currentTimeMillis();
        if (cached != null && cached.expiresAt() > now) {
            return Mono.just(cached.allowed());
        }
        return webClient.get()
                .uri("/api/users/internal/{code}/access", userCode)
                .retrieve()
                .bodyToMono(JsonNode.class)
                .timeout(Duration.ofSeconds(2))
                .map(body -> {
                    JsonNode data = body.path("data");
                    boolean active = data.path("active").asBoolean(true);
                    String approval = data.path("approvalStatus").asText("APPROVED");
                    return active && "APPROVED".equalsIgnoreCase(approval);
                })
                .onErrorResume(WebClientResponseException.NotFound.class, ex -> Mono.just(false))
                .doOnNext(allowed -> cache.put(key, new Entry(allowed, System.currentTimeMillis() + ttlMillis)))
                .onErrorResume(ex -> {
                    log.warn("Không kiểm tra được trạng thái tài khoản {} ({}), cho qua (fail-open)", userCode, ex.toString());
                    return Mono.just(true);
                });
    }

    @Override
    public void evict(String userCode) {
        if (userCode != null) {
            cache.remove(userCode.toUpperCase());
        }
    }
}
