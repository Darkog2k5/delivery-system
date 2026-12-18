package vn.ptit.spx.userservice.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

/** Khôi phục mật khẩu bằng mã khôi phục do hệ thống sinh. */
public final class RecoveryDtos {

    private RecoveryDtos() {
    }

    public record RecoverPasswordRequest(
            @NotBlank(message = "Vui lòng nhập số điện thoại hoặc mã tài khoản")
            String identifier,
            @NotBlank(message = "Vui lòng nhập mã khôi phục")
            String recoveryCode,
            @NotBlank(message = "Mật khẩu mới không được để trống")
            @Size(min = 6, max = 64, message = "Mật khẩu mới phải từ 6 đến 64 ký tự")
            String newPassword
    ) {}

    /** Kết quả sau khi đặt lại mật khẩu: còn bao nhiêu mã chưa dùng. */
    public record RecoverPasswordResponse(int remainingCodes) {}

    public record RegenerateCodesRequest(
            @NotBlank(message = "Vui lòng nhập mật khẩu hiện tại")
            String currentPassword
    ) {}

    /** Mã gốc chỉ xuất hiện trong phản hồi này, ngay khi vừa tạo. */
    public record RecoveryCodesIssued(List<String> codes, Instant generatedAt) {}

    public record RecoveryCodesStatus(int total, int remaining, Instant generatedAt) {}
}
