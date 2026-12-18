package vn.ptit.spx.userservice.controller;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import vn.ptit.spx.userservice.common.ApiResponse;
import vn.ptit.spx.userservice.dto.AccountDtos.*;
import vn.ptit.spx.userservice.dto.AuthResponse;
import vn.ptit.spx.userservice.dto.RecoveryDtos.RecoveryCodesIssued;
import vn.ptit.spx.userservice.dto.RecoveryDtos.RecoveryCodesStatus;
import vn.ptit.spx.userservice.dto.RecoveryDtos.RegenerateCodesRequest;
import vn.ptit.spx.userservice.dto.UserDto;
import vn.ptit.spx.userservice.service.AccountService;
import vn.ptit.spx.userservice.service.AuthService;
import vn.ptit.spx.userservice.service.RecoveryCodeService;
import vn.ptit.spx.userservice.service.UserAdminService;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/users")
public class UserController {

    private final AuthService authService;
    private final AccountService accountService;
    private final UserAdminService userAdminService;
    private final RecoveryCodeService recoveryCodeService;

    public UserController(AuthService authService, AccountService accountService, UserAdminService userAdminService,
                          RecoveryCodeService recoveryCodeService) {
        this.authService = authService;
        this.accountService = accountService;
        this.userAdminService = userAdminService;
        this.recoveryCodeService = recoveryCodeService;
    }

    // ------------------------------------------------------------ UC04: hồ sơ cá nhân

    @PutMapping("/me")
    public ResponseEntity<ApiResponse<AuthResponse>> updateProfile(
            @RequestHeader(value = "X-User-Code", required = false) String userCode,
            @Valid @RequestBody UpdateProfileRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.ok("Cập nhật hồ sơ thành công",
                accountService.updateProfile(userCode, request)));
    }

    @PutMapping("/me/password")
    public ResponseEntity<ApiResponse<Map<String, Boolean>>> changePassword(
            @RequestHeader(value = "X-User-Code", required = false) String userCode,
            @Valid @RequestBody ChangePasswordRequest request
    ) {
        accountService.changePassword(userCode, request);
        return ResponseEntity.ok(ApiResponse.ok("Đổi mật khẩu thành công", Map.of("changed", true)));
    }

    // ------------------------------------------------------------ Mã khôi phục mật khẩu

    @GetMapping("/me/recovery-codes")
    public ResponseEntity<ApiResponse<RecoveryCodesStatus>> recoveryCodesStatus(
            @RequestHeader(value = "X-User-Code", required = false) String userCode
    ) {
        return ResponseEntity.ok(ApiResponse.ok(recoveryCodeService.status(userCode)));
    }

    /** Tạo bộ mã mới (bộ cũ mất hiệu lực); phải xác nhận mật khẩu hiện tại. */
    @PostMapping("/me/recovery-codes")
    public ResponseEntity<ApiResponse<RecoveryCodesIssued>> regenerateRecoveryCodes(
            @RequestHeader(value = "X-User-Code", required = false) String userCode,
            @Valid @RequestBody RegenerateCodesRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.ok("Đã tạo bộ mã khôi phục mới. Các mã cũ không còn hiệu lực",
                recoveryCodeService.regenerate(userCode, request.currentPassword())));
    }

    // ------------------------------------------------------------ UC05: sổ địa chỉ

    @GetMapping("/me/addresses")
    public ResponseEntity<ApiResponse<List<AddressDto>>> listAddresses(
            @RequestHeader(value = "X-User-Code", required = false) String userCode
    ) {
        return ResponseEntity.ok(ApiResponse.ok(accountService.listAddresses(userCode)));
    }

    @PostMapping("/me/addresses")
    public ResponseEntity<ApiResponse<AddressDto>> createAddress(
            @RequestHeader(value = "X-User-Code", required = false) String userCode,
            @Valid @RequestBody AddressRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.created("Đã thêm địa chỉ vào sổ", accountService.createAddress(userCode, request)));
    }

    @PutMapping("/me/addresses/{id}")
    public ResponseEntity<ApiResponse<AddressDto>> updateAddress(
            @RequestHeader(value = "X-User-Code", required = false) String userCode,
            @PathVariable Long id,
            @Valid @RequestBody AddressRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.ok("Đã cập nhật địa chỉ", accountService.updateAddress(userCode, id, request)));
    }

    @PatchMapping("/me/addresses/{id}/default")
    public ResponseEntity<ApiResponse<AddressDto>> setDefaultAddress(
            @RequestHeader(value = "X-User-Code", required = false) String userCode,
            @PathVariable Long id
    ) {
        return ResponseEntity.ok(ApiResponse.ok("Đã đặt làm địa chỉ mặc định", accountService.setDefault(userCode, id)));
    }

    @DeleteMapping("/me/addresses/{id}")
    public ResponseEntity<ApiResponse<Map<String, Boolean>>> deleteAddress(
            @RequestHeader(value = "X-User-Code", required = false) String userCode,
            @PathVariable Long id
    ) {
        accountService.deleteAddress(userCode, id);
        return ResponseEntity.ok(ApiResponse.ok("Đã xóa địa chỉ", Map.of("deleted", true)));
    }

    // ------------------------------------------------------------ UC24: quản trị người dùng (Admin)

    @GetMapping("/shippers")
    public ResponseEntity<ApiResponse<List<UserDto>>> listShippers() {
        return ResponseEntity.ok(ApiResponse.ok(authService.listShippers()));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<UserDto>>> listAllUsers(
            @RequestParam(required = false) String role,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword
    ) {
        return ResponseEntity.ok(ApiResponse.ok(userAdminService.search(role, status, keyword)));
    }

    @PatchMapping("/{userCode}/status")
    public ResponseEntity<ApiResponse<UserDto>> updateStatus(
            @PathVariable String userCode,
            @RequestHeader(value = "X-User-Code", required = false) String actorCode,
            @Valid @RequestBody UpdateUserStatusRequest request
    ) {
        UserDto result = userAdminService.updateStatus(userCode, request, actorCode);
        return ResponseEntity.ok(ApiResponse.ok(
                result.active() ? "Đã mở khóa tài khoản " + userCode : "Đã khóa tài khoản " + userCode, result));
    }

    @PatchMapping("/{userCode}/approval")
    public ResponseEntity<ApiResponse<UserDto>> reviewShipper(
            @PathVariable String userCode,
            @Valid @RequestBody ShipperApprovalRequest request
    ) {
        UserDto result = userAdminService.reviewShipper(userCode, request);
        return ResponseEntity.ok(ApiResponse.ok(
                request.approved() ? "Đã duyệt hồ sơ tài xế " + userCode : "Đã từ chối hồ sơ tài xế " + userCode, result));
    }

    /** Nội bộ: Gateway kiểm tra token của tài khoản đã bị khóa (đường dẫn /internal/ bị chặn từ bên ngoài). */
    @GetMapping("/internal/{userCode}/access")
    public ResponseEntity<ApiResponse<UserAccessStatus>> accessStatus(@PathVariable String userCode) {
        return ResponseEntity.ok(ApiResponse.ok(userAdminService.accessStatus(userCode)));
    }

    /** Nội bộ: Notification Service lấy SĐT/email để gửi SMS/Email mô phỏng (UC32). */
    @GetMapping("/internal/{userCode}/contact")
    public ResponseEntity<ApiResponse<vn.ptit.spx.userservice.dto.AccountDtos.UserContact>> contact(@PathVariable String userCode) {
        return ResponseEntity.ok(ApiResponse.ok(userAdminService.contact(userCode)));
    }
}
