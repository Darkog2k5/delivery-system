package vn.ptit.spx.userservice.entity;

import jakarta.persistence.*;

import java.time.Instant;

/** Đếm số lần nhập sai mã khôi phục của một tài khoản và thời điểm hết khóa tạm. */
@Entity
@Table(name = "recovery_guards")
public class RecoveryGuard {

    @Id
    @Column(name = "user_id")
    private Long userId;

    @Column(name = "failed_attempts", nullable = false)
    private int failedAttempts = 0;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    protected RecoveryGuard() {
    }

    public RecoveryGuard(Long userId) {
        this.userId = userId;
    }

    public Long getUserId() { return userId; }
    public int getFailedAttempts() { return failedAttempts; }
    public void setFailedAttempts(int failedAttempts) { this.failedAttempts = failedAttempts; }
    public Instant getLockedUntil() { return lockedUntil; }
    public void setLockedUntil(Instant lockedUntil) { this.lockedUntil = lockedUntil; }
}
