package vn.ptit.spx.orderservice.service;

/** UC12: Vòng đời tiền thu hộ (COD) của một vận đơn. */
public final class CodStatus {
    /** Đơn không thu hộ. */
    public static final String NONE = "NONE";
    /** Chưa giao – tiền chưa thu. */
    public static final String PENDING = "PENDING";
    /** Đã giao – tài xế đang giữ tiền. */
    public static final String COLLECTED = "COLLECTED";
    /** Tài xế đã nộp, bưu cục xác nhận (UC22) – tiền đang ở công ty, chờ kết toán. */
    public static final String REMITTED = "REMITTED";
    /** Đã kết toán chuyển khoản cho Shop (UC29). */
    public static final String SETTLED = "SETTLED";

    private CodStatus() {}
}
