package vn.ptit.spx.gateway.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** Tra cứu công khai: đăng nhập tùy chọn + giới hạn tần suất chống dò mã vận đơn. */
class PublicTrackingGatewayTest {

    private static final String SECRET = "SpxDeliverySystemSecretKeyForMicroservices2026PTITNhom24MustBeLongEnough256Bits";

    private String token(String userCode, String role) {
        return Jwts.builder()
                .subject(userCode)
                .claim("userCode", userCode)
                .claim("role", role)
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60000))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)))
                .compact();
    }

    private JwtAuthenticationGatewayFilter filter(PublicRateLimiter limiter) {
        return new JwtAuthenticationGatewayFilter(new JwtTokenValidator(SECRET), new ObjectMapper(),
                UserAccessChecker.ALLOW_ALL, limiter);
    }

    private MockServerWebExchange run(JwtAuthenticationGatewayFilter f, String path, String ip, String bearer,
                                      AtomicReference<ServerHttpRequest> fwd) {
        MockServerHttpRequest.BaseBuilder<?> b = MockServerHttpRequest.get(path)
                .remoteAddress(new InetSocketAddress(ip, 40000))
                .header("X-User-Code", "SPOOFED")
                .header("X-User-Role", "ROLE_ADMIN");
        if (bearer != null) b.header(HttpHeaders.AUTHORIZATION, "Bearer " + bearer);
        MockServerWebExchange ex = MockServerWebExchange.from(b.build());
        GatewayFilterChain chain = e -> {
            if (fwd != null) fwd.set(e.getRequest());
            return Mono.empty();
        };
        f.filter(ex, chain).block();
        return ex;
    }

    private int status(MockServerWebExchange ex) {
        HttpStatus st = (HttpStatus) ex.getResponse().getStatusCode();
        return st == null ? 200 : st.value();
    }

    @Test
    void anonymousLookup_IsForwardedWithoutAnyIdentity_EvenIfSpoofed() {
        AtomicReference<ServerHttpRequest> fwd = new AtomicReference<>();
        MockServerWebExchange ex = run(filter(new PublicRateLimiter(0)), "/api/tracking/SPX1", "10.0.0.1", null, fwd);
        assertEquals(200, status(ex));
        assertNull(fwd.get().getHeaders().getFirst("X-User-Code"));
        assertNull(fwd.get().getHeaders().getFirst("X-User-Role"));
    }

    @Test
    void loggedInLookup_ForwardsRealIdentityFromToken() {
        AtomicReference<ServerHttpRequest> fwd = new AtomicReference<>();
        MockServerWebExchange ex = run(filter(new PublicRateLimiter(0)), "/api/tracking/SPX1", "10.0.0.1",
                token("SHOP_01", "ROLE_CUSTOMER"), fwd);
        assertEquals(200, status(ex));
        assertEquals("SHOP_01", fwd.get().getHeaders().getFirst("X-User-Code"));
        assertEquals("ROLE_CUSTOMER", fwd.get().getHeaders().getFirst("X-User-Role"));
    }

    @Test
    void invalidToken_FallsBackToAnonymous() {
        AtomicReference<ServerHttpRequest> fwd = new AtomicReference<>();
        MockServerWebExchange ex = run(filter(new PublicRateLimiter(0)), "/api/tracking/SPX1", "10.0.0.1", "not-a-jwt", fwd);
        assertEquals(200, status(ex));
        assertNull(fwd.get().getHeaders().getFirst("X-User-Code"));
    }

    @Test
    void anonymousLookups_AreRateLimitedPerIp_LoggedInAreNot() {
        AtomicLong now = new AtomicLong(1_000_000);
        JwtAuthenticationGatewayFilter f = filter(new PublicRateLimiter(3, now::get));
        for (int i = 0; i < 3; i++) {
            assertEquals(200, status(run(f, "/api/tracking/SPX" + i, "10.0.0.1", null, null)));
        }
        MockServerWebExchange blocked = run(f, "/api/tracking/SPX9", "10.0.0.1", null, null);
        assertEquals(429, status(blocked));
        assertNotNull(blocked.getResponse().getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
        // vị trí tài xế công khai dùng chung hạn mức
        assertEquals(429, status(run(f, "/api/dispatch/public/orders/SPX1/shipper-location", "10.0.0.1", null, null)));
        // IP khác không bị ảnh hưởng
        assertEquals(200, status(run(f, "/api/tracking/SPX9", "10.0.0.2", null, null)));
        // người đã đăng nhập không bị giới hạn
        assertEquals(200, status(run(f, "/api/tracking/SPX9", "10.0.0.1", token("SHOP_01", "ROLE_CUSTOMER"), null)));
        // sang cửa sổ mới thì được tra cứu lại
        now.addAndGet(60_000);
        assertEquals(200, status(run(f, "/api/tracking/SPX9", "10.0.0.1", null, null)));
    }

    @Test
    void otherPublicEndpoints_AreNotRateLimited() {
        JwtAuthenticationGatewayFilter f = filter(new PublicRateLimiter(1, () -> 0L));
        for (int i = 0; i < 5; i++) {
            MockServerWebExchange ex = MockServerWebExchange.from(MockServerHttpRequest.get("/api/orders/locations")
                    .remoteAddress(new InetSocketAddress("10.0.0.3", 1)).build());
            f.filter(ex, e -> Mono.empty()).block();
            assertNull(ex.getResponse().getStatusCode());
        }
    }
}
