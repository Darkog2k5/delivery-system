package vn.ptit.spx.userservice.entity;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * Mã khôi phục mật khẩu do hệ thống sinh (8 mã / bộ, mỗi mã dùng một lần).
 * Chỉ lưu giá trị băm BCrypt; mã gốc chỉ hiển thị một lần khi vừa tạo.
 */
@Entity
@Table(name = "recovery_codes", indexes = @Index(name = "idx_recovery_user", columnList = "user_id"))
public class RecoveryCode {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "code_hash", nullable = false, length = 255)
    private String codeHash;

    /** null = chưa dùng */
    @Column(name = "used_at")
    private Instant usedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public Long getId() { return id; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getCodeHash() { return codeHash; }
    public void setCodeHash(String codeHash) { this.codeHash = codeHash; }
    public Instant getUsedAt() { return usedAt; }
    public void setUsedAt(Instant usedAt) { this.usedAt = usedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
