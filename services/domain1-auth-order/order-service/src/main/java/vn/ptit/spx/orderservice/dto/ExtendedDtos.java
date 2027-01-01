package vn.ptit.spx.orderservice.dto;

import jakarta.validation.constraints.*;
import vn.ptit.spx.orderservice.entity.Complaint;
import vn.ptit.spx.orderservice.entity.EtaFeedback;
import vn.ptit.spx.orderservice.entity.FeeConfig;
import vn.ptit.spx.orderservice.entity.PackageTemplate;
import vn.ptit.spx.orderservice.entity.PaymentTransaction;
import vn.ptit.spx.orderservice.entity.Settlement;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** DTO cho các Use Case mở rộng của Order Service (UC07, UC12–14, UC27–30). */
public final class ExtendedDtos {

    private ExtendedDtos() {}

    // ------------------------------- UC14 -------------------------------
    public record RatingRequest(
            @NotNull(message = "Vui lòng chọn số sao đánh giá")
            @Min(value = 1, message = "Số sao tối thiểu là 1") @Max(value = 5, message = "Số sao tối đa là 5")
            Integer stars,
            @Size(max = 500, message = "Nhận xét tối đa 500 ký tự")
            String comment
    ) {}

    public record RecentRating(String trackingCode, String customerCode, int stars, String comment, Instant ratedAt) {}

    public record ShipperRatingSummary(
            String shipperCode,
            long ratingCount,
            double averageStars,
            Map<Integer, Long> distribution,
            List<RecentRating> recent
    ) {}

    // --------------------------- UC13 + UC27 ---------------------------
    public record CreateComplaintRequest(
            @NotBlank(message = "Vui lòng nhập mã vận đơn cần khiếu nại")
            String trackingCode,
            @NotBlank(message = "Vui lòng chọn loại khiếu nại")
            @Pattern(regexp = "LOST|DAMAGED|LATE|COD_ISSUE|OTHER", message = "Loại khiếu nại không hợp lệ")
            String complaintType,
            @NotBlank(message = "Vui lòng mô tả vấn đề")
            @Size(min = 10, max = 1000, message = "Mô tả khiếu nại từ 10 đến 1000 ký tự")
            String description,
            @Min(value = 0, message = "Số tiền yêu cầu bồi thường không được âm")
            Long requestedAmount
    ) {}

    public record ResolveComplaintRequest(
            @NotNull(message = "Vui lòng chọn chấp nhận hoặc từ chối bồi thường")
            Boolean approved,
            @Min(value = 0, message = "Số tiền bồi thường không được âm")
            Long compensationAmount,
            @Size(max = 1000, message = "Ghi chú tối đa 1000 ký tự")
            String note
    ) {}

    public record ComplaintDto(
            String complaintCode, String trackingCode, String customerCode, String complaintType,
            String description, long requestedAmount, long maxCompensation, String status,
            Long compensationAmount, String resolutionNote, String handledBy, String settlementCode,
            Instant createdAt, Instant updatedAt, Instant resolvedAt
    ) {
        public static ComplaintDto from(Complaint c) {
            return new ComplaintDto(c.getComplaintCode(), c.getTrackingCode(), c.getCustomerCode(), c.getComplaintType(),
                    c.getDescription(), c.getRequestedAmount(), c.getMaxCompensation(), c.getStatus(),
                    c.getCompensationAmount(), c.getResolutionNote(), c.getHandledBy(), c.getSettlementCode(),
                    c.getCreatedAt(), c.getUpdatedAt(), c.getResolvedAt());
        }
    }

    // ------------------------------- UC28 -------------------------------
    public record FeeConfigRequest(
            @NotNull @Min(value = 1000, message = "Cước cơ bản tối thiểu 1.000đ") @Max(value = 1_000_000, message = "Cước cơ bản tối đa 1.000.000đ")
            Long baseFee,
            @NotNull @DecimalMin(value = "0", message = "Quãng đường cơ bản không được âm") @DecimalMax(value = "50", message = "Quãng đường cơ bản tối đa 50km")
            Double baseDistanceKm,
            @NotNull @Min(value = 0, message = "Phí mỗi km không được âm") @Max(value = 100_000, message = "Phí mỗi km tối đa 100.000đ")
            Long distanceStepFee,
            @NotNull @Min(value = 0, message = "Khối lượng cơ bản không được âm") @Max(value = 50_000, message = "Khối lượng cơ bản tối đa 50kg")
            Integer baseWeightGram,
            @NotNull @Min(value = 50, message = "Bước khối lượng tối thiểu 50g") @Max(value = 10_000, message = "Bước khối lượng tối đa 10kg")
            Integer weightStepGram,
            @NotNull @Min(value = 0, message = "Phí mỗi bước khối lượng không được âm") @Max(value = 100_000, message = "Phí mỗi bước khối lượng tối đa 100.000đ")
            Long weightStepFee,
            @NotNull @DecimalMin(value = "1", message = "Hệ số quy đổi thể tích tối thiểu 1") @DecimalMax(value = "10", message = "Hệ số quy đổi thể tích tối đa 10")
            Double volumetricDivisor,
            @NotNull @DecimalMin(value = "0", message = "Phụ phí không được âm") @DecimalMax(value = "100", message = "Phụ phí tối đa 100%")
            Double surchargePercent,
            @NotBlank(message = "Vui lòng ghi lý do thay đổi biểu phí")
            @Size(max = 255)
            String note
    ) {}

    public record FeeConfigDto(
            int version, long baseFee, double baseDistanceKm, long distanceStepFee, int baseWeightGram,
            int weightStepGram, long weightStepFee, double volumetricDivisor, double surchargePercent,
            String note, String createdBy, Instant createdAt
    ) {
        public static FeeConfigDto from(FeeConfig c) {
            return new FeeConfigDto(c.getVersion(), c.getBaseFee(), c.getBaseDistanceKm(), c.getDistanceStepFee(),
                    c.getBaseWeightGram(), c.getWeightStepGram(), c.getWeightStepFee(), c.getVolumetricDivisor(),
                    c.getSurchargePercent(), c.getNote(), c.getCreatedBy(), c.getCreatedAt());
        }
    }

    // ------------------------------- UC07 -------------------------------
    public record TemplateRequest(
            @NotBlank(message = "Tên mẫu kiện hàng không được để trống") @Size(max = 60, message = "Tên mẫu tối đa 60 ký tự")
            String name,
            @NotBlank(message = "Tên hàng hóa không được để trống") @Size(max = 200)
            String itemName,
            @NotNull(message = "Khối lượng không được để trống")
            @Min(value = 1, message = "Khối lượng phải lớn hơn 0g") @Max(value = 50_000, message = "Khối lượng tối đa 50kg")
            Integer weightGram,
            @NotNull @DecimalMin(value = "1", message = "Chiều dài tối thiểu 1cm") @DecimalMax(value = "200", message = "Chiều dài tối đa 200cm")
            Double lengthCm,
            @NotNull @DecimalMin(value = "1", message = "Chiều rộng tối thiểu 1cm") @DecimalMax(value = "200", message = "Chiều rộng tối đa 200cm")
            Double widthCm,
            @NotNull @DecimalMin(value = "1", message = "Chiều cao tối thiểu 1cm") @DecimalMax(value = "200", message = "Chiều cao tối đa 200cm")
            Double heightCm,
            @Min(value = 0, message = "Tiền COD không được âm") @Max(value = 50_000_000, message = "Tiền COD tối đa 50.000.000đ")
            Long codAmount,
            @Size(max = 255)
            String note
    ) {}

    public record TemplateDto(Long id, String name, String itemName, int weightGram, double lengthCm, double widthCm,
                              double heightCm, Long codAmount, String note, Instant createdAt) {
        public static TemplateDto from(PackageTemplate t) {
            return new TemplateDto(t.getId(), t.getName(), t.getItemName(), t.getWeightGram(), t.getLengthCm(),
                    t.getWidthCm(), t.getHeightCm(), t.getCodAmount(), t.getNote(), t.getCreatedAt());
        }
    }

    public record BulkOrderRequest(
            @NotBlank(message = "Nội dung file CSV trống")
            String csvContent,
            @NotBlank(message = "Địa chỉ lấy hàng không được để trống")
            String senderAddress,
            @NotBlank(message = "Quận/Huyện lấy hàng không được để trống")
            String senderDistrict,
            String senderName,
            String senderPhone,
            Boolean dryRun
    ) {}

    public record BulkRowError(int row, String field, String message) {}

    public record BulkRowPreview(int row, String receiverName, String receiverPhone, String receiverDistrict,
                                 String itemName, int weightGram, long codAmount, long shippingFee, String template) {}

    public record BulkOrderResult(
            boolean dryRun, int totalRows, int validRows, List<BulkRowError> errors, List<BulkRowPreview> preview,
            long totalShippingFee, long totalCodAmount, List<OrderDto> created
    ) {}

    // ------------------------------- UC29 -------------------------------
    public record SettlementDto(
            String settlementCode, String customerCode, int orderCount, long totalCod, long totalShippingFee,
            long totalCompensation, long netAmount, String status, String transferRef, List<String> trackingCodes,
            String triggeredBy, Instant createdAt
    ) {
        public static SettlementDto from(Settlement s) {
            List<String> codes = s.getTrackingCodes() == null || s.getTrackingCodes().isBlank()
                    ? List.of() : Arrays.asList(s.getTrackingCodes().split(","));
            return new SettlementDto(s.getSettlementCode(), s.getCustomerCode(), s.getOrderCount(), s.getTotalCod(),
                    s.getTotalShippingFee(), s.getTotalCompensation(), s.getNetAmount(), s.getStatus(),
                    s.getTransferRef(), codes, s.getTriggeredBy(), s.getCreatedAt());
        }
    }

    // ------------------------------- UC30 -------------------------------
    public record CreatePaymentResponse(String txnRef, String trackingCode, long amount, Instant expiresAt, String paymentUrl) {}

    public record SandboxSignedParams(
            @NotBlank String txnRef,
            @NotNull Long amount,
            @NotNull Long expire,
            @NotBlank String secureHash
    ) {}

    public record SandboxPayRequest(
            @NotBlank String txnRef,
            @NotNull Long amount,
            @NotNull Long expire,
            @NotBlank String secureHash,
            @NotBlank(message = "Vui lòng nhập số thẻ") String cardNumber,
            @NotBlank(message = "Vui lòng nhập tên chủ thẻ") String cardHolder,
            @NotBlank(message = "Vui lòng nhập ngày phát hành thẻ") String issueDate,
            @NotBlank(message = "Vui lòng nhập mã OTP") String otp
    ) {}

    public record PaymentStatusDto(
            String txnRef, String trackingCode, long amount, String status, String responseCode, String message,
            String bankCode, String cardMasked, String gatewayTransactionNo, Instant createdAt, Instant expiresAt,
            Instant completedAt, String returnUrl
    ) {
        public static PaymentStatusDto from(PaymentTransaction t, String returnUrl) {
            return new PaymentStatusDto(t.getTxnRef(), t.getTrackingCode(), t.getAmount(), t.getStatus(),
                    t.getResponseCode(), t.getMessage(), t.getBankCode(), t.getCardMasked(), t.getGatewayTransactionNo(),
                    t.getCreatedAt(), t.getExpiresAt(), t.getCompletedAt(), returnUrl);
        }
    }

    // ------------------------------- Đối chiếu dự báo ETA với thực tế -------------------------------
    /** onTimeRate = null khi chưa có đơn nào để tính. */
    public record EtaAccuracyRow(String routeType, int total, long onTime, long early, long late, Double onTimeRate) {
        public static EtaAccuracyRow of(String routeType, List<EtaFeedback> rows) {
            long onTime = rows.stream().filter(f -> "ON_TIME".equals(f.getOutcome())).count();
            long early = rows.stream().filter(f -> "EARLY".equals(f.getOutcome())).count();
            return new EtaAccuracyRow(routeType, rows.size(), onTime, early, rows.size() - onTime - early,
                    rows.isEmpty() ? null : (double) onTime / rows.size());
        }
    }

    public record EtaFeedbackDto(String trackingCode, String routeType, LocalDate estimatedFrom, LocalDate estimatedTo,
                                 Instant deliveredAt, double actualHours, String outcome, String etaSource, boolean plausible) {
        public static EtaFeedbackDto from(EtaFeedback f) {
            return new EtaFeedbackDto(f.getTrackingCode(), f.getRouteType(), f.getEstimatedFrom(), f.getEstimatedTo(),
                    f.getDeliveredAt(), f.getActualHours(), f.getOutcome(), f.getEtaSource(), f.isPlausible());
        }
    }

    /**
     * @param excludedTestOrders đơn giao nhanh phi lý (đơn thử), không tính tỷ lệ
     * @param notFromModel       đơn hợp lệ nhưng khoảng ngày không do AI dự báo (dự phòng / dữ liệu cũ)
     * @param trainableOrders    đơn hợp lệ có thể dùng để học lại
     */
    public record EtaAccuracyReport(String source, EtaAccuracyRow overall, List<EtaAccuracyRow> byRoute,
                                    long excludedTestOrders, long notFromModel, long trainableOrders,
                                    List<EtaFeedbackDto> recent) {}
}
