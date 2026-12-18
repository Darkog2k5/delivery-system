package vn.ptit.spx.userservice.service;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import vn.ptit.spx.userservice.dto.AuthResponse;
import vn.ptit.spx.userservice.dto.LoginRequest;
import vn.ptit.spx.userservice.dto.RecoveryDtos.RecoverPasswordRequest;
import vn.ptit.spx.userservice.dto.RecoveryDtos.RecoveryCodesIssued;
import vn.ptit.spx.userservice.dto.RecoveryDtos.RecoveryCodesStatus;
import vn.ptit.spx.userservice.dto.RegisterRequest;
import vn.ptit.spx.userservice.exception.ApiException;
import vn.ptit.spx.userservice.integration.DispatchShipperSync;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Khôi phục mật khẩu bằng mã khôi phục do hệ thống sinh. */
@SpringBootTest
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:user_recovery_test_db;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
        "auth.recovery.codes-per-set=8",
        "auth.recovery.max-attempts=3",
        "auth.recovery.lock-minutes=15"
})
class RecoveryCodeTest {

    static class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-12-01T08:00:00Z");
        void advance(Duration d) { now = now.plus(d); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    @TestConfiguration
    static class ClockOverride {
        @Bean
        @Primary
        MutableClock testClock() { return new MutableClock(); }
    }

    private static final AtomicInteger SEQ = new AtomicInteger(500);

    @Autowired private AuthService authService;
    @Autowired private RecoveryCodeService recoveryCodeService;
    @Autowired private MutableClock clock;
    @MockBean private DispatchShipperSync dispatchShipperSync;

    private String nextPhone() {
        return "09666" + String.format("%05d", SEQ.incrementAndGet());
    }

    private AuthResponse register(String phone, String role) {
        return authService.register(new RegisterRequest("Người Kiểm Thử", phone, "123456", role,
                null, null, "Quận 3, TP. Hồ Chí Minh"));
    }

    private static void expectError(String code, Runnable action) {
        ApiException ex = assertThrows(ApiException.class, action::run);
        assertEquals(code, ex.getErrorCode());
    }

    @Test
    void registerIssuesEightUniqueFormattedCodes_forShopAndPendingShipper() {
        for (String role : List.of("CUSTOMER", "SHIPPER")) {
            List<String> codes = register(nextPhone(), role).recoveryCodes();
            assertNotNull(codes, role);
            assertEquals(8, codes.size());
            assertEquals(8, new HashSet<>(codes).size(), "mã trong một bộ không được trùng");
            codes.forEach(c -> assertTrue(c.matches("\\d{4}-\\d{4}"), c));
        }
    }

    @Test
    void loginResponseNeverContainsCodes() {
        String phone = nextPhone();
        register(phone, "CUSTOMER");
        assertNull(authService.login(new LoginRequest(phone, null, "123456")).recoveryCodes());
    }

    @Test
    void codeResetsPassword_isSingleUse_andAcceptsAnyFormatting() {
        String phone = nextPhone();
        AuthResponse reg = register(phone, "CUSTOMER");
        String code = reg.recoveryCodes().get(2);

        // nhập không dấu gạch, có khoảng trắng vẫn được
        var res = recoveryCodeService.recover(new RecoverPasswordRequest(phone, " " + code.replace("-", " ") + " ", "matkhaumoi1"));
        assertEquals(7, res.remainingCodes());
        assertNotNull(authService.login(new LoginRequest(phone, null, "matkhaumoi1")).accessToken());
        expectError("ERR_INVALID_CREDENTIALS", () -> authService.login(new LoginRequest(phone, null, "123456")));

        // dùng lại mã cũ -> sai
        expectError("ERR_INVALID_RECOVERY_CODE",
                () -> recoveryCodeService.recover(new RecoverPasswordRequest(phone, code, "matkhaumoi2")));

        // mã khác trong bộ vẫn dùng được, tra cứu bằng mã tài khoản
        String userCode = reg.user().userCode();
        var res2 = recoveryCodeService.recover(new RecoverPasswordRequest(userCode, reg.recoveryCodes().get(5), "matkhaumoi3"));
        assertEquals(6, res2.remainingCodes());

        RecoveryCodesStatus status = recoveryCodeService.status(userCode);
        assertEquals(8, status.total());
        assertEquals(6, status.remaining());
    }

    @Test
    void wrongCodes_lockTemporarily_thenUnlockAfterTimeout() {
        String phone = nextPhone();
        AuthResponse reg = register(phone, "CUSTOMER");
        String good = reg.recoveryCodes().get(0);

        expectError("ERR_INVALID_RECOVERY_CODE", () -> recoveryCodeService.recover(new RecoverPasswordRequest(phone, "0000-0000", "abcdef1")));
        expectError("ERR_INVALID_RECOVERY_CODE", () -> recoveryCodeService.recover(new RecoverPasswordRequest(phone, "0000-0001", "abcdef1")));
        expectError("ERR_RECOVERY_LOCKED", () -> recoveryCodeService.recover(new RecoverPasswordRequest(phone, "0000-0002", "abcdef1")));
        // đang khóa: kể cả mã đúng cũng bị từ chối
        expectError("ERR_RECOVERY_LOCKED", () -> recoveryCodeService.recover(new RecoverPasswordRequest(phone, good, "abcdef1")));

        clock.advance(Duration.ofMinutes(16));
        assertEquals(7, recoveryCodeService.recover(new RecoverPasswordRequest(phone, good, "abcdef1")).remainingCodes());
    }

    @Test
    void badFormat_isRejectedWithoutCountingAsAttempt() {
        String phone = nextPhone();
        AuthResponse reg = register(phone, "CUSTOMER");
        for (int i = 0; i < 5; i++) {
            expectError("ERR_RECOVERY_CODE_FORMAT", () -> recoveryCodeService.recover(new RecoverPasswordRequest(phone, "12-34", "abcdef1")));
        }
        assertEquals(7, recoveryCodeService.recover(new RecoverPasswordRequest(phone, reg.recoveryCodes().get(1), "abcdef1")).remainingCodes());
    }

    @Test
    void regenerate_requiresCurrentPassword_andInvalidatesOldSet() {
        String phone = nextPhone();
        AuthResponse reg = register(phone, "CUSTOMER");
        String userCode = reg.user().userCode();

        expectError("ERR_WRONG_PASSWORD", () -> recoveryCodeService.regenerate(userCode, "sai-mat-khau"));

        RecoveryCodesIssued fresh = recoveryCodeService.regenerate(userCode, "123456");
        assertEquals(8, fresh.codes().size());
        expectError("ERR_INVALID_RECOVERY_CODE",
                () -> recoveryCodeService.recover(new RecoverPasswordRequest(phone, reg.recoveryCodes().get(0), "abcdef1")));
        assertEquals(7, recoveryCodeService.recover(new RecoverPasswordRequest(phone, fresh.codes().get(0), "abcdef1")).remainingCodes());
    }

    @Test
    void newPasswordMustDiffer_andCodeIsNotConsumedOnThatError() {
        String phone = nextPhone();
        AuthResponse reg = register(phone, "CUSTOMER");
        String code = reg.recoveryCodes().get(0);
        expectError("ERR_SAME_PASSWORD", () -> recoveryCodeService.recover(new RecoverPasswordRequest(phone, code, "123456")));
        assertEquals(7, recoveryCodeService.recover(new RecoverPasswordRequest(phone, code, "khac123")).remainingCodes());
    }

    @Test
    void accountWithoutCodes_getsClearMessage() {
        String phone = nextPhone();
        AuthResponse reg = register(phone, "CUSTOMER");
        String userCode = reg.user().userCode();
        // dùng hết 8 mã
        String pw = "123456";
        for (int i = 0; i < 8; i++) {
            String next = "pw" + i + "xyz";
            recoveryCodeService.recover(new RecoverPasswordRequest(userCode, reg.recoveryCodes().get(i), next));
            pw = next;
        }
        assertEquals(0, recoveryCodeService.status(userCode).remaining());
        expectError("ERR_NO_RECOVERY_CODES",
                () -> recoveryCodeService.recover(new RecoverPasswordRequest(phone, "1234-5678", "abcdef1")));
        expectError("ERR_USER_NOT_FOUND",
                () -> recoveryCodeService.recover(new RecoverPasswordRequest("0900000000", "1234-5678", "abcdef1")));
        assertNotNull(pw);
    }
}
