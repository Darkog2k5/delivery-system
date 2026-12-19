package vn.ptit.spx.gateway.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** Phân quyền tại Gateway cho các UC mở rộng (UC07, UC12-15, UC22, UC27-33). */
class ExtendedRoutesGatewayTest {

    private static final String SECRET = "SpxDeliverySystemSecretKeyForMicroservices2026PTITNhom24MustBeLongEnough256Bits";
    private final JwtAuthenticationGatewayFilter filter =
            new JwtAuthenticationGatewayFilter(new JwtTokenValidator(SECRET), new ObjectMapper());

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

    /** @return HTTP status (200 nghĩa là được chuyển tiếp xuống service). */
    private int call(HttpMethod method, String path, String role, AtomicReference<ServerHttpRequest> forwarded) {
        MockServerHttpRequest.BaseBuilder<?> b = MockServerHttpRequest.method(method, path).header("X-User-Code", "SPOOFED");
        if (role != null) {
            b.header(HttpHeaders.AUTHORIZATION, "Bearer " + token(role.replace("ROLE_", "") + "_01", role));
        }
        MockServerWebExchange ex = MockServerWebExchange.from(b.build());
        GatewayFilterChain chain = e -> {
            if (forwarded != null) forwarded.set(e.getRequest());
            return Mono.empty();
        };
        filter.filter(ex, chain).block();
        HttpStatus st = (HttpStatus) ex.getResponse().getStatusCode();
        return st == null ? 200 : st.value();
    }

    private int call(HttpMethod method, String path, String role) {
        return call(method, path, role, null);
    }

    @Test
    void publicEndpoints_AreOpen_AndStripSpoofedIdentity() {
        AtomicReference<ServerHttpRequest> fwd = new AtomicReference<>();
        assertEquals(200, call(HttpMethod.GET, "/api/dispatch/public/orders/SPX1/shipper-location", null, fwd));
        assertNull(fwd.get().getHeaders().getFirst("X-User-Code"), "Header danh tính giả phải bị loại bỏ");
        assertEquals(200, call(HttpMethod.POST, "/api/orders/payments/sandbox/session", null));
        assertEquals(200, call(HttpMethod.POST, "/api/orders/payments/sandbox/pay", null));
        assertEquals(200, call(HttpMethod.POST, "/api/orders/payments/ipn", null));
        assertEquals(401, call(HttpMethod.GET, "/api/orders/payments/PAY123", null));
        assertEquals(401, call(HttpMethod.GET, "/api/notifications/my/unread-count", null));
    }

    @Test
    void adminOnlyEndpoints() {
        String[][] adminOnly = {
                {"GET", "/api/dispatch/cod/remittances"},
                {"PATCH", "/api/dispatch/cod/remittances/COD1/confirm"},
                {"GET", "/api/notifications/outbox"},
                {"POST", "/api/notifications/outbox/abc/retry"},
                {"GET", "/api/orders/complaints"},
                {"PATCH", "/api/orders/complaints/KN1/resolve"},
                {"PATCH", "/api/orders/complaints/KN1/review"},
                {"GET", "/api/orders/ratings/shippers"},
                {"GET", "/api/orders/ratings/shippers/SHIPPER_01"},
                {"GET", "/api/orders/reports/summary"},
                {"PUT", "/api/orders/fee-config"},
                {"GET", "/api/orders/fee-config/history"},
                {"POST", "/api/orders/settlements/run"},
                {"GET", "/api/orders/settlements/reconciliation"},
                {"POST", "/api/dispatch/hubs"},
                {"PATCH", "/api/dispatch/shippers/SHIPPER_01"}
        };
        for (String[] e : adminOnly) {
            HttpMethod m = HttpMethod.valueOf(e[0]);
            assertEquals(403, call(m, e[1], "ROLE_CUSTOMER"), "Shop không được gọi " + e[0] + " " + e[1]);
            assertEquals(403, call(m, e[1], "ROLE_SHIPPER"), "Shipper không được gọi " + e[0] + " " + e[1]);
            assertEquals(200, call(m, e[1], "ROLE_ADMIN"), "Admin được gọi " + e[0] + " " + e[1]);
        }
    }

    @Test
    void shopEndpoints_DeniedForShipper() {
        String[][] shopOnly = {
                {"POST", "/api/orders/SPX1/rating"},
                {"POST", "/api/orders/complaints"},
                {"GET", "/api/orders/complaints/my"},
                {"GET", "/api/orders/templates"},
                {"POST", "/api/orders/bulk"},
                {"POST", "/api/orders/SPX1/payments"},
                {"GET", "/api/orders/payments/PAY1"},
                {"GET", "/api/orders/cod/summary"},
                {"GET", "/api/orders/settlements/my"}
        };
        for (String[] e : shopOnly) {
            HttpMethod m = HttpMethod.valueOf(e[0]);
            assertEquals(200, call(m, e[1], "ROLE_CUSTOMER"), "Shop được gọi " + e[1]);
            assertEquals(403, call(m, e[1], "ROLE_SHIPPER"), "Shipper bị chặn " + e[1]);
        }
        assertEquals(200, call(HttpMethod.GET, "/api/orders/fee-config", "ROLE_CUSTOMER"));
    }

    @Test
    void shipperEndpoints_AndAuthenticatedNotifications() {
        assertEquals(200, call(HttpMethod.POST, "/api/dispatch/shipper/cod/remit", "ROLE_SHIPPER"));
        assertEquals(200, call(HttpMethod.GET, "/api/dispatch/shipper/route", "ROLE_SHIPPER"));
        assertEquals(200, call(HttpMethod.POST, "/api/dispatch/orders/SPX1/proof", "ROLE_SHIPPER"));
        assertEquals(403, call(HttpMethod.POST, "/api/dispatch/shipper/location", "ROLE_CUSTOMER"));
        // UC14: chỉ Shipper xem đánh giá của chính mình
        assertEquals(200, call(HttpMethod.GET, "/api/orders/ratings/me", "ROLE_SHIPPER"));
        assertEquals(403, call(HttpMethod.GET, "/api/orders/ratings/me", "ROLE_CUSTOMER"));
        assertEquals(403, call(HttpMethod.GET, "/api/orders/ratings/me", "ROLE_ADMIN"));
        assertEquals(200, call(HttpMethod.GET, "/api/dispatch/proofs/a.jpg", "ROLE_CUSTOMER"));
        for (String role : new String[]{"ROLE_CUSTOMER", "ROLE_SHIPPER", "ROLE_ADMIN"}) {
            assertEquals(200, call(HttpMethod.PATCH, "/api/notifications/my/read-all", role));
        }
    }

    @Test
    void geocodingService_requiresLogin_anyRole() {
        assertEquals(401, call(HttpMethod.GET, "/api/geo/geocode", null));
        for (String role : new String[]{"ROLE_CUSTOMER", "ROLE_SHIPPER", "ROLE_ADMIN"}) {
            assertEquals(200, call(HttpMethod.GET, "/api/geo/geocode", role));
            assertEquals(200, call(HttpMethod.POST, "/api/geo/geocode/batch", role));
        }
    }
}
