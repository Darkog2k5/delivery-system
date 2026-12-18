package vn.ptit.spx.userservice.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.ptit.spx.userservice.entity.RecoveryGuard;

public interface RecoveryGuardRepository extends JpaRepository<RecoveryGuard, Long> {
}
