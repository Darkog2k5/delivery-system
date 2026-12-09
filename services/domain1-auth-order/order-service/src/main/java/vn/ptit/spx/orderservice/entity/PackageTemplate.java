package vn.ptit.spx.orderservice.entity;

import jakarta.persistence.*;
import java.time.Instant;

/** UC07: Mẫu kiện hàng hay gửi của Shop (dùng nhanh khi tạo đơn / tạo đơn hàng loạt từ CSV). */
@Entity
@Table(name = "package_templates",
        uniqueConstraints = @UniqueConstraint(name = "uk_template_customer_name", columnNames = {"customer_code", "name"}))
public class PackageTemplate {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "customer_code", nullable = false, length = 32)
    private String customerCode;

    @Column(name = "name", nullable = false, length = 60)
    private String name;

    @Column(name = "item_name", nullable = false, length = 200)
    private String itemName;

    @Column(name = "weight_gram", nullable = false)
    private Integer weightGram;

    @Column(name = "length_cm", nullable = false)
    private Double lengthCm;

    @Column(name = "width_cm", nullable = false)
    private Double widthCm;

    @Column(name = "height_cm", nullable = false)
    private Double heightCm;

    @Column(name = "cod_amount")
    private Long codAmount;

    @Column(name = "note", length = 255)
    private String note;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() { if (createdAt == null) createdAt = Instant.now(); }

    public Long getId() { return id; }
    public String getCustomerCode() { return customerCode; }
    public void setCustomerCode(String customerCode) { this.customerCode = customerCode; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getItemName() { return itemName; }
    public void setItemName(String itemName) { this.itemName = itemName; }
    public Integer getWeightGram() { return weightGram; }
    public void setWeightGram(Integer weightGram) { this.weightGram = weightGram; }
    public Double getLengthCm() { return lengthCm; }
    public void setLengthCm(Double lengthCm) { this.lengthCm = lengthCm; }
    public Double getWidthCm() { return widthCm; }
    public void setWidthCm(Double widthCm) { this.widthCm = widthCm; }
    public Double getHeightCm() { return heightCm; }
    public void setHeightCm(Double heightCm) { this.heightCm = heightCm; }
    public Long getCodAmount() { return codAmount; }
    public void setCodAmount(Long codAmount) { this.codAmount = codAmount; }
    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }
    public Instant getCreatedAt() { return createdAt; }
}
