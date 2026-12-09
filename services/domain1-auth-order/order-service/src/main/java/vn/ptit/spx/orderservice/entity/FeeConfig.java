package vn.ptit.spx.orderservice.entity;

import jakarta.persistence.*;
import java.time.Instant;

/** UC28: Mỗi lần Admin đổi biểu phí tạo một phiên bản mới; phiên bản lớn nhất là biểu phí đang áp dụng. */
@Entity
@Table(name = "fee_configs")
public class FeeConfig {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "version", nullable = false, unique = true)
    private Integer version;

    @Column(name = "base_fee", nullable = false)
    private Long baseFee;

    @Column(name = "base_distance_km", nullable = false)
    private Double baseDistanceKm;

    @Column(name = "distance_step_fee", nullable = false)
    private Long distanceStepFee;

    @Column(name = "base_weight_gram", nullable = false)
    private Integer baseWeightGram;

    @Column(name = "weight_step_gram", nullable = false)
    private Integer weightStepGram;

    @Column(name = "weight_step_fee", nullable = false)
    private Long weightStepFee;

    @Column(name = "volumetric_divisor", nullable = false)
    private Double volumetricDivisor;

    @Column(name = "surcharge_percent", nullable = false)
    private Double surchargePercent;

    @Column(name = "note", length = 255)
    private String note;

    @Column(name = "created_by", length = 32)
    private String createdBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() { if (createdAt == null) createdAt = Instant.now(); }

    public Long getId() { return id; }
    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }
    public Long getBaseFee() { return baseFee; }
    public void setBaseFee(Long baseFee) { this.baseFee = baseFee; }
    public Double getBaseDistanceKm() { return baseDistanceKm; }
    public void setBaseDistanceKm(Double baseDistanceKm) { this.baseDistanceKm = baseDistanceKm; }
    public Long getDistanceStepFee() { return distanceStepFee; }
    public void setDistanceStepFee(Long distanceStepFee) { this.distanceStepFee = distanceStepFee; }
    public Integer getBaseWeightGram() { return baseWeightGram; }
    public void setBaseWeightGram(Integer baseWeightGram) { this.baseWeightGram = baseWeightGram; }
    public Integer getWeightStepGram() { return weightStepGram; }
    public void setWeightStepGram(Integer weightStepGram) { this.weightStepGram = weightStepGram; }
    public Long getWeightStepFee() { return weightStepFee; }
    public void setWeightStepFee(Long weightStepFee) { this.weightStepFee = weightStepFee; }
    public Double getVolumetricDivisor() { return volumetricDivisor; }
    public void setVolumetricDivisor(Double volumetricDivisor) { this.volumetricDivisor = volumetricDivisor; }
    public Double getSurchargePercent() { return surchargePercent; }
    public void setSurchargePercent(Double surchargePercent) { this.surchargePercent = surchargePercent; }
    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }
    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }
    public Instant getCreatedAt() { return createdAt; }
}
