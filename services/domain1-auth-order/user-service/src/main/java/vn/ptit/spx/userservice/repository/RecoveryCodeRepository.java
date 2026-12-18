package vn.ptit.spx.userservice.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.ptit.spx.userservice.entity.RecoveryCode;

import java.util.List;

public interface RecoveryCodeRepository extends JpaRepository<RecoveryCode, Long> {

    List<RecoveryCode> findByUserId(Long userId);

    List<RecoveryCode> findByUserIdAndUsedAtIsNull(Long userId);

    void deleteByUserId(Long userId);
}
