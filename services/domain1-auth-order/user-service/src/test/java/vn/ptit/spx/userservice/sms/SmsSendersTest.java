package vn.ptit.spx.userservice.sms;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

/** Kênh SMS dự phòng: kiểm tra định dạng request và xử lý lỗi của từng nhà cung cấp (không gọi mạng thật). */
class SmsSendersTest {

    @Test
    void phoneNumbersAreNormalized() {
        assertEquals("0909123456", PhoneNumbers.toLocal("+84 909 123 456"));
        assertEquals("84909123456", PhoneNumbers.to84("0909123456"));
        assertEquals("+84909123456", PhoneNumbers.toE164("84909123456"));
        assertEquals("090****456", PhoneNumbers.mask("0909123456"));
    }

    @Test
    void speedSms_success_and_rejection() {
        RestTemplate rest = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.bindTo(rest).build();
        server.expect(requestTo("https://sms.test/index.php/sms/send"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Basic dG9rOng="))
                .andExpect(jsonPath("$.to[0]").value("84909123456"))
                .andRespond(withSuccess("{\"status\":\"success\",\"code\":\"00\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://sms.test/index.php/sms/send"))
                .andRespond(withSuccess("{\"status\":\"error\",\"code\":\"007\",\"message\":\"het tien\"}", MediaType.APPLICATION_JSON));

        SpeedSmsSender sender = new SpeedSmsSender(rest, "https://sms.test", "tok", 2, "");
        sender.send("0909123456", "FDeli: Ma OTP 123456");
        assertThrows(SmsSendException.class, () -> sender.send("0909123456", "x"));
        server.verify();
    }

    @Test
    void esms_requiresCodeResult100() {
        RestTemplate rest = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.bindTo(rest).build();
        String url = "https://esms.test/MainService.svc/json/SendMultipleMessage_V4_post_json/";
        server.expect(requestTo(url))
                .andExpect(jsonPath("$.Phone").value("0909123456"))
                .andExpect(jsonPath("$.Brandname").value("FDeli"))
                .andRespond(withSuccess("{\"CodeResult\":\"100\",\"SMSID\":\"1\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(url))
                .andRespond(withSuccess("{\"CodeResult\":\"101\",\"ErrorMessage\":\"Sai ApiKey\"}", MediaType.APPLICATION_JSON));

        EsmsSender sender = new EsmsSender(rest, "https://esms.test", "k", "s", "2", "FDeli");
        sender.send("+84909123456", "x");
        SmsSendException ex = assertThrows(SmsSendException.class, () -> sender.send("0909123456", "x"));
        assertTrue(ex.getMessage().contains("Sai ApiKey"));
        server.verify();
    }

    @Test
    void twilio_postsFormWithE164_andMapsHttpErrors() {
        RestTemplate rest = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.bindTo(rest).build();
        String url = "https://tw.test/2010-04-01/Accounts/AC1/Messages.json";
        server.expect(requestTo(url))
                .andExpect(content().formDataContains(Map.of("To", "+84909123456", "From", "+15550001111")))
                .andRespond(withStatus(HttpStatus.CREATED));
        server.expect(requestTo(url))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST).body("{\"code\":21608,\"message\":\"unverified\"}"));

        TwilioSmsSender sender = new TwilioSmsSender(rest, "https://tw.test", "AC1", "secret", "+15550001111");
        sender.send("0909123456", "x");
        assertThrows(SmsSendException.class, () -> sender.send("0909123456", "x"));
        server.verify();
    }

    @Test
    void logSender_isSimulated() {
        LogSmsSender sender = new LogSmsSender();
        assertTrue(sender.simulated());
        assertDoesNotThrow(() -> sender.send("0909123456", "x"));
    }
}
