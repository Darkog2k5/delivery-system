package vn.ptit.spx.userservice.sms;

import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;

/**
 * Twilio – POST {base}/2010-04-01/Accounts/{AccountSid}/Messages.json (form), xác thực Basic SID:AuthToken.
 * Số người nhận gửi theo E.164 (+84...). Tài khoản dùng thử chỉ gửi được tới số đã xác minh.
 */
public class TwilioSmsSender implements SmsSender {

    private final RestTemplate rest;
    private final String baseUrl;
    private final String accountSid;
    private final String authToken;
    private final String from;

    public TwilioSmsSender(RestTemplate rest, String baseUrl, String accountSid, String authToken, String from) {
        this.rest = rest;
        this.baseUrl = baseUrl;
        this.accountSid = accountSid;
        this.authToken = authToken;
        this.from = from;
    }

    @Override
    public String channelLabel() {
        return "SMS (Twilio)";
    }

    @Override
    public boolean simulated() {
        return false;
    }

    @Override
    public void send(String phone, String content) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("To", PhoneNumbers.toE164(phone));
        // Cho phép dùng số gửi (+1...) hoặc Messaging Service SID (MG...)
        form.add(from.startsWith("MG") ? "MessagingServiceSid" : "From", from);
        form.add("Body", content);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
        headers.setBasicAuth(accountSid, authToken);
        try {
            rest.postForEntity(baseUrl + "/2010-04-01/Accounts/" + accountSid + "/Messages.json",
                    new HttpEntity<>(form, headers), String.class);
        } catch (RestClientResponseException e) {
            throw new SmsSendException("Twilio trả lỗi HTTP " + e.getStatusCode().value() + ": " + e.getResponseBodyAsString(), e);
        } catch (RestClientException e) {
            throw new SmsSendException("Không kết nối được Twilio: " + e.getMessage(), e);
        }
    }
}
