package vn.ptit.spx.userservice.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import vn.ptit.spx.userservice.entity.Address;

/** DTO cho UC03 (Quên mật khẩu), UC04 (Hồ sơ), UC05 (Sổ địa chỉ), UC24 (Quản trị người dùng). */
public final class AccountDtos {

    private AccountDtos() {}

    // ---------------- UC03 ----------------
    public record ForgotPasswordRequest(
            @NotBlank(message = "Vui lòng nhập số điện thoại hoặc mã tài khoản")
            String identifier
    ) {}

    /**
     * demoOtp chỉ có giá trị khi bật chế độ demo (auth.otp.expose-in-response=true) vì hệ thống
     * chưa tích hợp nhà cung cấp SMS thật; ở môi trường thật trường này luôn null.
     */
    public record ForgotPasswordResponse(
            String maskedPhone,
            String deliveryChannel,
            long expiresInSeconds,
            int maxAttempts,
            String demoOtp
    ) {}

    public record ResetPasswordRequest(
            @NotBlank(message = "Vui lòng nhập số điện thoại hoặc mã tài khoản")
            String identifier,
            @NotBlank(message = "Vui lòng nhập mã OTP")
            @Pattern(regexp = "^\\d{6}$", message = "Mã OTP gồm đúng 6 chữ số")
            String otp,
            @NotBlank(message = "Mật khẩu mới không được để trống")
            @Size(min = 6, max = 64, message = "Mật khẩu mới phải từ 6 đến 64 ký tự")
            String newPassword
    ) {}

    // ---------------- UC04 ----------------
    public record UpdateProfileRequest(
            @NotBlank(message = "Họ tên không được để trống")
            @Size(min = 2, max = 120, message = "Họ tên phải từ 2 đến 120 ký tự")
            String fullName,
            @Email(message = "Email không đúng định dạng")
            @Size(max = 120, message = "Email tối đa 120 ký tự")
            String email,
            @Size(max = 255, message = "Địa chỉ tối đa 255 ký tự")
            String defaultAddress
    ) {}

    public record ChangePasswordRequest(
            @NotBlank(message = "Vui lòng nhập mật khẩu hiện tại")
            String currentPassword,
            @NotBlank(message = "Mật khẩu mới không được để trống")
            @Size(min = 6, max = 64, message = "Mật khẩu mới phải từ 6 đến 64 ký tự")
            String newPassword
    ) {}

    // ---------------- UC05 ----------------
    public record AddressRequest(
            @NotBlank(message = "Loại địa chỉ không được để trống (PICKUP hoặc DELIVERY)")
            @Pattern(regexp = "^(PICKUP|DELIVERY)$", message = "Loại địa chỉ chỉ nhận PICKUP hoặc DELIVERY")
            String addressType,
            @NotBlank(message = "Tên gợi nhớ không được để trống")
            @Size(max = 60, message = "Tên gợi nhớ tối đa 60 ký tự")
            String label,
            @NotBlank(message = "Tên liên hệ không được để trống")
            @Size(max = 120, message = "Tên liên hệ tối đa 120 ký tự")
            String contactName,
            @NotBlank(message = "Số điện thoại liên hệ không được để trống")
            @Pattern(regexp = "^0\\d{9,10}$", message = "Số điện thoại phải bắt đầu bằng 0 và gồm 10-11 chữ số")
            String contactPhone,
            @NotBlank(message = "Địa chỉ chi tiết không được để trống")
            @Size(max = 255, message = "Địa chỉ chi tiết tối đa 255 ký tự")
            String addressLine,
            @NotBlank(message = "Quận/Huyện không được để trống")
            @Size(max = 80, message = "Quận/Huyện tối đa 80 ký tự")
            String district,
            Boolean isDefault
    ) {}

    public record AddressDto(
            Long id,
            String addressType,
            String label,
            String contactName,
            String contactPhone,
            String addressLine,
            String district,
            boolean isDefault
    ) {
        public static AddressDto from(Address a) {
            return new AddressDto(a.getId(), a.getAddressType(), a.getLabel(), a.getContactName(),
                    a.getContactPhone(), a.getAddressLine(), a.getDistrict(), a.isDefault());
        }
    }

    // ---------------- UC24 ----------------
    public record UpdateUserStatusRequest(
            @NotNull(message = "Vui lòng chọn trạng thái active (true/false)")
            Boolean active,
            @Size(max = 255, message = "Lý do tối đa 255 ký tự")
            String reason
    ) {}

    public record ShipperApprovalRequest(
            @NotNull(message = "Vui lòng chọn duyệt (true) hoặc từ chối (false)")
            Boolean approved,
            @Size(max = 255, message = "Ghi chú tối đa 255 ký tự")
            String note,
            @Size(max = 32, message = "Mã Hub tối đa 32 ký tự")
            String hubCode
    ) {}

    /** Trả về cho API Gateway (nội bộ) để chặn token của tài khoản đã bị khóa. */
    public record UserAccessStatus(String userCode, boolean active, String approvalStatus) {}

    /** UC32: liên hệ dùng cho kênh SMS/Email của Notification (nội bộ). */
    public record UserContact(String userCode, String fullName, String phone, String email, String role) {}
}
