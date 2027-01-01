package vn.ptit.spx.orderservice.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;

/**
 * Kết quả đối chiếu dự báo với thực tế: mỗi vận đơn giao thành công có đúng một dòng.
 * Giữ cả đặc trưng của đơn để ETA Service học lại. Đơn mô phỏng chỉ nằm ở bảng này (không có trong orders)
 * nên không ảnh hưởng doanh thu, COD hay đối soát.
 */
@Entity
@Table(name = "eta_feedback")
public class EtaFeedback {

    public static final String SOURCE_ORDER = "ORDER";
    public static final String SOURCE_SIMULATED = "SIMULATED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tracking_code", nullable = false, unique = true, length = 32)
    private String trackingCode;

    @Column(name = "sender_district", nullable = false, length = 80)
    private String senderDistrict;

    @Column(name = "receiver_district", nullable = false, length = 80)
    private String receiverDistrict;

    @Column(name = "actual_weight_gram", nullable = false)
    private int actualWeightGram;

    @Column(name = "length_cm", nullable = false)
    private double lengthCm;

    @Column(name = "width_cm", nullable = false)
    private double widthCm;

    @Column(name = "height_cm", nullable = false)
    private double heightCm;

    @Column(name = "route_type", nullable = false, length = 32)
    private String routeType;

    @Column(name = "ordered_at", nullable = false)
    private Instant orderedAt;

    @Column(name = "delivered_at", nullable = false)
    private Instant deliveredAt;

    @Column(name = "actual_hours", nullable = false)
    private double actualHours;

    @Column(name = "estimated_from", nullable = false)
    private LocalDate estimatedFrom;

    @Column(name = "estimated_to", nullable = false)
    private LocalDate estimatedTo;

    /** MODEL = AI dự báo; FALLBACK = luật dự phòng khi ETA Service lỗi; UNKNOWN = đơn cũ chưa ghi nguồn. */
    @Column(name = "eta_source", nullable = false, length = 16)
    private String etaSource;

    /** ON_TIME | EARLY | LATE. */
    @Column(name = "outcome", nullable = false, length = 16)
    private String outcome;

    /** false = giao nhanh tới mức phi lý (đơn thử): vẫn ghi nhưng không tính tỷ lệ và không dùng để học. */
    @Column(name = "plausible", nullable = false)
    private boolean plausible;

    /** ORDER = đơn trong hệ thống; SIMULATED = đơn mô phỏng để trình diễn. */
    @Column(name = "data_source", nullable = false, length = 16)
    private String dataSource;

    protected EtaFeedback() {}

    public EtaFeedback(Order o, Instant deliveredAt, double actualHours, LocalDate from, LocalDate to,
                       String outcome, boolean plausible) {
        this.trackingCode = o.getTrackingCode();
        this.senderDistrict = o.getSenderDistrict();
        this.receiverDistrict = o.getReceiverDistrict();
        this.actualWeightGram = o.getActualWeightGram();
        this.lengthCm = o.getLengthCm();
        this.widthCm = o.getWidthCm();
        this.heightCm = o.getHeightCm();
        this.routeType = o.getRouteType();
        this.orderedAt = o.getCreatedAt();
        this.deliveredAt = deliveredAt;
        this.actualHours = actualHours;
        this.estimatedFrom = from;
        this.estimatedTo = to;
        this.etaSource = o.getEtaSource() != null ? o.getEtaSource() : "UNKNOWN";
        this.outcome = outcome;
        this.plausible = plausible;
        this.dataSource = SOURCE_ORDER;
    }

    public String getTrackingCode() { return trackingCode; }
    public String getSenderDistrict() { return senderDistrict; }
    public String getReceiverDistrict() { return receiverDistrict; }
    public int getActualWeightGram() { return actualWeightGram; }
    public double getLengthCm() { return lengthCm; }
    public double getWidthCm() { return widthCm; }
    public double getHeightCm() { return heightCm; }
    public String getRouteType() { return routeType; }
    public Instant getOrderedAt() { return orderedAt; }
    public Instant getDeliveredAt() { return deliveredAt; }
    public double getActualHours() { return actualHours; }
    public LocalDate getEstimatedFrom() { return estimatedFrom; }
    public LocalDate getEstimatedTo() { return estimatedTo; }
    public String getEtaSource() { return etaSource; }
    public String getOutcome() { return outcome; }
    public boolean isPlausible() { return plausible; }
    public String getDataSource() { return dataSource; }
}
