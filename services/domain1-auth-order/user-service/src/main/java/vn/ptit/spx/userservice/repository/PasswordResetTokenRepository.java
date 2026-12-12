package vn.ptit.spx.userservice.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.ptit.spx.userservice.entity.PasswordResetToken;

import java.util.List;
import java.util.Optional;

public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetToken, Long> {
    Optional<PasswordResetToken> findFirstByUserIdAndConsumedFalseOrderByCreatedAtDesc(Long userId);
    List<PasswordResetToken> findByUserIdAndConsumedFalse(Long userId);
}
