package vn.ptit.spx.partner.downstream;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.MissingNode;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriUtils;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;

/**
 * Hiện thực {@link FdeliPort} bằng REST/JSON qua API Gateway. Gateway lo xác thực JWT, phân quyền và
 * circuit breaker cho từng dịch vụ; khi bật Consul, chính địa chỉ Gateway cũng được tra qua Service Registry.
 */
@Component
public class GatewayHttpClient implements FdeliPort {

    private final RestClient rest;
    private final ObjectMapper mapper;

    public GatewayHttpClient(RestClient fdeliRestClient, ObjectMapper mapper) {
        this.rest = fdeliRestClient;
        this.mapper = mapper;
    }

    @Override
    public Session login(String username, String password) {
        JsonNode data = call("user-service", HttpMethod.POST, "/api/auth/login", null,
                Map.of("identifier", username, "password", password));
        String token = data.path("accessToken").asText(null);
        if (token == null || token.isBlank()) {
            throw new DownstreamException("user-service", 502, "Không nhận được token đăng nhập", "ERR_NO_TOKEN");
        }
        JsonNode claims = decodeJwtPayload(token);
        return new Session(token, claims.path("userCode").asText(""), claims.path("role").asText(""));
    }

    @Override
    public JsonNode calculateFee(Map<String, Object> body) {
        return call("order-service", HttpMethod.POST, "/api/orders/calculate-fee", null, body);
    }

    @Override
    public JsonNode predictEta(Map<String, Object> body) {
        return call("eta-service", HttpMethod.POST, "/api/eta/predict", null, body);
    }

    @Override
    public JsonNode createOrder(String token, Map<String, Object> body) {
        return call("order-service", HttpMethod.POST, "/api/orders", token, body);
    }

    @Override
    public JsonNode createPayment(String token, String trackingCode) {
        return call("order-service", HttpMethod.POST, "/api/orders/" + enc(trackingCode) + "/payments", token, Map.of());
    }

    @Override
    public JsonNode getLabel(String token, String trackingCode) {
        return call("order-service", HttpMethod.GET, "/api/orders/" + enc(trackingCode) + "/label", token, null);
    }

    @Override
    public JsonNode cancelOrder(String token, String trackingCode, String reason) {
        return call("order-service", HttpMethod.POST, "/api/orders/" + enc(trackingCode) + "/cancel", token,
                Map.of("reason", reason == null ? "" : reason));
    }

    @Override
    public JsonNode track(String trackingCode) {
        return call("tracking-service", HttpMethod.GET, "/api/tracking/" + enc(trackingCode), null, null);
    }

    // ------------------------------------------------------------------------------------------

    private JsonNode call(String service, HttpMethod method, String path, String token, Object body) {
        try {
            RestClient.RequestBodySpec spec = rest.method(method).uri(path).accept(MediaType.APPLICATION_JSON);
            if (token != null) spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
            if (body != null) spec.contentType(MediaType.APPLICATION_JSON).body(body);
            return spec.exchange((request, response) -> {
                JsonNode json = readJson(response.getBody());
                int status = response.getStatusCode().value();
                if (status >= 400) {
                    String message = json.path("message").asText("Lỗi " + status + " từ " + service);
                    String code = json.path("data").path("errorCode").asText("ERR_HTTP_" + status);
                    throw new DownstreamException(service, status, message, code);
                }
                return json.path("data");
            });
        } catch (DownstreamException e) {
            throw e;
        } catch (RestClientException e) {
            throw new DownstreamException(service, 503,
                    "Không kết nối được tới " + service + " qua API Gateway: " + rootMessage(e), "ERR_DOWNSTREAM_UNAVAILABLE");
        }
    }

    private JsonNode readJson(InputStream in) throws IOException {
        byte[] bytes = in.readAllBytes();
        if (bytes.length == 0) return MissingNode.getInstance();
        try {
            return mapper.readTree(bytes);
        } catch (IOException notJson) {
            return MissingNode.getInstance();
        }
    }

    private JsonNode decodeJwtPayload(String jwt) {
        try {
            String[] parts = jwt.split("\\.");
            byte[] payload = Base64.getUrlDecoder().decode(parts[1]);
            return mapper.readTree(new String(payload, StandardCharsets.UTF_8));
        } catch (Exception e) {
            return MissingNode.getInstance();
        }
    }

    private static String enc(String s) {
        return UriUtils.encodePathSegment(s, StandardCharsets.UTF_8);
    }

    private static String rootMessage(Throwable t) {
        Throwable c = t;
        while (c.getCause() != null) c = c.getCause();
        return c.getClass().getSimpleName() + (c.getMessage() != null ? " – " + c.getMessage() : "");
    }
}
