package vn.ptit.spx.orderservice.domain;

import org.springframework.http.HttpStatus;
import vn.ptit.spx.orderservice.exception.ApiException;

import java.util.List;

/**
 * Implements nationwide shipping fee calculation parameterised by {@link FeeRule}
 * (supporting runtime tariff updates via Admin UC28):
 * - Real road distance from OSRM (OpenStreetMap road network) between pickup and delivery locations
 * - Volumetric weight (gram) = ceil((L * W * H) / volumetricDivisor)
 * - Chargeable weight = max(actualWeightGram, volumetricWeightGram)
 * - Continuous, monotonically non-decreasing progressive distance tariff (zero drop across tier boundaries):
 *   + Tier 0 (0 .. baseDistanceKm): 0đ
 *   + Tier 1 (baseDistanceKm .. 12 km, inner-city): ceil(d - baseDistanceKm) * distanceStepFee (5.000đ/km)
 *   + Tier 2 (12 .. 50 km, suburban / adjacent province): tier1Max + ceil(d - 12) * 1.000đ/km
 *   + Tier 3 (50 .. 300 km, intra-region): tier2Max + ceil((d - 50) * 100 / 1000) * 1.000đ
 *   + Tier 4 (> 300 km, cross-country): tier3Max + ceil((d - 300) * 30 / 1000) * 1.000đ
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
            String routeType,
            String routeTypeLabel,
            int feeConfigVersion,
            /** Điều shop cần kiểm tra lại, vd. địa chỉ không thuộc khu vực đã chọn. */
            List<String> warnings
    ) {
        public FeeCalculationResult withWarnings(List<String> newWarnings) {
            return new FeeCalculationResult(distanceKm, actualWeightGram, volumetricWeightGram, chargeableWeightGram,
                    baseFee, distanceSurcharge, weightSurcharge, surchargeFee, shippingFee, originHubCode,
                    destinationHubCode, routeType, routeTypeLabel, feeConfigVersion, List.copyOf(newWarnings));
        }
    }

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
        return calculate(senderDistrict, receiverDistrict, actualWeightGram, weightKg, lengthCm, widthCm, heightCm, rule, null);
    }

    public static FeeCalculationResult calculate(
            String senderDistrict,
            String receiverDistrict,
            Integer actualWeightGram,
            Double weightKg,
            Double lengthCm,
            Double widthCm,
            Double heightCm,
            FeeRule rule,
            Double osrmRoadDistanceKm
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

        double distanceKm = (osrmRoadDistanceKm != null && osrmRoadDistanceKm >= 0)
                ? Math.round(osrmRoadDistanceKm * 100.0) / 100.0
                : LocationCatalog.osrmRoadDistanceKm(origin, dest);
        String routeType = LocationCatalog.classifyRoute(origin, dest);
        String routeTypeLabel = LocationCatalog.routeLabel(routeType);

        int volumetricWeightGram = (int) Math.ceil((l * w * h) / rule.volumetricDivisor());
        int chargeableWeightGram = Math.max(resolvedWeightGram, volumetricWeightGram);

        double tier1CapKm = Math.max(12.0, rule.baseDistanceKm());
        long tier1Max = (long) Math.ceil(tier1CapKm - rule.baseDistanceKm()) * rule.distanceStepFee();
        long tier2Max = tier1Max + Math.round(Math.max(0.0, 50.0 - tier1CapKm)) * 1_000L;
        long tier3Max = tier2Max + 25_000L; // (300 - 50) * 100đ = 25.000đ

        long distanceSurcharge;
        if (distanceKm <= rule.baseDistanceKm()) {
            distanceSurcharge = 0L;
        } else if (distanceKm <= tier1CapKm) {
            distanceSurcharge = (long) Math.ceil(distanceKm - rule.baseDistanceKm()) * rule.distanceStepFee();
        } else if (distanceKm <= 50.0) {
            distanceSurcharge = tier1Max + (long) Math.ceil(distanceKm - tier1CapKm) * 1_000L;
        } else if (distanceKm <= 300.0) {
            long extra = Math.round((distanceKm - 50.0) * 100.0);
            distanceSurcharge = tier2Max + ((extra + 999L) / 1000L) * 1000L;
        } else {
            long extra = Math.round((distanceKm - 300.0) * 30.0);
            distanceSurcharge = tier3Max + ((extra + 999L) / 1000L) * 1000L;
        }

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
                routeType,
                routeTypeLabel,
                rule.version(),
                List.of()
        );
    }
}
