package vn.ptit.spx.userservice.sms;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * eSMS (esms.vn) – POST {base}/MainService.svc/json/SendMultipleMessage_V4_post_json/.
 * Thành công khi {@code CodeResult = "100"}.
 */
public class EsmsSender implements SmsSender {

    private final RestTemplate rest;
    private final String baseUrl;
    private final String apiKey;
    private final String secretKey;
    private final String smsType;
    private final String brandname;

    public EsmsSender(RestTemplate rest, String baseUrl, String apiKey, String secretKey, String smsType, String brandname) {
        this.rest = rest;
        this.baseUrl = baseUrl;
        this.apiKey = apiKey;
        this.secretKey = secretKey;
        this.smsType = smsType;
        this.brandname = brandname;
    }

    @Override
    public String channelLabel() {
        return "SMS (eSMS)";
    }

    @Override
    public boolean simulated() {
        return false;
    }

    @Override
    public void send(String phone, String content) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ApiKey", apiKey);
        body.put("SecretKey", secretKey);
        body.put("Phone", PhoneNumbers.toLocal(phone));
        body.put("Content", content);
        body.put("SmsType", smsType);
        if (brandname != null && !brandname.isBlank()) body.put("Brandname", brandname);
        body.put("IsUnicode", "0");

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        try {
            JsonNode res = rest.postForObject(baseUrl + "/MainService.svc/json/SendMultipleMessage_V4_post_json/",
                    new HttpEntity<>(body, headers), JsonNode.class);
            if (res == null || !"100".equals(res.path("CodeResult").asText())) {
                String reason = res == null ? "phản hồi rỗng"
                        : res.path("CodeResult").asText() + " " + res.path("ErrorMessage").asText("");
                throw new SmsSendException("eSMS từ chối tin nhắn: " + reason.trim());
            }
        } catch (RestClientResponseException e) {
            throw new SmsSendException("eSMS trả lỗi HTTP " + e.getStatusCode().value() + ": " + e.getResponseBodyAsString(), e);
        } catch (RestClientException e) {
            throw new SmsSendException("Không kết nối được eSMS: " + e.getMessage(), e);
        }
    }
}
