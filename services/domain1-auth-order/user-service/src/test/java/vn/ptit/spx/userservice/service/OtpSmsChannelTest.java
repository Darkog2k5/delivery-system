package vn.ptit.spx.userservice.service;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import vn.ptit.spx.userservice.dto.AccountDtos.ForgotPasswordResponse;
import vn.ptit.spx.userservice.dto.RegisterRequest;
import vn.ptit.spx.userservice.exception.ApiException;
import vn.ptit.spx.userservice.integration.DispatchShipperSync;
import vn.ptit.spx.userservice.sms.SmsSendException;
import vn.ptit.spx.userservice.sms.SmsSender;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * OTP qua SMS (kênh dự phòng) với nhà cung cấp thật: mock SmsSender có simulated() = false
 * nên mã không được trả kèm phản hồi; gửi lỗi thì hoàn tác, không lưu mã.
 */
@SpringBootTest
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:user_otp_sms_test_db;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect"
})
class OtpSmsChannelTest {

    @Autowired private AuthService authService;
    @Autowired private PasswordResetService passwordResetService;
    @MockBean private SmsSender smsSender;
    @MockBean private DispatchShipperSync dispatchShipperSync;

    @Test
    void realProvider_sendsCodeBySms_doesNotExposeIt_andFailureRollsBack() {
        String phone = "0955500001";
        authService.register(new RegisterRequest("Khách SMS", phone, "123456", "CUSTOMER", null, null, "Quận 1"));

        doThrow(new SmsSendException("het tien")).when(smsSender).send(anyString(), anyString());
        ApiException ex = assertThrows(ApiException.class, () -> passwordResetService.requestOtp(phone));
        assertEquals("ERR_SMS_SEND_FAILED", ex.getErrorCode());

        // lần gửi lỗi đã được hoàn tác -> không bị chặn bởi thời gian chờ gửi lại
        doNothing().when(smsSender).send(anyString(), anyString());
        ForgotPasswordResponse ok = passwordResetService.requestOtp(phone);
        assertNull(ok.demoOtp(), "gửi thật thì không trả mã OTP về giao diện");
        assertEquals("095****001", ok.maskedPhone());
        verify(smsSender, times(2)).send(eq(phone), argThat(msg -> msg.matches(".*\\b\\d{6}\\b.*")));
    }
}
