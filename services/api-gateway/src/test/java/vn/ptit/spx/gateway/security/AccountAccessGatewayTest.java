package vn.ptit.spx.gateway.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

/** UC03 (endpoint công khai), UC24 (khóa tài khoản, quyền Admin) tại API Gateway. */
class AccountAccessGatewayTest {

    private static final String SECRET = "SpxDeliverySystemSecretKeyForMicroservices2026PTITNhom24MustBeLongEnough256Bits";

    /** Giả lập User Service: danh sách tài khoản bị khóa + ghi nhận các lần xóa cache. */
    static class FakeChecker implements UserAccessChecker {
        final Set<String> locked = new HashSet<>();
        final List<String> evicted = new CopyOnWriteArrayList<>();
        @Override public Mono<Boolean> isAllowed(String userCode) { return Mono.just(!locked.contains(userCode)); }
        @Override public void evict(String userCode) { evicted.add(userCode); }
    }

    private final FakeChecker checker = new FakeChecker();
    private final JwtAuthenticationGatewayFilter filter =
            new JwtAuthenticationGatewayFilter(new JwtTokenValidator(SECRET), new ObjectMapper(), checker);

    private String token(String userCode, String role) {
        return Jwts.builder()
                .subject(userCode)
                .claim("userCode", userCode)
                .claim("role", role)
                .claim("fullName", "Kiểm Thử")
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60000))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)))
                .compact();
    }

    private boolean run(MockServerWebExchange exchange) {
        AtomicBoolean called = new AtomicBoolean(false);
        GatewayFilterChain chain = ex -> {
            called.set(true);
            return Mono.empty();
        };
        filter.filter(exchange, chain).block();
        return called.get();
    }

    @Test
    void forgotAndResetPasswordArePublic() {
        assertTrue(run(MockServerWebExchange.from(MockServerHttpRequest.post("/api/auth/forgot-password").build())));
        assertTrue(run(MockServerWebExchange.from(MockServerHttpRequest.post("/api/auth/reset-password").build())));
        assertTrue(run(MockServerWebExchange.from(MockServerHttpRequest.post("/api/auth/recover").build())));
    }

    @Test
    void lockedAccountTokenIsRejectedWith403() {
        checker.locked.add("SHOP_02");
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/orders/my")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token("SHOP_02", "ROLE_CUSTOMER")).build());
        assertFalse(run(exchange));
        assertEquals(HttpStatus.FORBIDDEN, exchange.getResponse().getStatusCode());

        MockServerWebExchange ok = MockServerWebExchange.from(MockServerHttpRequest.get("/api/orders/my")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token("SHOP_01", "ROLE_CUSTOMER")).build());
        assertTrue(run(ok));
    }

    @Test
    void onlyAdminCanChangeUserStatusAndCacheIsEvicted() {
        MockServerWebExchange shop = MockServerWebExchange.from(MockServerHttpRequest.patch("/api/users/SHOP_02/status")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token("SHOP_01", "ROLE_CUSTOMER")).build());
        assertFalse(run(shop));
        assertEquals(HttpStatus.FORBIDDEN, shop.getResponse().getStatusCode());

        MockServerWebExchange admin = MockServerWebExchange.from(MockServerHttpRequest.patch("/api/users/SHIP_1234/approval")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token("ADMIN_01", "ROLE_ADMIN")).build());
        assertTrue(run(admin));
        assertEquals(List.of("SHIP_1234"), checker.evicted);
    }

    @Test
    void anyLoggedInUserCanManageOwnProfile() {
        MockServerWebExchange shipper = MockServerWebExchange.from(MockServerHttpRequest.put("/api/users/me/password")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token("SHIPPER_01", "ROLE_SHIPPER")).build());
        assertTrue(run(shipper));
        MockServerWebExchange anonymous = MockServerWebExchange.from(MockServerHttpRequest.get("/api/users/me/addresses").build());
        assertFalse(run(anonymous));
        assertEquals(HttpStatus.UNAUTHORIZED, anonymous.getResponse().getStatusCode());
    }
}
