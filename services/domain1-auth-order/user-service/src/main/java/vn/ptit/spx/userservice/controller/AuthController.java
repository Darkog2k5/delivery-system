package vn.ptit.spx.userservice.controller;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import vn.ptit.spx.userservice.common.ApiResponse;
import vn.ptit.spx.userservice.dto.AuthResponse;
import vn.ptit.spx.userservice.dto.LoginRequest;
import vn.ptit.spx.userservice.dto.RegisterRequest;
import vn.ptit.spx.userservice.dto.UserDto;
import vn.ptit.spx.userservice.dto.AccountDtos.ForgotPasswordRequest;
import vn.ptit.spx.userservice.dto.AccountDtos.ForgotPasswordResponse;
import vn.ptit.spx.userservice.dto.AccountDtos.ResetPasswordRequest;
import vn.ptit.spx.userservice.dto.RecoveryDtos.RecoverPasswordRequest;
import vn.ptit.spx.userservice.dto.RecoveryDtos.RecoverPasswordResponse;
import vn.ptit.spx.userservice.exception.ApiException;
import vn.ptit.spx.userservice.service.AuthService;
import vn.ptit.spx.userservice.service.PasswordResetService;
import vn.ptit.spx.userservice.service.RecoveryCodeService;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final PasswordResetService passwordResetService;
    private final RecoveryCodeService recoveryCodeService;

    public AuthController(AuthService authService, PasswordResetService passwordResetService,
                          RecoveryCodeService recoveryCodeService) {
        this.authService = authService;
        this.passwordResetService = passwordResetService;
        this.recoveryCodeService = recoveryCodeService;
    }

    @PostMapping("/register")
    public ResponseEntity<ApiResponse<AuthResponse>> register(@Valid @RequestBody RegisterRequest request) {
        AuthResponse result = authService.register(request);
        String message = result.accessToken() == null
                ? "Đăng ký thành công. Hồ sơ tài xế đang chờ Quản trị viên duyệt"
                : "Đăng ký tài khoản thành công";
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.created(message, result));
    }

    /** Quên mật khẩu: dùng 1 mã khôi phục (cấp khi đăng ký / tạo lại trong Hồ sơ) để đặt mật khẩu mới. */
    @PostMapping("/recover")
    public ResponseEntity<ApiResponse<RecoverPasswordResponse>> recover(
            @Valid @RequestBody RecoverPasswordRequest request
    ) {
        RecoverPasswordResponse result = recoveryCodeService.recover(request);
        return ResponseEntity.ok(ApiResponse.ok(
                "Đặt lại mật khẩu thành công. Bạn còn " + result.remainingCodes() + " mã khôi phục chưa dùng", result));
    }

    /**
     * UC03 (dự phòng) bước 1: yêu cầu mã OTP khôi phục mật khẩu qua SMS.
     * Giao diện hiện dùng mã khôi phục; API OTP được giữ lại để có thể bật lại khi tích hợp nhà cung cấp SMS.
     */
    @PostMapping("/forgot-password")
    public ResponseEntity<ApiResponse<ForgotPasswordResponse>> forgotPassword(
            @Valid @RequestBody ForgotPasswordRequest request
    ) {
        ForgotPasswordResponse result = passwordResetService.requestOtp(request.identifier());
        return ResponseEntity.ok(ApiResponse.ok(
                "Đã gửi mã OTP tới số điện thoại " + result.maskedPhone(), result));
    }

    /** UC03 bước 2: xác thực OTP và đặt mật khẩu mới. */
    @PostMapping("/reset-password")
    public ResponseEntity<ApiResponse<Map<String, Boolean>>> resetPassword(
            @Valid @RequestBody ResetPasswordRequest request
    ) {
        passwordResetService.resetPassword(request);
        return ResponseEntity.ok(ApiResponse.ok(
                "Đặt lại mật khẩu thành công. Vui lòng đăng nhập bằng mật khẩu mới", Map.of("reset", true)));
    }

    @PostMapping("/login")
    public ResponseEntity<ApiResponse<AuthResponse>> login(@Valid @RequestBody LoginRequest request) {
        AuthResponse result = authService.login(request);
        return ResponseEntity.ok(ApiResponse.ok("Đăng nhập thành công", result));
    }

    @GetMapping("/me")
    public ResponseEntity<ApiResponse<UserDto>> me(
            @RequestHeader(value = "X-User-Code", required = false) String userCode
    ) {
        if (userCode == null || userCode.isBlank()) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Chưa xác thực người dùng", "ERR_UNAUTHORIZED");
        }
        return ResponseEntity.ok(ApiResponse.ok(authService.getProfileByCode(userCode)));
    }
}
