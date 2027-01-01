package vn.ptit.spx.orderservice.domain;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import vn.ptit.spx.orderservice.exception.ApiException;

import static org.junit.jupiter.api.Assertions.*;

class OrderDomainTests {

    @Test
    void calculatesShippingFeeWithOsrmRoadDistanceAndVolumetricWeight() {
        // TC-04: Quận 1 -> TP. Thủ Đức (đường bộ OSRM = 11.78 km), 2.5kg (2500g), 30x20x15 cm (volumetric = 1800g)
        // Base 15.000 + ceil(11.78 - 2.0) * 5.000 (50.000) + ceil((2500 - 500)/500) * 2.500 (10.000) = 75.000đ
        ShippingFeeCalculator.FeeCalculationResult result = ShippingFeeCalculator.calculate(
                "Quận 1", "TP. Thủ Đức", 2500, null, 30.0, 20.0, 15.0
        );
        assertEquals(1800, result.volumetricWeightGram());
        assertEquals(2500, result.chargeableWeightGram());
        assertEquals("INTRA_PROVINCE", result.routeType());
        assertEquals(11.78, result.distanceKm());
        assertEquals(75_000L, result.shippingFee());
    }

    @Test
    void calculatesNationwideCrossCountryRouteFeeReasonably() {
        ShippingFeeCalculator.FeeCalculationResult cross = ShippingFeeCalculator.calculate(
                "Quận 1", "Hoàn Kiếm - Hà Nội", 2000, null, 25.0, 20.0, 10.0
        );
        assertEquals("CROSS_COUNTRY", cross.routeType());
        assertTrue(cross.distanceKm() > 1400.0);
        assertTrue(cross.shippingFee() >= 80_000L && cross.shippingFee() <= 200_000L);
    }

    @Test
    void shippingFeeIsMonotonicallyNonDecreasingWithDistance() {
        double[] distances = {
                0.0, 1.0, 2.0, 2.01, 5.01, 11.78, 12.0, 12.01,
                29.99, 30.0, 30.89, 50.0, 50.01, 168.0, 300.0, 300.01, 850.0, 1493.32, 2000.0
        };
        long prevFee = 0L;
        for (double km : distances) {
            var res = ShippingFeeCalculator.calculate(
                    "Quận 1", "TP. Thủ Đức", 500, null, 10.0, 10.0, 10.0,
                    ShippingFeeCalculator.FeeRule.DEFAULT, km
            );
            assertTrue(res.shippingFee() >= prevFee,
                    "Cước tại " + km + " km (" + res.shippingFee() + ") không được thấp hơn mốc trước (" + prevFee + ")");
            prevFee = res.shippingFee();
        }
        // Kiểm chứng cụ thể trường hợp biên 30 km: 30.89 km phải >= 29.99 km (không tụt giá)
        var d2999 = ShippingFeeCalculator.calculate("Quận Phú Nhuận", "Bình Dương", 500, null, 10.0, 10.0, 10.0,
                ShippingFeeCalculator.FeeRule.DEFAULT, 29.99);
        var d3089 = ShippingFeeCalculator.calculate("Quận 1", "Bình Dương", 500, null, 10.0, 10.0, 10.0,
                ShippingFeeCalculator.FeeRule.DEFAULT, 30.89);
        assertTrue(d3089.shippingFee() >= d2999.shippingFee());
    }

    @Test
    void rejectsZeroWeightWithErrInvalidWeight() {
        ApiException ex = assertThrows(ApiException.class, () ->
                ShippingFeeCalculator.calculate("Quận 1", "Quận 3", 0, null, 10.0, 10.0, 10.0));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatus());
        assertEquals("ERR_INVALID_WEIGHT", ex.getErrorCode());
    }

    @Test
    void stateMachineBlocksSkipTransitionCreatedToDelivered() {
        // TC-12: CREATED -> DELIVERED must fail with 400 Bad Request
        ApiException ex = assertThrows(ApiException.class, () ->
                WaybillStateMachine.validateTransition(WaybillStateMachine.CREATED, WaybillStateMachine.DELIVERED, 0));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatus());
        assertEquals("ERR_INVALID_STATE_TRANSITION", ex.getErrorCode());
    }

    @Test
    void stateMachineAllowsValidSequence() {
        assertDoesNotThrow(() -> WaybillStateMachine.validateTransition("CREATED", "WAITING_FOR_PICKUP", 0));
        assertDoesNotThrow(() -> WaybillStateMachine.validateTransition("WAITING_FOR_PICKUP", "PICKED_UP", 0));
        assertDoesNotThrow(() -> WaybillStateMachine.validateTransition("PICKED_UP", "IN_TRANSIT", 0));
        assertDoesNotThrow(() -> WaybillStateMachine.validateTransition("IN_TRANSIT", "OUT_FOR_DELIVERY", 0));
        assertDoesNotThrow(() -> WaybillStateMachine.validateTransition("OUT_FOR_DELIVERY", "DELIVERED", 0));
        assertDoesNotThrow(() -> WaybillStateMachine.validateTransition("OUT_FOR_DELIVERY", "FAILED", 0));
    }

    @Test
    void feeIsTheSameInBothDirectionsForEveryDistrictPair() {
        var all = LocationCatalog.getAll();
        for (var a : all) {
            for (var b : all) {
                assertEquals(
                        ShippingFeeCalculator.calculate(a.district(), b.district(), 1000, null, 10.0, 10.0, 10.0).shippingFee(),
                        ShippingFeeCalculator.calculate(b.district(), a.district(), 1000, null, 10.0, 10.0, 10.0).shippingFee(),
                        a.district() + " <-> " + b.district());
            }
        }
    }
}
