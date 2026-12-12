package vn.ptit.spx.userservice.entity;

import jakarta.persistence.*;
import java.time.Instant;

/** UC05: Một mục trong sổ địa chỉ lấy hàng (PICKUP) hoặc giao hàng (DELIVERY) của người dùng. */
@Entity
@Table(name = "user_addresses", indexes = @Index(name = "idx_address_owner", columnList = "owner_code"))
public class Address {

    public static final String TYPE_PICKUP = "PICKUP";
    public static final String TYPE_DELIVERY = "DELIVERY";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "owner_code", nullable = false, length = 32)
    private String ownerCode;

    @Column(name = "address_type", nullable = false, length = 16)
    private String addressType;

    @Column(name = "label", nullable = false, length = 60)
    private String label;

    @Column(name = "contact_name", nullable = false, length = 120)
    private String contactName;

    @Column(name = "contact_phone", nullable = false, length = 20)
    private String contactPhone;

    @Column(name = "address_line", nullable = false, length = 255)
    private String addressLine;

    @Column(name = "district", nullable = false, length = 80)
    private String district;

    @Column(name = "is_default", nullable = false)
    private boolean isDefault = false;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
    }

    public Long getId() { return id; }
    public String getOwnerCode() { return ownerCode; }
    public void setOwnerCode(String ownerCode) { this.ownerCode = ownerCode; }
    public String getAddressType() { return addressType; }
    public void setAddressType(String addressType) { this.addressType = addressType; }
    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }
    public String getContactName() { return contactName; }
    public void setContactName(String contactName) { this.contactName = contactName; }
    public String getContactPhone() { return contactPhone; }
    public void setContactPhone(String contactPhone) { this.contactPhone = contactPhone; }
    public String getAddressLine() { return addressLine; }
    public void setAddressLine(String addressLine) { this.addressLine = addressLine; }
    public String getDistrict() { return district; }
    public void setDistrict(String district) { this.district = district; }
    public boolean isDefault() { return isDefault; }
    public void setDefault(boolean aDefault) { isDefault = aDefault; }
    public Instant getCreatedAt() { return createdAt; }
}
