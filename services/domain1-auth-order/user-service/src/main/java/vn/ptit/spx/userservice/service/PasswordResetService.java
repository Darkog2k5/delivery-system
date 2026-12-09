package vn.ptit.spx.userservice.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.ptit.spx.userservice.dto.AccountDtos.ForgotPasswordResponse;
import vn.ptit.spx.userservice.dto.AccountDtos.ResetPasswordRequest;
import vn.ptit.spx.userservice.entity.PasswordResetToken;
import vn.ptit.spx.userservice.entity.User;
import vn.ptit.spx.userservice.exception.ApiException;
import vn.ptit.spx.userservice.repository.PasswordResetTokenRepository;
import vn.ptit.spx.userservice.repository.UserRepository;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;

/**
 * UC03: Quên mật khẩu / Khôi phục mật khẩu bằng mã OTP 6 chữ số.
 * <ul>
 *   <li>OTP chỉ được lưu dưới dạng băm BCrypt, hết hạn sau {@code auth.otp.ttl-seconds}.</li>
 *   <li>Nhập sai quá {@code auth.otp.max-attempts} lần thì mã bị vô hiệu hóa.</li>
 *   <li>Phải chờ {@code auth.otp.resend-cooldown-seconds} giữa 2 lần yêu cầu mã.</li>
 *   <li>Yêu cầu mã mới sẽ vô hiệu hóa các mã cũ chưa dùng.</li>
 * </ul>
 */
@Service
public class PasswordResetService {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final PasswordResetTokenRepository tokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;
    private final long ttlSeconds;
    private final int maxAttempts;
    private final long resendCooldownSeconds;
    private final boolean exposeOtpInResponse;

    public PasswordResetService(
            UserRepository userRepository,
            PasswordResetTokenRepository tokenRepository,
            PasswordEncoder passwordEncoder,
            Clock clock,
            @Value("${auth.otp.ttl-seconds:300}") long ttlSeconds,
            @Value("${auth.otp.max-attempts:5}") int maxAttempts,
            @Value("${auth.otp.resend-cooldown-seconds:60}") long resendCooldownSeconds,
            @Value("${auth.otp.expose-in-response:true}") boolean exposeOtpInResponse
    ) {
        this.userRepository = userRepository;
        this.tokenRepository = tokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
        this.ttlSeconds = ttlSeconds;
        this.maxAttempts = maxAttempts;
        this.resendCooldownSeconds = resendCooldownSeconds;
        this.exposeOtpInResponse = exposeOtpInResponse;
    }

    @Transactional
    public ForgotPasswordResponse requestOtp(String identifier) {
        User user = findUser(identifier);
        Instant now = clock.instant();

        tokenRepository.findFirstByUserIdAndConsumedFalseOrderByCreatedAtDesc(user.getId())
                .filter(t -> t.getCreatedAt().plusSeconds(resendCooldownSeconds).isAfter(now))
                .ifPresent(t -> {
                    long wait = Duration.between(now, t.getCreatedAt().plusSeconds(resendCooldownSeconds)).toSeconds() + 1;
                    throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,
                            "Vui lòng chờ " + wait + " giây trước khi yêu cầu mã OTP mới",
                            "ERR_OTP_TOO_FREQUENT");
                });

        // Mã mới thay thế toàn bộ mã cũ còn hiệu lực
        for (PasswordResetToken old : tokenRepository.findByUserIdAndConsumedFalse(user.getId())) {
            old.setConsumed(true);
            tokenRepository.save(old);
        }

        String otp = String.format("%06d", RANDOM.nextInt(1_000_000));
        PasswordResetToken token = new PasswordResetToken();
        token.setUserId(user.getId());
        token.setOtpHash(passwordEncoder.encode(otp));
        token.setCreatedAt(now);
        token.setExpiresAt(now.plusSeconds(ttlSeconds));
        tokenRepository.save(token);

        // Chưa tích hợp SMS thật (UC32): mô phỏng gửi SMS bằng log của dịch vụ
        log.info("[SMS-SIMULATED] Gửi OTP khôi phục mật khẩu tới {} cho tài khoản {}", mask(user.getPhone()), user.getUserCode());

        return new ForgotPasswordResponse(
                mask(user.getPhone()),
                "SMS (mô phỏng)",
                ttlSeconds,
                maxAttempts,
                exposeOtpInResponse ? otp : null
        );
    }

    /**
     * noRollbackFor: số lần nhập sai phải được lưu lại kể cả khi ném lỗi cho người dùng.
     */
    @Transactional(noRollbackFor = ApiException.class)
    public void resetPassword(ResetPasswordRequest req) {
        User user = findUser(req.identifier());
        Instant now = clock.instant();

        PasswordResetToken token = tokenRepository.findFirstByUserIdAndConsumedFalseOrderByCreatedAtDesc(user.getId())
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST,
                        "Không có mã OTP nào đang hiệu lực. Vui lòng yêu cầu mã mới",
                        "ERR_OTP_NOT_FOUND", "otp"));

        if (token.getExpiresAt().isBefore(now)) {
            token.setConsumed(true);
            tokenRepository.save(token);
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Mã OTP đã hết hạn. Vui lòng yêu cầu mã mới",
                    "ERR_OTP_EXPIRED", "otp");
        }

        if (!passwordEncoder.matches(req.otp(), token.getOtpHash())) {
            int attempts = token.getFailedAttempts() + 1;
            token.setFailedAttempts(attempts);
            if (attempts >= maxAttempts) {
                token.setConsumed(true);
                tokenRepository.save(token);
                throw new ApiException(HttpStatus.BAD_REQUEST,
                        "Bạn đã nhập sai OTP " + maxAttempts + " lần. Mã đã bị vô hiệu hóa, vui lòng yêu cầu mã mới",
                        "ERR_OTP_LOCKED", "otp");
            }
            tokenRepository.save(token);
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Mã OTP không đúng. Bạn còn " + (maxAttempts - attempts) + " lần thử",
                    "ERR_INVALID_OTP", "otp");
        }

        if (passwordEncoder.matches(req.newPassword(), user.getPasswordHash())) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Mật khẩu mới phải khác mật khẩu cũ",
                    "ERR_SAME_PASSWORD", "newPassword");
        }

        user.setPasswordHash(passwordEncoder.encode(req.newPassword()));
        userRepository.save(user);
        token.setConsumed(true);
        tokenRepository.save(token);
        log.info("Tài khoản {} đã đặt lại mật khẩu bằng OTP", user.getUserCode());
    }

    public Map<String, Object> policy() {
        return Map.of("ttlSeconds", ttlSeconds, "maxAttempts", maxAttempts, "resendCooldownSeconds", resendCooldownSeconds);
    }

    private User findUser(String identifier) {
        String id = identifier == null ? "" : identifier.trim();
        return userRepository.findByPhone(id)
                .or(() -> userRepository.findByUserCodeIgnoreCase(id))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                        "Không tìm thấy tài khoản với số điện thoại / mã tài khoản đã nhập",
                        "ERR_USER_NOT_FOUND", "identifier"));
    }

    static String mask(String phone) {
        if (phone == null || phone.length() < 4) return "***";
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 3);
    }
}
