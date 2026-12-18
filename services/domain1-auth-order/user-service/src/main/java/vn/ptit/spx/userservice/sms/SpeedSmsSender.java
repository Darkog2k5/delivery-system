package vn.ptit.spx.userservice.sms;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * SpeedSMS (speedsms.vn) – POST {base}/index.php/sms/send, xác thực Basic với access token.
 * Thành công khi phản hồi có {@code "status":"success"}.
 */
public class SpeedSmsSender implements SmsSender {

    private final RestTemplate rest;
    private final String baseUrl;
    private final String accessToken;
    private final int smsType;
    private final String sender;

    public SpeedSmsSender(RestTemplate rest, String baseUrl, String accessToken, int smsType, String sender) {
        this.rest = rest;
        this.baseUrl = baseUrl;
        this.accessToken = accessToken;
        this.smsType = smsType;
        this.sender = sender;
    }

    @Override
    public String channelLabel() {
        return "SMS (SpeedSMS)";
    }

    @Override
    public boolean simulated() {
        return false;
    }

    @Override
    public void send(String phone, String content) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("to", List.of(PhoneNumbers.to84(phone)));
        body.put("content", content);
        body.put("sms_type", smsType);
        body.put("sender", sender == null ? "" : sender);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBasicAuth(accessToken, "x");
        try {
            JsonNode res = rest.postForObject(baseUrl + "/index.php/sms/send", new HttpEntity<>(body, headers), JsonNode.class);
            if (res == null || !"success".equalsIgnoreCase(res.path("status").asText())) {
                throw new SmsSendException("SpeedSMS từ chối tin nhắn: " + (res == null ? "phản hồi rỗng" : res));
            }
        } catch (RestClientResponseException e) {
            throw new SmsSendException("SpeedSMS trả lỗi HTTP " + e.getStatusCode().value() + ": " + e.getResponseBodyAsString(), e);
        } catch (RestClientException e) {
            throw new SmsSendException("Không kết nối được SpeedSMS: " + e.getMessage(), e);
        }
    }
}
