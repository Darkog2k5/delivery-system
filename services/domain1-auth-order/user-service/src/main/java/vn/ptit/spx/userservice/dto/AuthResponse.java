package vn.ptit.spx.userservice.dto;

import java.util.List;

/**
 * @param recoveryCodes bộ mã khôi phục mật khẩu – chỉ có ngay sau khi đăng ký (hiển thị một lần), các trường hợp khác là null
 */
public record AuthResponse(
        String accessToken,
        String tokenType,
        long expiresInMs,
        UserDto user,
        List<String> recoveryCodes
) {
    public AuthResponse(String accessToken, String tokenType, long expiresInMs, UserDto user) {
        this(accessToken, tokenType, expiresInMs, user, null);
    }
}
