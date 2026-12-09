package vn.ptit.spx.orderservice.entity;

import jakarta.persistence.*;
import java.time.Instant;

/** UC13 + UC27: Khiếu nại / yêu cầu bồi thường của Shop và kết quả xử lý của Admin. */
@Entity
@Table(name = "complaints")
public class Complaint {

    public static final String OPEN = "OPEN";
    public static final String IN_REVIEW = "IN_REVIEW";
    public static final String COMPENSATED = "RESOLVED_COMPENSATED";
    public static final String REJECTED = "RESOLVED_REJECTED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "complaint_code", nullable = false, unique = true, length = 32)
    private String complaintCode;

    @Column(name = "tracking_code", nullable = false, length = 32)
    private String trackingCode;

    @Column(name = "customer_code", nullable = false, length = 32)
    private String customerCode;

    /** LOST | DAMAGED | LATE | COD_ISSUE | OTHER */
    @Column(name = "complaint_type", nullable = false, length = 16)
    private String complaintType;

    @Column(name = "description", nullable = false, length = 1000)
    private String description;

    @Column(name = "requested_amount", nullable = false)
    private Long requestedAmount;

    @Column(name = "max_compensation", nullable = false)
    private Long maxCompensation;

    @Column(name = "status", nullable = false, length = 24)
    private String status;

    @Column(name = "compensation_amount")
    private Long compensationAmount;

    @Column(name = "resolution_note", length = 1000)
    private String resolutionNote;

    @Column(name = "handled_by", length = 32)
    private String handledBy;

    /** Kết toán (UC29) đã cộng khoản bồi thường này cho Shop. */
    @Column(name = "settlement_code", length = 40)
    private String settlementCode;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        if (createdAt == null) createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() { updatedAt = Instant.now(); }

    public boolean isOpen() { return OPEN.equals(status) || IN_REVIEW.equals(status); }

    public Long getId() { return id; }
    public String getComplaintCode() { return complaintCode; }
    public void setComplaintCode(String complaintCode) { this.complaintCode = complaintCode; }
    public String getTrackingCode() { return trackingCode; }
    public void setTrackingCode(String trackingCode) { this.trackingCode = trackingCode; }
    public String getCustomerCode() { return customerCode; }
    public void setCustomerCode(String customerCode) { this.customerCode = customerCode; }
    public String getComplaintType() { return complaintType; }
    public void setComplaintType(String complaintType) { this.complaintType = complaintType; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public Long getRequestedAmount() { return requestedAmount; }
    public void setRequestedAmount(Long requestedAmount) { this.requestedAmount = requestedAmount; }
    public Long getMaxCompensation() { return maxCompensation; }
    public void setMaxCompensation(Long maxCompensation) { this.maxCompensation = maxCompensation; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Long getCompensationAmount() { return compensationAmount; }
    public void setCompensationAmount(Long compensationAmount) { this.compensationAmount = compensationAmount; }
    public String getResolutionNote() { return resolutionNote; }
    public void setResolutionNote(String resolutionNote) { this.resolutionNote = resolutionNote; }
    public String getHandledBy() { return handledBy; }
    public void setHandledBy(String handledBy) { this.handledBy = handledBy; }
    public String getSettlementCode() { return settlementCode; }
    public void setSettlementCode(String settlementCode) { this.settlementCode = settlementCode; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Instant getResolvedAt() { return resolvedAt; }
    public void setResolvedAt(Instant resolvedAt) { this.resolvedAt = resolvedAt; }
}
