package vn.ptit.spx.orderservice.domain;

import org.springframework.http.HttpStatus;
import vn.ptit.spx.orderservice.exception.ApiException;

/**
 * Implements UC08 shipping fee calculation from Section 3.5.2, parameterised by a {@link FeeRule}
 * so that the tariff can be configured at runtime by the Admin (UC28):
 * - Haversine distance between pickup and delivery coordinates
 * - Volumetric weight (gram) = ceil((L * W * H) / volumetricDivisor)
 * - Chargeable weight = max(actualWeightGram, volumetricWeightGram)
 * - Fee = baseFee (<= baseDistanceKm, <= baseWeightGram)
 *       + ceil(max(0, distanceKm - baseDistanceKm)) * distanceStepFee
 *       + ceil(max(0, chargeableWeightGram - baseWeightGram) / weightStepGram) * weightStepFee
 *       + surchargePercent% của tổng trên (phụ phí cao điểm / lễ Tết), làm tròn tới 500đ
 */
public final class ShippingFeeCalculator {

    public static final long BASE_FEE = 15_000L;
    public static final long DISTANCE_STEP_FEE = 5_000L;
    public static final long WEIGHT_STEP_FEE = 2_500L;

    /** Biểu phí áp dụng khi tính cước. */
    public record FeeRule(
            int version,
            long baseFee,
            double baseDistanceKm,
            long distanceStepFee,
            int baseWeightGram,
            int weightStepGram,
            long weightStepFee,
            double volumetricDivisor,
            double surchargePercent
    ) {
        /** Biểu phí gốc của MVP (tương đương phiên bản cấu hình số 1). */
        public static final FeeRule DEFAULT = new FeeRule(1, BASE_FEE, 2.0, DISTANCE_STEP_FEE, 500, 500, WEIGHT_STEP_FEE, 5.0, 0.0);
    }

    public record FeeCalculationResult(
            double distanceKm,
            int actualWeightGram,
            int volumetricWeightGram,
            int chargeableWeightGram,
            long baseFee,
            long distanceSurcharge,
            long weightSurcharge,
            long surchargeFee,
            long shippingFee,
            String originHubCode,
            String destinationHubCode,
            int feeConfigVersion
    ) {}

    private ShippingFeeCalculator() {}

    public static FeeCalculationResult calculate(
            String senderDistrict,
            String receiverDistrict,
            Integer actualWeightGram,
            Double weightKg,
            Double lengthCm,
            Double widthCm,
            Double heightCm
    ) {
        return calculate(senderDistrict, receiverDistrict, actualWeightGram, weightKg, lengthCm, widthCm, heightCm, FeeRule.DEFAULT);
    }

    public static FeeCalculationResult calculate(
            String senderDistrict,
            String receiverDistrict,
            Integer actualWeightGram,
            Double weightKg,
            Double lengthCm,
            Double widthCm,
            Double heightCm,
            FeeRule rule
    ) {
        int resolvedWeightGram;
        if (actualWeightGram != null) {
            resolvedWeightGram = actualWeightGram;
        } else if (weightKg != null) {
            resolvedWeightGram = (int) Math.round(weightKg * 1000.0);
        } else {
            resolvedWeightGram = 0;
        }

        if (resolvedWeightGram <= 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Khối lượng kiện hàng không hợp lệ (Phải lớn hơn 0g)",
                    "ERR_INVALID_WEIGHT",
                    "packageWeight");
        }

        double l = lengthCm != null && lengthCm > 0 ? lengthCm : 10.0;
        double w = widthCm != null && widthCm > 0 ? widthCm : 10.0;
        double h = heightCm != null && heightCm > 0 ? heightCm : 10.0;

        LocationCatalog.DistrictLocation origin = LocationCatalog.resolveOrThrow(senderDistrict, "senderDistrict");
        LocationCatalog.DistrictLocation dest = LocationCatalog.resolveOrThrow(receiverDistrict, "receiverDistrict");

        double distanceKm = LocationCatalog.haversineKm(origin.lat(), origin.lng(), dest.lat(), dest.lng());
        int volumetricWeightGram = (int) Math.ceil((l * w * h) / rule.volumetricDivisor());
        int chargeableWeightGram = Math.max(resolvedWeightGram, volumetricWeightGram);

        long distanceSurcharge = distanceKm > rule.baseDistanceKm()
                ? (long) Math.ceil(distanceKm - rule.baseDistanceKm()) * rule.distanceStepFee()
                : 0L;
        long weightSurcharge = chargeableWeightGram > rule.baseWeightGram()
                ? (long) Math.ceil((chargeableWeightGram - rule.baseWeightGram()) / (double) rule.weightStepGram()) * rule.weightStepFee()
                : 0L;
        long subtotal = rule.baseFee() + distanceSurcharge + weightSurcharge;
        long surchargeFee = rule.surchargePercent() > 0
                ? Math.round(subtotal * rule.surchargePercent() / 100.0 / 500.0) * 500L
                : 0L;
        long totalFee = subtotal + surchargeFee;

        return new FeeCalculationResult(
                distanceKm,
                resolvedWeightGram,
                volumetricWeightGram,
                chargeableWeightGram,
                rule.baseFee(),
                distanceSurcharge,
                weightSurcharge,
                surchargeFee,
                totalFee,
                origin.hubCode(),
                dest.hubCode(),
                rule.version()
        );
    }
}
