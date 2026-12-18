package vn.ptit.spx.userservice.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.ptit.spx.userservice.dto.RecoveryDtos.RecoverPasswordRequest;
import vn.ptit.spx.userservice.dto.RecoveryDtos.RecoverPasswordResponse;
import vn.ptit.spx.userservice.dto.RecoveryDtos.RecoveryCodesIssued;
import vn.ptit.spx.userservice.dto.RecoveryDtos.RecoveryCodesStatus;
import vn.ptit.spx.userservice.entity.RecoveryCode;
import vn.ptit.spx.userservice.entity.RecoveryGuard;
import vn.ptit.spx.userservice.entity.User;
import vn.ptit.spx.userservice.exception.ApiException;
import vn.ptit.spx.userservice.repository.RecoveryCodeRepository;
import vn.ptit.spx.userservice.repository.RecoveryGuardRepository;
import vn.ptit.spx.userservice.repository.UserRepository;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Khôi phục mật khẩu bằng mã khôi phục do hệ thống sinh (thay cho OTP qua SMS).
 * <ul>
 *   <li>Mỗi bộ gồm {@code auth.recovery.codes-per-set} mã 8 chữ số dạng {@code 1234-5678}, mỗi mã dùng một lần.</li>
 *   <li>Chỉ lưu băm BCrypt; mã gốc chỉ trả về một lần lúc tạo (đăng ký hoặc tạo lại bộ mới).</li>
 *   <li>Tạo bộ mới sẽ hủy toàn bộ mã của bộ cũ.</li>
 *   <li>Nhập sai {@code auth.recovery.max-attempts} lần liên tiếp thì khóa tạm {@code auth.recovery.lock-minutes} phút.</li>
 * </ul>
 */
@Service
public class RecoveryCodeService {

    private static final Logger log = LoggerFactory.getLogger(RecoveryCodeService.class);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final RecoveryCodeRepository codeRepository;
    private final RecoveryGuardRepository guardRepository;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;
    private final int codesPerSet;
    private final int maxAttempts;
    private final long lockMinutes;

    public RecoveryCodeService(
            UserRepository userRepository,
            RecoveryCodeRepository codeRepository,
            RecoveryGuardRepository guardRepository,
            PasswordEncoder passwordEncoder,
            Clock clock,
            @Value("${auth.recovery.codes-per-set:8}") int codesPerSet,
            @Value("${auth.recovery.max-attempts:5}") int maxAttempts,
            @Value("${auth.recovery.lock-minutes:15}") long lockMinutes
    ) {
        this.userRepository = userRepository;
        this.codeRepository = codeRepository;
        this.guardRepository = guardRepository;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
        this.codesPerSet = codesPerSet;
        this.maxAttempts = maxAttempts;
        this.lockMinutes = lockMinutes;
    }

    /** Sinh bộ mã mới cho tài khoản (hủy bộ cũ). Trả về mã gốc – chỉ hiển thị một lần. */
    @Transactional
    public RecoveryCodesIssued issue(User user) {
        Instant now = clock.instant();
        codeRepository.deleteByUserId(user.getId());
        codeRepository.flush();

        Set<String> codes = new LinkedHashSet<>();
        while (codes.size() < codesPerSet) {
            String digits = String.format("%08d", RANDOM.nextInt(100_000_000));
            codes.add(digits.substring(0, 4) + "-" + digits.substring(4));
        }
        List<RecoveryCode> rows = new ArrayList<>();
        for (String code : codes) {
            RecoveryCode row = new RecoveryCode();
            row.setUserId(user.getId());
            row.setCodeHash(passwordEncoder.encode(normalize(code)));
            row.setCreatedAt(now);
            rows.add(row);
        }
        codeRepository.saveAll(rows);
        guardRepository.deleteById(user.getId());
        log.info("Đã tạo bộ {} mã khôi phục mới cho tài khoản {}", codesPerSet, user.getUserCode());
        return new RecoveryCodesIssued(List.copyOf(codes), now);
    }

    @Transactional(readOnly = true)
    public RecoveryCodesStatus status(String userCode) {
        User user = requireUser(userCode);
        List<RecoveryCode> all = codeRepository.findByUserId(user.getId());
        int remaining = (int) all.stream().filter(c -> c.getUsedAt() == null).count();
        Instant generatedAt = all.stream().map(RecoveryCode::getCreatedAt)
                .max(Comparator.naturalOrder()).orElse(null);
        return new RecoveryCodesStatus(all.size(), remaining, generatedAt);
    }

    /** Người dùng đang đăng nhập tạo bộ mã mới (phải xác nhận mật khẩu hiện tại). */
    @Transactional
    public RecoveryCodesIssued regenerate(String userCode, String currentPassword) {
        User user = requireUser(userCode);
        if (currentPassword == null || !passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Mật khẩu hiện tại không đúng", "ERR_WRONG_PASSWORD", "currentPassword");
        }
        return issue(user);
    }

    /**
     * Quên mật khẩu: nhập 1 mã khôi phục còn hiệu lực để đặt mật khẩu mới.
     * noRollbackFor: số lần nhập sai phải được lưu lại kể cả khi ném lỗi.
     */
    @Transactional(noRollbackFor = ApiException.class)
    public RecoverPasswordResponse recover(RecoverPasswordRequest req) {
        User user = findUser(req.identifier());
        Instant now = clock.instant();

        RecoveryGuard guard = guardRepository.findById(user.getId()).orElseGet(() -> new RecoveryGuard(user.getId()));
        if (guard.getLockedUntil() != null && guard.getLockedUntil().isAfter(now)) {
            long minutes = Math.max(1, (Duration.between(now, guard.getLockedUntil()).toSeconds() + 59) / 60);
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,
                    "Bạn đã nhập sai mã khôi phục quá nhiều lần. Vui lòng thử lại sau " + minutes + " phút",
                    "ERR_RECOVERY_LOCKED", "recoveryCode");
        }

        String input = normalize(req.recoveryCode());
        if (input.length() != 8) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Mã khôi phục gồm 8 chữ số, ví dụ 1234-5678", "ERR_RECOVERY_CODE_FORMAT", "recoveryCode");
        }

        List<RecoveryCode> unused = codeRepository.findByUserIdAndUsedAtIsNull(user.getId());
        if (unused.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Tài khoản chưa có mã khôi phục còn hiệu lực. Vui lòng liên hệ Quản trị viên để được cấp lại mật khẩu",
                    "ERR_NO_RECOVERY_CODES", "recoveryCode");
        }

        RecoveryCode match = unused.stream()
                .filter(c -> passwordEncoder.matches(input, c.getCodeHash()))
                .findFirst()
                .orElse(null);
        if (match == null) {
            int attempts = guard.getFailedAttempts() + 1;
            if (attempts >= maxAttempts) {
                guard.setFailedAttempts(0);
                guard.setLockedUntil(now.plus(Duration.ofMinutes(lockMinutes)));
                guardRepository.save(guard);
                log.warn("Tài khoản {} bị khóa khôi phục {} phút do nhập sai mã {} lần", user.getUserCode(), lockMinutes, maxAttempts);
                throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,
                        "Bạn đã nhập sai mã khôi phục " + maxAttempts + " lần. Vui lòng thử lại sau " + lockMinutes + " phút",
                        "ERR_RECOVERY_LOCKED", "recoveryCode");
            }
            guard.setFailedAttempts(attempts);
            guard.setLockedUntil(null);
            guardRepository.save(guard);
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Mã khôi phục không đúng hoặc đã được sử dụng. Bạn còn " + (maxAttempts - attempts) + " lần thử",
                    "ERR_INVALID_RECOVERY_CODE", "recoveryCode");
        }

        if (passwordEncoder.matches(req.newPassword(), user.getPasswordHash())) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Mật khẩu mới phải khác mật khẩu cũ", "ERR_SAME_PASSWORD", "newPassword");
        }

        match.setUsedAt(now);
        codeRepository.save(match);
        guardRepository.findById(user.getId()).ifPresent(guardRepository::delete);
        user.setPasswordHash(passwordEncoder.encode(req.newPassword()));
        userRepository.save(user);

        int remaining = unused.size() - 1;
        log.info("Tài khoản {} đã đặt lại mật khẩu bằng mã khôi phục (còn {} mã)", user.getUserCode(), remaining);
        return new RecoverPasswordResponse(remaining);
    }

    /** "1234-5678" | "1234 5678" | "12345678" -> "12345678" */
    static String normalize(String code) {
        return code == null ? "" : code.replaceAll("[^0-9]", "");
    }

    private User findUser(String identifier) {
        String id = identifier == null ? "" : identifier.trim();
        return userRepository.findByPhone(id)
                .or(() -> userRepository.findByUserCodeIgnoreCase(id))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                        "Không tìm thấy tài khoản với số điện thoại / mã tài khoản đã nhập",
                        "ERR_USER_NOT_FOUND", "identifier"));
    }

    private User requireUser(String userCode) {
        if (userCode == null || userCode.isBlank()) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Chưa xác thực người dùng", "ERR_UNAUTHORIZED");
        }
        return userRepository.findByUserCodeIgnoreCase(userCode)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                        "Không tìm thấy người dùng", "ERR_USER_NOT_FOUND"));
    }
}
