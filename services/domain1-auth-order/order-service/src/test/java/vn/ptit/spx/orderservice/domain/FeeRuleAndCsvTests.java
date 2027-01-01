package vn.ptit.spx.orderservice.domain;

import org.junit.jupiter.api.Test;
import vn.ptit.spx.orderservice.domain.ShippingFeeCalculator.FeeRule;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** UC28 (biểu phí động) & UC07 (đọc CSV). */
class FeeRuleAndCsvTests {

    @Test
    void defaultRuleKeepsTheMvpTariff() {
        var r = ShippingFeeCalculator.calculate("Quận 1", "Quận 1", 400, null, 10.0, 10.0, 10.0);
        assertEquals(3.0, r.distanceKm(), "cùng khu vực, chưa có địa chỉ -> tạm tính 3 km");
        assertEquals(20_000L, r.shippingFee());
        assertEquals(1, r.feeConfigVersion());
        assertEquals(0L, r.surchargeFee());
    }

    @Test
    void customRuleChangesBaseFeeStepsDivisorAndSurcharge() {
        FeeRule rule = new FeeRule(7, 20_000L, 3.0, 4_000L, 1000, 1000, 3_000L, 6.0, 10.0);
        // Quận 1 -> TP. Thủ Đức = 11.78 km đường bộ OSRM, 2.5kg, 30x20x15 (thể tích 9000/6 = 1500g)
        var r = ShippingFeeCalculator.calculate("Quận 1", "TP. Thủ Đức", 2500, null, 30.0, 20.0, 15.0, rule);
        assertEquals(1500, r.volumetricWeightGram());
        assertEquals(2500, r.chargeableWeightGram());
        long distance = (long) Math.ceil(r.distanceKm() - 3.0) * 4_000L;
        long weight = (long) Math.ceil((2500 - 1000) / 1000.0) * 3_000L;
        long subtotal = 20_000L + distance + weight;
        long surcharge = Math.round(subtotal * 0.10 / 500.0) * 500L;
        assertEquals(distance, r.distanceSurcharge());
        assertEquals(weight, r.weightSurcharge());
        assertEquals(surcharge, r.surchargeFee());
        assertEquals(subtotal + surcharge, r.shippingFee());
        assertEquals(7, r.feeConfigVersion());
    }

    @Test
    void csvParserHandlesQuotesBomSemicolonAndCrLf() {
        List<List<String>> rows = CsvParser.parse("﻿a,b,c\r\n\"x, y\",\"he said \"\"hi\"\"\",3\r\n\"multi\nline\",,\n");
        assertEquals(3, rows.size());
        assertEquals(List.of("a", "b", "c"), rows.get(0));
        assertEquals(List.of("x, y", "he said \"hi\"", "3"), rows.get(1));
        assertEquals("multi\nline", rows.get(2).get(0));
        assertEquals("", rows.get(2).get(1));

        List<List<String>> semi = CsvParser.parse("a;b\n1;2");
        assertEquals(List.of("1", "2"), semi.get(1));
    }
}
