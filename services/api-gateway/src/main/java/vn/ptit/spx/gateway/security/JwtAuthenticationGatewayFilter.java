package vn.ptit.spx.gateway.security;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Centralized JWT verification and Role-Based Access Control (RBAC) filter
 * enforced at the single API Gateway entry point (Port 8080).
 */
@Component
public class JwtAuthenticationGatewayFilter implements GlobalFilter, Ordered {

    private static final Set<String> ADMIN_ROLE = Set.of("ROLE_ADMIN");
    private static final Set<String> SHIPPER_ROLE = Set.of("ROLE_SHIPPER");
    private static final Set<String> SHIPPER_OR_ADMIN = Set.of("ROLE_SHIPPER", "ROLE_ADMIN");
    private static final Set<String> CUSTOMER_OR_ADMIN = Set.of("ROLE_CUSTOMER", "ROLE_ADMIN");

    private static final Pattern USER_STATUS_PATH = Pattern.compile("^/api/users/([^/]+)/(status|approval)$");
    private static final Pattern ORDER_RATING_PATH = Pattern.compile("^/api/orders/[^/]+/rating$");
    private static final Pattern ORDER_PAYMENT_PATH = Pattern.compile("^/api/orders/[^/]+/payments$");
    private static final Pattern COMPLAINT_ADMIN_ACTION = Pattern.compile("^/api/orders/complaints/[^/]+/(review|resolve)$");
    private static final List<String> SPOOFABLE_HEADERS = List.of(
            "X-User-Id", "X-User-Code", "X-User-Role", "X-User-Phone", "X-User-Name", "X-User-Hub");

    private final JwtTokenValidator jwtTokenValidator;
    private final ObjectMapper objectMapper;
    private final UserAccessChecker userAccessChecker;
    private final PublicRateLimiter publicRateLimiter;

    public JwtAuthenticationGatewayFilter(JwtTokenValidator jwtTokenValidator, ObjectMapper objectMapper) {
        this(jwtTokenValidator, objectMapper, UserAccessChecker.ALLOW_ALL, new PublicRateLimiter(0));
    }

    public JwtAuthenticationGatewayFilter(JwtTokenValidator jwtTokenValidator, ObjectMapper objectMapper,
                                          UserAccessChecker userAccessChecker) {
        this(jwtTokenValidator, objectMapper, userAccessChecker, new PublicRateLimiter(0));
    }

    @Autowired
    public JwtAuthenticationGatewayFilter(JwtTokenValidator jwtTokenValidator, ObjectMapper objectMapper,
                                          UserAccessChecker userAccessChecker, PublicRateLimiter publicRateLimiter) {
        this.jwtTokenValidator = jwtTokenValidator;
        this.objectMapper = objectMapper;
        this.userAccessChecker = userAccessChecker;
        this.publicRateLimiter = publicRateLimiter;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        HttpMethod method = request.getMethod();
        String path = request.getURI().getPath();

        if (HttpMethod.OPTIONS.equals(method)) {
            return chain.filter(exchange);
        }

        if (path.contains("/internal/")) {
            return writeJsonError(exchange, HttpStatus.FORBIDDEN,
                    "Không thể truy cập endpoint nội bộ từ bên ngoài",
                    "ERR_INTERNAL_ROUTE_FORBIDDEN");
        }

        if (isPublicEndpoint(method, path)) {
            // Không cho client tự gắn danh tính giả vào các endpoint công khai
            ServerHttpRequest stripped = request.mutate()
                    .headers(headers -> SPOOFABLE_HEADERS.forEach(headers::remove))
                    .build();
            ServerWebExchange anonymous = exchange.mutate().request(stripped).build();

            // Tra cứu vận đơn: đăng nhập là tùy chọn – có token hợp lệ thì gắn danh tính để
            // Tracking trả bản đầy đủ cho chủ đơn / tài xế được gán / Admin (và không bị giới hạn tần suất).
            if (isTrackingLookup(method, path)) {
                Claims claims = optionalClaims(request);
                if (claims != null) {
                    ServerWebExchange identified = withIdentity(exchange, claims);
                    String code = identified.getRequest().getHeaders().getFirst("X-User-Code");
                    return userAccessChecker.isAllowed(code).flatMap(allowed -> allowed
                            ? chain.filter(identified)
                            : limitThen(anonymous, chain));
                }
            }
            if (isRateLimitedPublic(method, path)) {
                return limitThen(anonymous, chain);
            }
            return chain.filter(anonymous);
        }

        String authHeader = request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            return writeJsonError(exchange, HttpStatus.UNAUTHORIZED,
                    "Thiếu hoặc sai định dạng JWT Token xác thực",
                    "ERR_UNAUTHORIZED");
        }

        String token = authHeader.substring(7).trim();
        Claims claims;
        try {
            claims = jwtTokenValidator.parseAndValidate(token);
        } catch (JwtException | IllegalArgumentException ex) {
            return writeJsonError(exchange, HttpStatus.UNAUTHORIZED,
                    "JWT Token không hợp lệ hoặc đã hết hạn",
                    "ERR_INVALID_TOKEN");
        }

        String role = stringClaim(claims, "role");
        Set<String> allowedRoles = resolveAllowedRoles(method, path);
        if (allowedRoles != null && !allowedRoles.contains(role)) {
            return writeJsonError(exchange, HttpStatus.FORBIDDEN,
                    "Tài khoản không đủ thẩm quyền truy cập tài nguyên này",
                    "ERR_FORBIDDEN",
                    Map.of("currentRole", role, "requiredRoles", allowedRoles));
        }

        String userId = claims.get("userId") != null ? String.valueOf(claims.get("userId")) : "";
        String userCode = stringClaim(claims, "userCode");
        if (userCode.isEmpty() && claims.getSubject() != null) {
            userCode = claims.getSubject();
        }
        String phone = stringClaim(claims, "phone");
        String fullName = stringClaim(claims, "fullName");
        String hubCode = stringClaim(claims, "hubCode");

        // UC24: Admin vừa khóa/duyệt tài khoản → xóa cache sau khi xử lý xong để hiệu lực ngay
        Matcher statusMatcher = USER_STATUS_PATH.matcher(path);
        String statusTarget = statusMatcher.matches() ? statusMatcher.group(1) : null;

        String finalUserCode = userCode;
        ServerHttpRequest mutatedRequest = request.mutate()
                .headers(headers -> {
                    headers.remove("X-User-Id");
                    headers.remove("X-User-Code");
                    headers.remove("X-User-Role");
                    headers.remove("X-User-Phone");
                    headers.remove("X-User-Name");
                    headers.remove("X-User-Hub");
                    headers.add("X-User-Id", userId);
                    headers.add("X-User-Code", finalUserCode);
                    headers.add("X-User-Role", role);
                    headers.add("X-User-Phone", phone);
                    headers.add("X-User-Name", URLEncoder.encode(fullName, StandardCharsets.UTF_8));
                    headers.add("X-User-Hub", hubCode);
                })
                .build();

        ServerWebExchange mutatedExchange = exchange.mutate().request(mutatedRequest).build();
        return userAccessChecker.isAllowed(finalUserCode).flatMap(allowed -> allowed
                ? chain.filter(mutatedExchange).doFinally(signal -> {
                    if (statusTarget != null) {
                        userAccessChecker.evict(statusTarget);
                    }
                })
                :writeJsonError(exchange, HttpStatus.FORBIDDEN,
                        "Tài khoản đã bị khóa hoặc chưa được duyệt. Vui lòng liên hệ Quản trị viên",
                        "ERR_ACCOUNT_LOCKED"));
    }

    private boolean isTrackingLookup(HttpMethod method, String path) {
        return HttpMethod.GET.equals(method) && path.startsWith("/api/tracking/") && !"/api/tracking/health".equals(path);
    }

    private boolean isRateLimitedPublic(HttpMethod method, String path) {
        return isTrackingLookup(method, path)
                || (HttpMethod.GET.equals(method) && path.startsWith("/api/dispatch/public/"));
    }

    private Mono<Void> limitThen(ServerWebExchange exchange, GatewayFilterChain chain) {
        long retryAfter = publicRateLimiter.tryAcquire(clientKey(exchange.getRequest()));
        if (retryAfter > 0) {
            exchange.getResponse().getHeaders().set(HttpHeaders.RETRY_AFTER, String.valueOf(retryAfter));
            return writeJsonError(exchange, HttpStatus.TOO_MANY_REQUESTS,
                    "Bạn tra cứu quá nhiều lần. Vui lòng thử lại sau " + retryAfter + " giây hoặc đăng nhập",
                    "ERR_RATE_LIMITED",
                    Map.of("retryAfterSeconds", retryAfter, "limitPerMinute", publicRateLimiter.getLimitPerMinute()));
        }
        return chain.filter(exchange);
    }

    /** IP kết nối thực tới Gateway (không tin X-Forwarded-For vì client tự đặt được). */
    private String clientKey(ServerHttpRequest request) {
        return request.getRemoteAddress() != null && request.getRemoteAddress().getAddress() != null
                ? request.getRemoteAddress().getAddress().getHostAddress()
                : "unknown";
    }

    private Claims optionalClaims(ServerHttpRequest request) {
        String authHeader = request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            return null;
        }
        try {
            return jwtTokenValidator.parseAndValidate(authHeader.substring(7).trim());
        } catch (JwtException | IllegalArgumentException ex) {
            return null; // token hỏng/hết hạn → xem như khách vãng lai
        }
    }

    private ServerWebExchange withIdentity(ServerWebExchange exchange, Claims claims) {
        String userId = claims.get("userId") != null ? String.valueOf(claims.get("userId")) : "";
        String userCode = stringClaim(claims, "userCode");
        if (userCode.isEmpty() && claims.getSubject() != null) {
            userCode = claims.getSubject();
        }
        String role = stringClaim(claims, "role");
        String phone = stringClaim(claims, "phone");
        String fullName = stringClaim(claims, "fullName");
        String hubCode = stringClaim(claims, "hubCode");
        String finalUserCode = userCode;
        ServerHttpRequest mutated = exchange.getRequest().mutate()
                .headers(headers -> {
                    SPOOFABLE_HEADERS.forEach(headers::remove);
                    headers.add("X-User-Id", userId);
                    headers.add("X-User-Code", finalUserCode);
                    headers.add("X-User-Role", role);
                    headers.add("X-User-Phone", phone);
                    headers.add("X-User-Name", URLEncoder.encode(fullName, StandardCharsets.UTF_8));
                    headers.add("X-User-Hub", hubCode);
                })
                .build();
        return exchange.mutate().request(mutated).build();
    }

    private boolean isPublicEndpoint(HttpMethod method, String path) {
        if (path.startsWith("/actuator/health") || path.startsWith("/actuator/info")) {
            return true;
        }
        // SOA – SOAP Partner Service: WSDL công khai; mỗi thao tác cần xác thực tự kiểm tra
        // thông tin đăng nhập Shop trong SOAP message (không dùng JWT của Web).
        if (path.startsWith("/ws/")) {
            return true;
        }
        if (HttpMethod.POST.equals(method) &&
                ("/api/auth/login".equals(path) || "/api/auth/register".equals(path)
                        || "/api/auth/forgot-password".equals(path) || "/api/auth/reset-password".equals(path)
                        || "/api/auth/recover".equals(path))) {
            return true;
        }
        if (HttpMethod.GET.equals(method) && path.startsWith("/api/tracking")) {
            return true;
        }
        if (HttpMethod.GET.equals(method) && "/api/orders/locations".equals(path)) {
            return true;
        }
        if (HttpMethod.POST.equals(method) && "/api/orders/calculate-fee".equals(path)) {
            return true;
        }
        if (path.startsWith("/api/eta/")) {
            return HttpMethod.GET.equals(method) || (HttpMethod.POST.equals(method) && "/api/eta/predict".equals(path));
        }
        // UC31: vị trí shipper trên trang tra cứu công khai (đã ẩn danh)
        if (HttpMethod.GET.equals(method) && path.startsWith("/api/dispatch/public/")) {
            return true;
        }
        // UC30: cổng thanh toán Sandbox (xác thực bằng chữ ký HMAC thay cho JWT) + IPN
        if (HttpMethod.POST.equals(method)
                && (path.startsWith("/api/orders/payments/sandbox/") || "/api/orders/payments/ipn".equals(path))) {
            return true;
        }
        return false;
    }

    /**
     * Returns required roles for restricted endpoints, or null if any authenticated role is permitted.
     */
    private Set<String> resolveAllowedRoles(HttpMethod method, String path) {
        // Admin-only Dispatch endpoints
        if (path.startsWith("/api/dispatch/assign")
                || path.startsWith("/api/dispatch/dashboard")
                || path.startsWith("/api/dispatch/hubs")
                || path.startsWith("/api/dispatch/shippers")) {
            return ADMIN_ROLE;
        }
        // Admin-only User directory
        if (HttpMethod.GET.equals(method) && ("/api/users".equals(path) || "/api/users/shippers".equals(path))) {
            return ADMIN_ROLE;
        }
        // UC24: Admin khóa/mở khóa tài khoản và duyệt hồ sơ Shipper
        if (HttpMethod.PATCH.equals(method) && USER_STATUS_PATH.matcher(path).matches()) {
            return ADMIN_ROLE;
        }
        // Admin-only full system order listing
        if (HttpMethod.GET.equals(method) && "/api/orders".equals(path)) {
            return ADMIN_ROLE;
        }
        // UC22: Admin đối soát tiền COD shipper nộp về
        if (path.startsWith("/api/dispatch/cod")) {
            return ADMIN_ROLE;
        }
        // UC32: nhật ký SMS/Email
        if (path.startsWith("/api/notifications/outbox")) {
            return ADMIN_ROLE;
        }
        // UC13/UC27: Admin xem toàn bộ khiếu nại, tiếp nhận và xử lý bồi thường
        if ((HttpMethod.GET.equals(method) && "/api/orders/complaints".equals(path))
                || COMPLAINT_ADMIN_ACTION.matcher(path).matches()) {
            return ADMIN_ROLE;
        }
        // UC14: Shipper xem đánh giá của chính mình (ẩn danh Shop) — phải đứng trước luật Admin bên dưới
        if (HttpMethod.GET.equals(method) && "/api/orders/ratings/me".equals(path)) {
            return SHIPPER_ROLE;
        }
        // UC14/UC28/UC29: thống kê đánh giá, báo cáo, cấu hình phí, chạy đối soát
        if (path.startsWith("/api/orders/ratings")
                || path.startsWith("/api/orders/reports")
                || path.startsWith("/api/orders/fee-config/history")
                || (HttpMethod.PUT.equals(method) && "/api/orders/fee-config".equals(path))
                || path.startsWith("/api/orders/settlements/run")
                || path.startsWith("/api/orders/settlements/reconciliation")) {
            return ADMIN_ROLE;
        }
        // Chức năng dành cho Shop: đánh giá, khiếu nại, mẫu hàng, tạo đơn hàng loạt, thanh toán, dòng tiền COD
        if ((HttpMethod.POST.equals(method) && ORDER_RATING_PATH.matcher(path).matches())
                || path.startsWith("/api/orders/complaints")
                || path.startsWith("/api/orders/templates")
                || path.startsWith("/api/orders/bulk")
                || ORDER_PAYMENT_PATH.matcher(path).matches()
                || path.startsWith("/api/orders/payments/")
                || path.startsWith("/api/orders/cod/")
                || path.startsWith("/api/orders/settlements/my")) {
            return CUSTOMER_OR_ADMIN;
        }
        // Shipper / Admin operational dispatch endpoints
        if (path.startsWith("/api/dispatch/shipper") || path.startsWith("/api/dispatch/orders")) {
            return SHIPPER_OR_ADMIN;
        }
        // Creating order allowed for Shop (CUSTOMER) or Admin
        if (HttpMethod.POST.equals(method) && "/api/orders".equals(path)) {
            return CUSTOMER_OR_ADMIN;
        }
        // UC10: Cancelling an order (ownership is verified again inside Order Service)
        if (HttpMethod.POST.equals(method) && path.startsWith("/api/orders/") && path.endsWith("/cancel")) {
            return CUSTOMER_OR_ADMIN;
        }
        return null;
    }

    private String stringClaim(Claims claims, String key) {
        Object val = claims.get(key);
        return val == null ? "" : String.valueOf(val);
    }

    private Mono<Void> writeJsonError(ServerWebExchange exchange, HttpStatus status, String message, String errorCode) {
        return writeJsonError(exchange, status, message, errorCode, Map.of());
    }

    private Mono<Void> writeJsonError(ServerWebExchange exchange, HttpStatus status, String message, String errorCode, Map<String, Object> extraData) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(status);
        response.getHeaders().setContentType(new MediaType(MediaType.APPLICATION_JSON, StandardCharsets.UTF_8));

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("errorCode", errorCode);
        data.putAll(extraData);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", status.value());
        body.put("message", message);
        body.put("data", data);

        byte[] bytes;
        try {
            bytes = objectMapper.writeValueAsBytes(body);
        } catch (JsonProcessingException e) {
            bytes = ("{\"status\":" + status.value() + ",\"message\":\"" + message + "\",\"data\":null}")
                    .getBytes(StandardCharsets.UTF_8);
        }
        DataBuffer buffer = response.bufferFactory().wrap(bytes);
        return response.writeWith(Mono.just(buffer));
    }

    @Override
    public int getOrder() {
        return -100;
    }
}
