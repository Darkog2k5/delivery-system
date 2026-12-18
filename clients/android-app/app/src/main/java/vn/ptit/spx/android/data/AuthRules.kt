package vn.ptit.spx.android.data

/** Kết quả xử lý phản hồi đăng nhập / đăng ký của ứng dụng tài xế. */
sealed class AuthOutcome {
    data class LoggedIn(val token: String, val user: UserDto) : AuthOutcome()

    /** UC24: tài xế mới đăng ký phải chờ Admin duyệt, server không cấp token. */
    data class PendingApproval(val message: String) : AuthOutcome()

    /** Tài khoản Shop/Admin: ứng dụng Android chỉ dành cho tài xế. */
    data class WrongRole(val message: String) : AuthOutcome()

    data class Failed(val message: String) : AuthOutcome()
}

object AuthRules {
    const val SHIPPER_ROLE = "ROLE_SHIPPER"
    const val MIN_PASSWORD = 6
    const val MAX_PASSWORD = 64

    fun evaluate(
        isSuccessful: Boolean,
        data: AuthData?,
        serverMessage: String?,
        errorMessage: String
    ): AuthOutcome {
        if (!isSuccessful || data == null) return AuthOutcome.Failed(errorMessage)
        val user = data.user
        if (user.role != SHIPPER_ROLE) {
            return AuthOutcome.WrongRole(
                "Ứng dụng này dành cho tài xế. Tài khoản ${roleLabel(user.role)} vui lòng dùng Web Portal."
            )
        }
        val token = data.accessToken
        if (token.isNullOrBlank()) {
            return AuthOutcome.PendingApproval(
                serverMessage?.takeIf { it.isNotBlank() }
                    ?: "Đăng ký thành công. Hồ sơ tài xế đang chờ Quản trị viên duyệt"
            )
        }
        return AuthOutcome.LoggedIn(token, user)
    }

    fun roleLabel(role: String?): String = when (role) {
        "ROLE_ADMIN" -> "Quản trị viên"
        "ROLE_CUSTOMER" -> "Shop"
        SHIPPER_ROLE -> "Tài xế"
        else -> role ?: "không xác định"
    }

    /** Kiểm tra tại máy trước khi gọi API (cùng quy tắc với User Service). null = hợp lệ. */
    fun validateNewPassword(newPassword: String, confirm: String): String? = when {
        newPassword.length < MIN_PASSWORD || newPassword.length > MAX_PASSWORD ->
            "Mật khẩu mới phải từ $MIN_PASSWORD đến $MAX_PASSWORD ký tự"
        newPassword != confirm -> "Mật khẩu nhập lại không khớp"
        else -> null
    }

    fun validateOtp(otp: String): String? =
        if (Regex("^\\d{6}$").matches(otp.trim())) null else "Mã OTP gồm đúng 6 chữ số"

    /** Mã khôi phục: 8 chữ số, cho phép nhập "1234-5678" hoặc "1234 5678". */
    fun validateRecoveryCode(code: String): String? =
        if (code.filter(Char::isDigit).length == 8 && code.all { it.isDigit() || it == '-' || it == ' ' }) null
        else "Mã khôi phục gồm 8 chữ số, ví dụ 1234-5678"

    /** Tự chèn dấu gạch khi người dùng gõ: "12345678" -> "1234-5678". */
    fun formatRecoveryCode(input: String): String {
        val digits = input.filter(Char::isDigit).take(8)
        return if (digits.length > 4) digits.substring(0, 4) + "-" + digits.substring(4) else digits
    }

    fun validateRegister(fullName: String, phone: String, password: String): String? = when {
        fullName.trim().length < 2 -> "Vui lòng nhập họ tên (ít nhất 2 ký tự)"
        !Regex("^0\\d{9,10}$").matches(phone.trim()) -> "Số điện thoại phải bắt đầu bằng 0 và gồm 10-11 chữ số"
        password.length < MIN_PASSWORD -> "Mật khẩu tối thiểu $MIN_PASSWORD ký tự"
        else -> null
    }
}
