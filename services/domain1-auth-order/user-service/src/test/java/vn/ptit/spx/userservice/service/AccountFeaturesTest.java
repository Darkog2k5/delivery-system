package vn.ptit.spx.userservice.service;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import vn.ptit.spx.userservice.integration.DispatchShipperSync;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import vn.ptit.spx.userservice.dto.AccountDtos.*;
import vn.ptit.spx.userservice.dto.AuthResponse;
import vn.ptit.spx.userservice.dto.LoginRequest;
import vn.ptit.spx.userservice.dto.RegisterRequest;
import vn.ptit.spx.userservice.dto.UserDto;
import vn.ptit.spx.userservice.exception.ApiException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** Kiểm thử UC03 (Quên mật khẩu), UC04 (Hồ sơ), UC05 (Sổ địa chỉ), UC24 (Quản trị người dùng). */
@SpringBootTest
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:user_account_test_db;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
        "auth.otp.ttl-seconds=300",
        "auth.otp.max-attempts=3",
        "auth.otp.resend-cooldown-seconds=60"
})
class AccountFeaturesTest {

    /** Đồng hồ điều khiển được để kiểm thử hết hạn OTP / thời gian chờ gửi lại. */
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

    private static final AtomicInteger SEQ = new AtomicInteger(100);

    @Autowired private AuthService authService;
    @Autowired private PasswordResetService passwordResetService;
    @Autowired private AccountService accountService;
    @Autowired private UserAdminService userAdminService;
    @Autowired private MutableClock clock;
    @MockBean private DispatchShipperSync dispatchShipperSync;

    private String nextPhone() {
        return "09777" + String.format("%05d", SEQ.incrementAndGet());
    }

    private AuthResponse registerCustomer(String phone) {
        return authService.register(new RegisterRequest("Khách Kiểm Thử", phone, "123456", "CUSTOMER",
                null, null, "Quận 3, TP. Hồ Chí Minh"));
    }

    private static ApiException expectError(String code, Runnable action) {
        ApiException ex = assertThrows(ApiException.class, action::run);
        assertEquals(code, ex.getErrorCode());
        return ex;
    }

    // ================================================================ UC03

    @Test
    void uc03_otpResetsPasswordAndIsSingleUse() {
        String phone = nextPhone();
        registerCustomer(phone);

        ForgotPasswordResponse otp = passwordResetService.requestOtp(phone);
        assertNotNull(otp.demoOtp());
        assertTrue(otp.maskedPhone().contains("*"));
        assertFalse(otp.maskedPhone().contains(phone.substring(3, 7)));

        passwordResetService.resetPassword(new ResetPasswordRequest(phone, otp.demoOtp(), "newpass1"));

        expectError("ERR_INVALID_CREDENTIALS", () -> authService.login(new LoginRequest(phone, null, "123456")));
        assertNotNull(authService.login(new LoginRequest(phone, null, "newpass1")).accessToken());

        // OTP đã dùng không thể dùng lại
        expectError("ERR_OTP_NOT_FOUND",
                () -> passwordResetService.resetPassword(new ResetPasswordRequest(phone, otp.demoOtp(), "another1")));
    }

    @Test
    void uc03_unknownAccountAndCooldown() {
        expectError("ERR_USER_NOT_FOUND", () -> passwordResetService.requestOtp("0999999999"));

        String phone = nextPhone();
        registerCustomer(phone);
        passwordResetService.requestOtp(phone);
        ApiException tooFast = expectError("ERR_OTP_TOO_FREQUENT", () -> passwordResetService.requestOtp(phone));
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, tooFast.getStatus());

        clock.advance(Duration.ofSeconds(61));
        assertNotNull(passwordResetService.requestOtp(phone).demoOtp());
    }

    @Test
    void uc03_wrongOtpLocksAfterMaxAttempts() {
        String phone = nextPhone();
        registerCustomer(phone);
        ForgotPasswordResponse otp = passwordResetService.requestOtp(phone);
        String wrong = otp.demoOtp().equals("000000") ? "111111" : "000000";

        expectError("ERR_INVALID_OTP", () -> passwordResetService.resetPassword(new ResetPasswordRequest(phone, wrong, "newpass1")));
        expectError("ERR_INVALID_OTP", () -> passwordResetService.resetPassword(new ResetPasswordRequest(phone, wrong, "newpass1")));
        expectError("ERR_OTP_LOCKED", () -> passwordResetService.resetPassword(new ResetPasswordRequest(phone, wrong, "newpass1")));
        // Kể cả nhập đúng sau khi bị khóa cũng không được chấp nhận
        expectError("ERR_OTP_NOT_FOUND",
                () -> passwordResetService.resetPassword(new ResetPasswordRequest(phone, otp.demoOtp(), "newpass1")));
        assertNotNull(authService.login(new LoginRequest(phone, null, "123456")).accessToken());
    }

    @Test
    void uc03_expiredOtpAndSamePassword() {
        String phone = nextPhone();
        registerCustomer(phone);
        ForgotPasswordResponse first = passwordResetService.requestOtp(phone);
        expectError("ERR_SAME_PASSWORD",
                () -> passwordResetService.resetPassword(new ResetPasswordRequest(phone, first.demoOtp(), "123456")));

        clock.advance(Duration.ofSeconds(301));
        expectError("ERR_OTP_EXPIRED",
                () -> passwordResetService.resetPassword(new ResetPasswordRequest(phone, first.demoOtp(), "newpass1")));
    }

    // ================================================================ UC04

    @Test
    void uc04_updateProfileReturnsFreshTokenAndChangePassword() {
        String phone = nextPhone();
        AuthResponse reg = registerCustomer(phone);
        String code = reg.user().userCode();

        AuthResponse updated = accountService.updateProfile(code,
                new UpdateProfileRequest("Tên Mới Cập Nhật", "moi@example.com", "Quận 7, TP. Hồ Chí Minh"));
        assertEquals("Tên Mới Cập Nhật", updated.user().fullName());
        assertEquals("moi@example.com", updated.user().email());
        assertNotNull(updated.accessToken());

        expectError("ERR_WRONG_PASSWORD",
                () -> accountService.changePassword(code, new ChangePasswordRequest("sai-mat-khau", "abcdef")));
        expectError("ERR_SAME_PASSWORD",
                () -> accountService.changePassword(code, new ChangePasswordRequest("123456", "123456")));
        accountService.changePassword(code, new ChangePasswordRequest("123456", "abcdef"));
        assertNotNull(authService.login(new LoginRequest(null, code, "abcdef")).accessToken());
    }

    // ================================================================ UC05

    private AddressRequest addr(String type, String label, Boolean isDefault) {
        return new AddressRequest(type, label, "Người nhận " + label, "0912345678",
                "12 Nguyễn Huệ", "Quận 1", isDefault);
    }

    @Test
    void uc05_defaultAddressIsUniquePerTypeAndPromotedOnDelete() {
        String code = registerCustomer(nextPhone()).user().userCode();

        AddressDto home = accountService.createAddress(code, addr("PICKUP", "Kho chính", null));
        assertTrue(home.isDefault(), "Địa chỉ đầu tiên của mỗi loại tự động là mặc định");
        AddressDto shop2 = accountService.createAddress(code, addr("PICKUP", "Kho phụ", false));
        assertFalse(shop2.isDefault());
        AddressDto receiver = accountService.createAddress(code, addr("DELIVERY", "Khách quen", false));
        assertTrue(receiver.isDefault());

        accountService.setDefault(code, shop2.id());
        List<AddressDto> list = accountService.listAddresses(code);
        assertEquals(1, list.stream().filter(a -> a.addressType().equals("PICKUP") && a.isDefault()).count());
        assertTrue(list.stream().anyMatch(a -> a.id().equals(shop2.id()) && a.isDefault()));
        assertTrue(list.stream().anyMatch(a -> a.id().equals(receiver.id()) && a.isDefault()),
                "Đổi mặc định PICKUP không ảnh hưởng DELIVERY");

        accountService.deleteAddress(code, shop2.id());
        list = accountService.listAddresses(code);
        assertTrue(list.stream().anyMatch(a -> a.id().equals(home.id()) && a.isDefault()),
                "Xóa địa chỉ mặc định thì địa chỉ còn lại được đẩy lên mặc định");

        AddressDto edited = accountService.updateAddress(code, home.id(), addr("PICKUP", "Kho đổi tên", true));
        assertEquals("Kho đổi tên", edited.label());
    }

    @Test
    void uc05_cannotTouchOtherUsersAddressAndLimitEnforced() {
        String owner = registerCustomer(nextPhone()).user().userCode();
        String stranger = registerCustomer(nextPhone()).user().userCode();
        AddressDto a = accountService.createAddress(owner, addr("DELIVERY", "Nhà", null));

        expectError("ERR_ADDRESS_NOT_FOUND", () -> accountService.deleteAddress(stranger, a.id()));
        expectError("ERR_ADDRESS_NOT_FOUND", () -> accountService.setDefault(stranger, a.id()));

        for (int i = 1; i < AccountService.MAX_ADDRESSES_PER_USER; i++) {
            accountService.createAddress(owner, addr("DELIVERY", "Địa chỉ " + i, false));
        }
        expectError("ERR_ADDRESS_LIMIT", () -> accountService.createAddress(owner, addr("DELIVERY", "Quá giới hạn", false)));
    }

    // ================================================================ UC24

    @Test
    void uc24_lockBlocksLoginAndUnlockRestores() {
        String phone = nextPhone();
        String code = registerCustomer(phone).user().userCode();

        UserDto locked = userAdminService.updateStatus(code, new UpdateUserStatusRequest(false, null), "ADMIN_01");
        assertFalse(locked.active());
        assertNotNull(locked.lockReason());
        assertFalse(userAdminService.accessStatus(code).active());

        ApiException ex = expectError("ERR_ACCOUNT_LOCKED", () -> authService.login(new LoginRequest(phone, null, "123456")));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatus());
        // Sai mật khẩu vẫn báo sai thông tin, không lộ trạng thái khóa
        expectError("ERR_INVALID_CREDENTIALS", () -> authService.login(new LoginRequest(phone, null, "wrong!!")));

        assertTrue(userAdminService.search(null, "LOCKED", code).stream().anyMatch(u -> u.userCode().equals(code)));

        UserDto unlocked = userAdminService.updateStatus(code, new UpdateUserStatusRequest(true, null), "ADMIN_01");
        assertTrue(unlocked.active());
        assertNull(unlocked.lockReason());
        assertNotNull(authService.login(new LoginRequest(phone, null, "123456")).accessToken());
    }

    @Test
    void uc24_adminGuardRails() {
        expectError("ERR_CANNOT_LOCK_SELF",
                () -> userAdminService.updateStatus("ADMIN_01", new UpdateUserStatusRequest(false, "x"), "ADMIN_01"));
        expectError("ERR_NOT_SHIPPER",
                () -> userAdminService.reviewShipper("SHOP_01", new ShipperApprovalRequest(true, null, null)));
        expectError("ERR_USER_NOT_FOUND",
                () -> userAdminService.updateStatus("NOPE_404", new UpdateUserStatusRequest(false, null), "ADMIN_01"));
    }

    @Test
    void uc24_newShipperMustBeApprovedBeforeLogin() {
        String phone = nextPhone();
        AuthResponse reg = authService.register(new RegisterRequest("Tài Xế Mới", phone, "123456", "SHIPPER",
                null, "HUB-Q3", null));
        assertNull(reg.accessToken(), "Shipper chờ duyệt không được cấp token");
        assertEquals("PENDING", reg.user().approvalStatus());
        String code = reg.user().userCode();

        expectError("ERR_SHIPPER_PENDING_APPROVAL", () -> authService.login(new LoginRequest(phone, null, "123456")));
        assertTrue(userAdminService.search("SHIPPER", "PENDING", null).stream().anyMatch(u -> u.userCode().equals(code)));

        userAdminService.reviewShipper(code, new ShipperApprovalRequest(false, "Thiếu giấy phép lái xe", null));
        verify(dispatchShipperSync, never()).syncApprovedShipper(argThat(u -> u.getUserCode().equals(code)));
        ApiException rejected = expectError("ERR_SHIPPER_REJECTED",
                () -> authService.login(new LoginRequest(phone, null, "123456")));
        assertTrue(rejected.getMessage().contains("Thiếu giấy phép lái xe"));

        UserDto approved = userAdminService.reviewShipper(code, new ShipperApprovalRequest(true, "Đã bổ sung", "HUB-Q7"));
        assertEquals("APPROVED", approved.approvalStatus());
        assertEquals("HUB-Q7", approved.hubCode());
        verify(dispatchShipperSync, times(1)).syncApprovedShipper(
                argThat(u -> u.getUserCode().equals(code) && "HUB-Q7".equals(u.getHubCode())));
        AuthResponse login = authService.login(new LoginRequest(phone, null, "123456"));
        assertEquals("ROLE_SHIPPER", login.user().role());
    }

    @Test
    void uc04_shipperProfileChangeIsSyncedToDispatch() {
        String phone = nextPhone();
        String code = authService.register(new RegisterRequest("Tài Xế Đổi Tên", phone, "123456", "SHIPPER",
                null, "HUB-Q1", null)).user().userCode();
        userAdminService.reviewShipper(code, new ShipperApprovalRequest(true, null, "HUB-Q1"));

        accountService.updateProfile(code, new UpdateProfileRequest("Tài Xế Tên Mới", null, null));
        verify(dispatchShipperSync, times(1)).syncShipperProfile(
                argThat(u -> u.getUserCode().equals(code) && "Tài Xế Tên Mới".equals(u.getFullName())));

        // Shop sửa hồ sơ: không liên quan Dispatch
        String shopCode = registerCustomer(nextPhone()).user().userCode();
        accountService.updateProfile(shopCode, new UpdateProfileRequest("Shop Đổi Tên", null, null));
        verify(dispatchShipperSync, never()).syncShipperProfile(argThat(u -> u.getUserCode().equals(shopCode)));
    }

    @Test
    void uc32_internalContactLookup() {
        String phone = nextPhone();
        AuthResponse reg = registerCustomer(phone);
        UserContact contact = userAdminService.contact(reg.user().userCode());
        assertEquals(phone, contact.phone());
        assertEquals("Khách Kiểm Thử", contact.fullName());
        assertEquals("ROLE_CUSTOMER", contact.role());
        expectError("ERR_USER_NOT_FOUND", () -> userAdminService.contact("NOPE_404"));
    }
}
