package vn.ptit.spx.orderservice.service;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.TestPropertySource;
import vn.ptit.spx.orderservice.dto.CreateOrderRequest;
import vn.ptit.spx.orderservice.dto.ExtendedDtos.*;
import vn.ptit.spx.orderservice.dto.OrderDto;
import vn.ptit.spx.orderservice.exception.ApiException;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** UC07, UC12, UC13/UC27, UC14, UC28, UC29 trên Order Service (H2 in-memory). */
@SpringBootTest
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:order_ext_test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
        "rabbitmq.enabled=false",
        "settlement.auto-enabled=false",
        "integration.dispatch-event-url=http://127.0.0.1:1/none",
        "integration.tracking-event-url=http://127.0.0.1:1/none",
        "integration.notification-url=http://127.0.0.1:1/none"
})
class ExtendedOrderFeaturesTest {

    @Autowired private OrderService orderService;
    @Autowired private CustomerCareService careService;
    @Autowired private SettlementService settlementService;
    @Autowired private TemplateBulkService bulkService;
    @Autowired private FeeConfigService feeConfigService;
    @Autowired private ReportService reportService;

    private OrderDto newOrder(String shop, long cod) {
        return orderService.createOrder(new CreateOrderRequest(null, null, "120 Lê Lợi", "Quận 1",
                "Người nhận", "0909111222", "88 Võ Văn Ngân", "TP. Thủ Đức", "Áo thun",
                800, null, null, 20.0, 15.0, 10.0, cod, null), shop, "Shop%20Test", "0988000099");
    }

    private void deliver(String code) {
        orderService.syncFromDispatchEvent(code, "DELIVERED", "SHIPPER_01", 1, null, null, null);
    }

    // ------------------------------ UC14 ------------------------------
    @Test
    void shopRatesShipperOnceAfterDeliveryAndAdminSeesAverage() {
        OrderDto o = newOrder("SHOP_R1", 0);
        ApiException notYet = assertThrows(ApiException.class, () -> careService.rateShipper(o.trackingCode(), new RatingRequest(5, null), "SHOP_R1"));
        assertEquals("ERR_ORDER_NOT_DELIVERED", notYet.getErrorCode());

        deliver(o.trackingCode());
        ApiException other = assertThrows(ApiException.class, () -> careService.rateShipper(o.trackingCode(), new RatingRequest(5, null), "SHOP_X"));
        assertEquals(HttpStatus.FORBIDDEN, other.getStatus());

        OrderDto rated = careService.rateShipper(o.trackingCode(), new RatingRequest(4, "Giao nhanh"), "SHOP_R1");
        assertEquals(4, rated.ratingStars());
        ApiException twice = assertThrows(ApiException.class, () -> careService.rateShipper(o.trackingCode(), new RatingRequest(5, null), "SHOP_R1"));
        assertEquals("ERR_ALREADY_RATED", twice.getErrorCode());

        OrderDto o2 = newOrder("SHOP_R1", 0);
        deliver(o2.trackingCode());
        careService.rateShipper(o2.trackingCode(), new RatingRequest(2, "Thái độ chưa tốt"), "SHOP_R1");

        ShipperRatingSummary s = careService.shipperRatingSummaries().stream()
                .filter(x -> x.shipperCode().equals("SHIPPER_01")).findFirst().orElseThrow();
        assertTrue(s.ratingCount() >= 2);
        assertTrue(s.averageStars() >= 1 && s.averageStars() <= 5);
        assertTrue(s.distribution().get(4) >= 1 && s.distribution().get(2) >= 1);
    }

    @Test
    void shipperSeesOwnRatingsAnonymously_AdminSeesFullDetail() {
        String shipper = "SHIPPER_RT";
        for (int stars : new int[]{5, 3, 1, 4, 5, 2, 5}) {
            OrderDto o = newOrder("SHOP_RT", 0);
            orderService.syncFromDispatchEvent(o.trackingCode(), "DELIVERED", shipper, 1, null, null, null);
            careService.rateShipper(o.trackingCode(), new RatingRequest(stars, "Nhận xét " + stars), "SHOP_RT");
        }

        ShipperRatingSummary mine = careService.myRatings(shipper);
        assertEquals(7, mine.ratingCount());
        assertEquals(7, mine.recent().size(), "Shipper xem được toàn bộ đánh giá, không chỉ 5 cái gần nhất");
        assertEquals(3L, mine.distribution().get(5));
        assertTrue(mine.recent().stream().allMatch(r -> r.customerCode() == null && r.trackingCode() == null),
                "Phải ẩn Shop và mã vận đơn với tài xế");
        assertTrue(mine.recent().stream().allMatch(r -> r.comment() != null && r.ratedAt() != null));

        ShipperRatingSummary admin = careService.shipperRatingDetail(shipper);
        assertEquals(7, admin.recent().size());
        assertTrue(admin.recent().stream().allMatch(r -> "SHOP_RT".equals(r.customerCode()) && r.trackingCode() != null));

        assertEquals(0, careService.myRatings("SHIPPER_NO_RATING").ratingCount());
        ApiException anon = assertThrows(ApiException.class, () -> careService.myRatings(" "));
        assertEquals(HttpStatus.UNAUTHORIZED, anon.getStatus());
    }

    // --------------------------- UC13 + UC27 ---------------------------
    @Test
    void complaintLifecycleWithCompensationCapAndRules() {
        OrderDto created = newOrder("SHOP_C1", 300_000);
        ApiException tooEarly = assertThrows(ApiException.class, () -> careService.createComplaint(
                new CreateComplaintRequest(created.trackingCode(), "LOST", "Chưa thấy hàng đâu cả", null), "SHOP_C1"));
        assertEquals("ERR_COMPLAINT_NOT_ALLOWED", tooEarly.getErrorCode());

        orderService.syncFromDispatchEvent(created.trackingCode(), "IN_TRANSIT", "SHIPPER_01", null, null, null, null);
        long cap = 300_000 + created.shippingFee();
        ApiException over = assertThrows(ApiException.class, () -> careService.createComplaint(
                new CreateComplaintRequest(created.trackingCode(), "LOST", "Hàng thất lạc 5 ngày", cap + 1), "SHOP_C1"));
        assertEquals("ERR_COMPENSATION_EXCEEDS_LIMIT", over.getErrorCode());

        ComplaintDto c = careService.createComplaint(
                new CreateComplaintRequest(created.trackingCode(), "LOST", "Hàng thất lạc 5 ngày chưa thấy", 200_000L), "SHOP_C1");
        assertEquals("OPEN", c.status());
        assertEquals(cap, c.maxCompensation());
        ApiException dup = assertThrows(ApiException.class, () -> careService.createComplaint(
                new CreateComplaintRequest(created.trackingCode(), "LATE", "Giao quá chậm so với cam kết", null), "SHOP_C1"));
        assertEquals("ERR_COMPLAINT_ALREADY_OPEN", dup.getErrorCode());

        assertEquals("IN_REVIEW", careService.startReview(c.complaintCode(), "ADMIN_01").status());
        ApiException exceed = assertThrows(ApiException.class, () ->
                careService.resolve(c.complaintCode(), new ResolveComplaintRequest(true, cap + 1, null), "ADMIN_01"));
        assertEquals("ERR_COMPENSATION_EXCEEDS_LIMIT", exceed.getErrorCode());
        ComplaintDto done = careService.resolve(c.complaintCode(), new ResolveComplaintRequest(true, 180_000L, "Xác nhận thất lạc"), "ADMIN_01");
        assertEquals("RESOLVED_COMPENSATED", done.status());
        assertEquals(180_000L, done.compensationAmount());
        assertEquals(1, careService.myComplaints("SHOP_C1").size());

        ApiException again = assertThrows(ApiException.class, () ->
                careService.resolve(c.complaintCode(), new ResolveComplaintRequest(false, null, "x"), "ADMIN_01"));
        assertEquals("ERR_COMPLAINT_ALREADY_RESOLVED", again.getErrorCode());

        // Từ chối bắt buộc có lý do; đơn đã giao không được khiếu nại thất lạc
        OrderDto d = newOrder("SHOP_C1", 0);
        deliver(d.trackingCode());
        ApiException lostDelivered = assertThrows(ApiException.class, () -> careService.createComplaint(
                new CreateComplaintRequest(d.trackingCode(), "LOST", "Không nhận được hàng", null), "SHOP_C1"));
        assertEquals("ERR_COMPLAINT_TYPE_MISMATCH", lostDelivered.getErrorCode());
        ComplaintDto damaged = careService.createComplaint(
                new CreateComplaintRequest(d.trackingCode(), "DAMAGED", "Hộp bị móp méo nặng", null), "SHOP_C1");
        ApiException noReason = assertThrows(ApiException.class, () ->
                careService.resolve(damaged.complaintCode(), new ResolveComplaintRequest(false, null, " "), "ADMIN_01"));
        assertEquals("ERR_REJECT_REASON_REQUIRED", noReason.getErrorCode());
        assertEquals("RESOLVED_REJECTED", careService.resolve(damaged.complaintCode(),
                new ResolveComplaintRequest(false, null, "Ảnh không chứng minh hư hỏng"), "ADMIN_01").status());
    }

    // --------------------------- UC12 + UC29 ---------------------------
    @Test
    void codFlowsFromPendingToSettledAndSettlementNetsFeesAndCompensation() {
        String shop = "SHOP_S1";
        OrderDto a = newOrder(shop, 500_000);
        OrderDto b = newOrder(shop, 0);
        OrderDto c = newOrder(shop, 200_000); // giao nhưng tài xế chưa nộp tiền -> chưa kết toán
        assertEquals("PENDING", a.codStatus());
        assertEquals("NONE", b.codStatus());

        deliver(a.trackingCode());
        deliver(b.trackingCode());
        deliver(c.trackingCode());
        assertEquals("COLLECTED", orderService.getOrderByTrackingCode(a.trackingCode()).codStatus());
        Map<String, Object> before = settlementService.codSummary(shop);
        assertEquals(700_000L, before.get("collectedAmount"));

        assertEquals(1, settlementService.markCodRemitted(List.of(a.trackingCode()), "COD20260101-001"));
        assertEquals("REMITTED", orderService.getOrderByTrackingCode(a.trackingCode()).codStatus());

        // Bồi thường được duyệt cũng được cộng vào kỳ kết toán
        orderService.syncFromDispatchEvent(c.trackingCode(), "DELIVERED", null, null, null, null, null);
        ComplaintDto late = careService.createComplaint(new CreateComplaintRequest(b.trackingCode(), "LATE", "Giao trễ 3 ngày so với hẹn", null), shop);
        careService.resolve(late.complaintCode(), new ResolveComplaintRequest(true, b.shippingFee(), "Hoàn cước"), "ADMIN_01");

        List<SettlementDto> run = settlementService.runSettlement(shop, "ADMIN_01");
        assertEquals(1, run.size());
        SettlementDto s = run.get(0);
        assertEquals(2, s.orderCount());
        assertEquals(500_000L, s.totalCod());
        assertEquals(a.shippingFee() + b.shippingFee(), s.totalShippingFee());
        assertEquals(b.shippingFee(), s.totalCompensation());
        assertEquals(500_000L - a.shippingFee(), s.netAmount());
        assertEquals("TRANSFERRED", s.status());
        assertNotNull(s.transferRef());

        assertEquals("SETTLED", orderService.getOrderByTrackingCode(a.trackingCode()).codStatus());
        assertEquals("COLLECTED", orderService.getOrderByTrackingCode(c.trackingCode()).codStatus());
        assertTrue(settlementService.runSettlement(shop, "ADMIN_01").isEmpty(), "Không kết toán lặp lại");
        Map<String, Object> rec = settlementService.reconciliation();
        assertTrue(((List<?>) rec.get("settlements")).size() >= 1);
    }

    // ------------------------------ UC28 ------------------------------
    @Test
    void feeConfigVersioningAppliesToNewOrdersOnlyAndReportSummarises() {
        OrderDto before = newOrder("SHOP_F1", 0);
        int v0 = feeConfigService.current().version();
        FeeConfigDto updated = feeConfigService.update(new FeeConfigRequest(30_000L, 2.0, 5_000L, 500, 500, 2_500L, 5.0, 0.0,
                "Tăng giá cước cơ bản (test)"), "ADMIN_01");
        assertEquals(v0 + 1, updated.version());
        OrderDto after = newOrder("SHOP_F1", 0);
        assertEquals(before.shippingFee() + 15_000L, after.shippingFee());
        assertEquals(before.shippingFee(), orderService.getOrderByTrackingCode(before.trackingCode()).shippingFee());
        assertEquals(updated.version(), feeConfigService.history().get(0).version());

        // khôi phục biểu phí gốc cho các test khác
        feeConfigService.update(new FeeConfigRequest(15_000L, 2.0, 5_000L, 500, 500, 2_500L, 5.0, 0.0, "Khôi phục"), "ADMIN_01");

        Map<String, Object> report = reportService.summary(null, null);
        assertTrue((Integer) report.get("totalOrders") >= 2);
        assertEquals(30, ((List<?>) report.get("daily")).size());
        ApiException bad = assertThrows(ApiException.class, () -> reportService.summary("2026-05-10", "2026-05-01"));
        assertEquals("ERR_INVALID_RANGE", bad.getErrorCode());
    }

    // ------------------------------ UC07 ------------------------------
    @Test
    void templatesAndBulkCsvAreAllOrNothing() {
        String shop = "SHOP_B1";
        TemplateDto tpl = bulkService.createTemplate(new TemplateRequest("Hộp giày", "Giày thể thao", 1200, 33.0, 22.0, 12.0, 450_000L, null), shop);
        ApiException dupName = assertThrows(ApiException.class, () ->
                bulkService.createTemplate(new TemplateRequest("hộp GIÀY", "x", 1, 1.0, 1.0, 1.0, null, null), shop));
        assertEquals("ERR_TEMPLATE_NAME_EXISTS", dupName.getErrorCode());
        assertEquals(1, bulkService.listTemplates(shop).size());
        assertThrows(ApiException.class, () -> bulkService.deleteTemplate(tpl.id(), "SHOP_OTHER"));

        String header = "receiverName,receiverPhone,receiverAddress,receiverDistrict,itemName,weightGram,lengthCm,widthCm,heightCm,codAmount,note,template\n";
        String bad = header
                + "Lan,0909888777,180 Võ Văn Ngân,TP. Thủ Đức,Áo,600,30,20,5,350000,,\n"
                + "Bình,12345,\"25 Nguyễn Thị Thập, P.Tân Phú\",Quận 99,,,,,,,,\n";
        int before = orderService.listMyOrders(shop).size();
        var preview = bulkService.importCsv(new BulkOrderRequest(bad, "120 Lê Lợi", "Quận 1", null, null, true), shop, null, null);
        assertTrue(preview.dryRun());
        assertEquals(2, preview.totalRows());
        assertEquals(1, preview.validRows());
        assertTrue(preview.errors().stream().anyMatch(e -> e.row() == 3 && e.field().equals("receiverPhone")));
        assertTrue(preview.errors().stream().anyMatch(e -> e.row() == 3 && e.field().equals("receiverDistrict")));
        assertThrows(TemplateBulkService.BulkValidationException.class, () ->
                bulkService.importCsv(new BulkOrderRequest(bad, "120 Lê Lợi", "Quận 1", null, null, false), shop, null, null));
        assertEquals(before, orderService.listMyOrders(shop).size(), "File lỗi thì không tạo đơn nào");

        String good = header
                + "Lan,0909888777,180 Võ Văn Ngân,TP. Thủ Đức,Áo,600,30,20,5,350000,,\n"
                + "Bình,0912 345 678,\"25 Nguyễn Thị Thập, P.Tân Phú\",Quận 7,,,,,,,Cho xem hàng,Hộp giày\n";
        var result = bulkService.importCsv(new BulkOrderRequest(good, "120 Lê Lợi", "Quận 1", null, null, false), shop, "Shop%20B1", "0988000123");
        assertEquals(2, result.created().size());
        OrderDto fromTemplate = result.created().get(1);
        assertEquals("Giày thể thao", fromTemplate.itemName());
        assertEquals(450_000L, fromTemplate.codAmount());
        assertEquals("0912345678", fromTemplate.receiverPhone());
        assertEquals(before + 2, orderService.listMyOrders(shop).size());

        ApiException header2 = assertThrows(ApiException.class, () ->
                bulkService.importCsv(new BulkOrderRequest("name,phone\nA,1", "120 Lê Lợi", "Quận 1", null, null, true), shop, null, null));
        assertEquals("ERR_BULK_HEADER", header2.getErrorCode());
    }
}
