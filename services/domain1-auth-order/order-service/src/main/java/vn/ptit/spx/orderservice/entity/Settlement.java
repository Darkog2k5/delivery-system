package vn.ptit.spx.orderservice.entity;

import jakarta.persistence.*;
import java.time.Instant;

/** UC29: Phiên kết toán COD cho một Shop (COD đã về công ty - cước chưa thanh toán + bồi thường). */
@Entity
@Table(name = "settlements")
public class Settlement {

    public static final String TRANSFERRED = "TRANSFERRED";
    public static final String NO_PAYOUT = "NO_PAYOUT";
    public static final String SHOP_DEBT = "SHOP_DEBT";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "settlement_code", nullable = false, unique = true, length = 40)
    private String settlementCode;

    @Column(name = "customer_code", nullable = false, length = 32)
    private String customerCode;

    @Column(name = "order_count", nullable = false)
    private Integer orderCount;

    @Column(name = "total_cod", nullable = false)
    private Long totalCod;

    @Column(name = "total_shipping_fee", nullable = false)
    private Long totalShippingFee;

    @Column(name = "total_compensation", nullable = false)
    private Long totalCompensation;

    @Column(name = "net_amount", nullable = false)
    private Long netAmount;

    @Column(name = "status", nullable = false, length = 16)
    private String status;

    /** Mã giao dịch chuyển khoản mô phỏng khi chi trả cho Shop. */
    @Column(name = "transfer_ref", length = 40)
    private String transferRef;

    @Column(name = "tracking_codes", nullable = false, columnDefinition = "TEXT")
    private String trackingCodes;

    @Column(name = "triggered_by", length = 32)
    private String triggeredBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() { if (createdAt == null) createdAt = Instant.now(); }

    public Long getId() { return id; }
    public String getSettlementCode() { return settlementCode; }
    public void setSettlementCode(String settlementCode) { this.settlementCode = settlementCode; }
    public String getCustomerCode() { return customerCode; }
    public void setCustomerCode(String customerCode) { this.customerCode = customerCode; }
    public Integer getOrderCount() { return orderCount; }
    public void setOrderCount(Integer orderCount) { this.orderCount = orderCount; }
    public Long getTotalCod() { return totalCod; }
    public void setTotalCod(Long totalCod) { this.totalCod = totalCod; }
    public Long getTotalShippingFee() { return totalShippingFee; }
    public void setTotalShippingFee(Long totalShippingFee) { this.totalShippingFee = totalShippingFee; }
    public Long getTotalCompensation() { return totalCompensation; }
    public void setTotalCompensation(Long totalCompensation) { this.totalCompensation = totalCompensation; }
    public Long getNetAmount() { return netAmount; }
    public void setNetAmount(Long netAmount) { this.netAmount = netAmount; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getTransferRef() { return transferRef; }
    public void setTransferRef(String transferRef) { this.transferRef = transferRef; }
    public String getTrackingCodes() { return trackingCodes; }
    public void setTrackingCodes(String trackingCodes) { this.trackingCodes = trackingCodes; }
    public String getTriggeredBy() { return triggeredBy; }
    public void setTriggeredBy(String triggeredBy) { this.triggeredBy = triggeredBy; }
    public Instant getCreatedAt() { return createdAt; }
}
