package vn.ptit.spx.userservice.integration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;
import vn.ptit.spx.userservice.entity.User;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * UC24/UC25: khi Admin duyệt hồ sơ Shipper, đồng bộ tài xế sang danh bạ của Dispatch Service
 * để có thể điều phối ngay (best-effort: lỗi mạng không làm hỏng thao tác duyệt).
 */
@Component
public class DispatchShipperSync {

    private static final Logger log = LoggerFactory.getLogger(DispatchShipperSync.class);

    private final RestTemplate restTemplate;
    private final String url;

    public DispatchShipperSync(RestTemplateBuilder builder,
                               @Value("${integration.dispatch-shipper-url:http://localhost:8083/api/dispatch/internal/shippers}") String url) {
        this.restTemplate = builder
                .setConnectTimeout(Duration.ofSeconds(2))
                .setReadTimeout(Duration.ofSeconds(3))
                .build();
        this.url = url;
    }

    /** @return true nếu Dispatch xác nhận đồng bộ thành công. */
    public boolean syncApprovedShipper(User shipper) {
        if (url == null || url.isBlank()) return false;
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("shipperCode", shipper.getUserCode());
        body.put("fullName", shipper.getFullName());
        body.put("phone", shipper.getPhone());
        body.put("hubCode", shipper.getHubCode());
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        try {
            restTemplate.postForEntity(url, new HttpEntity<>(body, headers), String.class);
            return true;
        } catch (Exception ex) {
            log.warn("Không đồng bộ được shipper {} sang Dispatch: {}", shipper.getUserCode(), ex.getMessage());
            return false;
        }
    }
}
