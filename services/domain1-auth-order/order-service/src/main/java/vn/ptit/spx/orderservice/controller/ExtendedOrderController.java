package vn.ptit.spx.orderservice.controller;

import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import vn.ptit.spx.orderservice.common.ApiResponse;
import vn.ptit.spx.orderservice.dto.ExtendedDtos.*;
import vn.ptit.spx.orderservice.dto.OrderDto;
import vn.ptit.spx.orderservice.service.*;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * Các Use Case mở rộng của Miền 1 (đi qua API Gateway, phân quyền theo X-User-Role do Gateway gắn):
 * UC07 mẫu kiện & CSV · UC12/UC29 COD & kết toán · UC13/UC27 khiếu nại · UC14 đánh giá ·
 * UC28 biểu phí & báo cáo · UC30 thanh toán Sandbox.
 */
@RestController
@RequestMapping("/api/orders")
public class ExtendedOrderController {

    private final CustomerCareService careService;
    private final SettlementService settlementService;
    private final TemplateBulkService templateBulkService;
    private final FeeConfigService feeConfigService;
    private final ReportService reportService;
    private final PaymentService paymentService;
    private final EtaFeedbackService etaFeedbackService;

    public ExtendedOrderController(CustomerCareService careService, SettlementService settlementService,
                                   TemplateBulkService templateBulkService, FeeConfigService feeConfigService,
                                   ReportService reportService, PaymentService paymentService,
                                   EtaFeedbackService etaFeedbackService) {
        this.careService = careService;
        this.settlementService = settlementService;
        this.templateBulkService = templateBulkService;
        this.feeConfigService = feeConfigService;
        this.reportService = reportService;
        this.paymentService = paymentService;
        this.etaFeedbackService = etaFeedbackService;
    }

    // ---------------------------- UC14: Đánh giá Shipper ----------------------------
    @PostMapping("/{trackingCode}/rating")
    public ResponseEntity<ApiResponse<OrderDto>> rate(@PathVariable String trackingCode,
                                                      @Valid @RequestBody RatingRequest req,
                                                      @RequestHeader(value = "X-User-Code", required = false) String userCode) {
        return ResponseEntity.ok(ApiResponse.ok("Cảm ơn bạn đã đánh giá tài xế", careService.rateShipper(trackingCode, req, userCode)));
    }

    @GetMapping("/ratings/shippers")
    public ResponseEntity<ApiResponse<List<ShipperRatingSummary>>> ratingSummaries() {
        return ResponseEntity.ok(ApiResponse.ok(careService.shipperRatingSummaries()));
    }

    @GetMapping("/ratings/shippers/{shipperCode}")
    public ResponseEntity<ApiResponse<ShipperRatingSummary>> ratingDetail(@PathVariable String shipperCode) {
        return ResponseEntity.ok(ApiResponse.ok(careService.shipperRatingDetail(shipperCode)));
    }

    /** Shipper xem đánh giá của chính mình — ẩn danh Shop. */
    @GetMapping("/ratings/me")
    public ResponseEntity<ApiResponse<ShipperRatingSummary>> myRatings(@RequestHeader(value = "X-User-Code", required = false) String userCode) {
        return ResponseEntity.ok(ApiResponse.ok(careService.myRatings(userCode)));
    }

    // ---------------------------- UC13 + UC27: Khiếu nại ----------------------------
    @PostMapping("/complaints")
    public ResponseEntity<ApiResponse<ComplaintDto>> createComplaint(@Valid @RequestBody CreateComplaintRequest req,
                                                                     @RequestHeader(value = "X-User-Code", required = false) String userCode) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.created("Đã gửi khiếu nại, bộ phận CSKH sẽ phản hồi sớm", careService.createComplaint(req, userCode)));
    }

    @GetMapping("/complaints/my")
    public ResponseEntity<ApiResponse<List<ComplaintDto>>> myComplaints(@RequestHeader(value = "X-User-Code", required = false) String userCode) {
        return ResponseEntity.ok(ApiResponse.ok(careService.myComplaints(userCode)));
    }

    @GetMapping("/complaints")
    public ResponseEntity<ApiResponse<List<ComplaintDto>>> allComplaints(@RequestParam(required = false) String status) {
        return ResponseEntity.ok(ApiResponse.ok(careService.allComplaints(status)));
    }

    @PatchMapping("/complaints/{code}/review")
    public ResponseEntity<ApiResponse<ComplaintDto>> review(@PathVariable String code,
                                                            @RequestHeader(value = "X-User-Code", required = false) String userCode) {
        return ResponseEntity.ok(ApiResponse.ok("Đã tiếp nhận khiếu nại", careService.startReview(code, userCode)));
    }

    @PatchMapping("/complaints/{code}/resolve")
    public ResponseEntity<ApiResponse<ComplaintDto>> resolve(@PathVariable String code,
                                                             @Valid @RequestBody ResolveComplaintRequest req,
                                                             @RequestHeader(value = "X-User-Code", required = false) String userCode) {
        return ResponseEntity.ok(ApiResponse.ok("Đã xử lý khiếu nại", careService.resolve(code, req, userCode)));
    }

    // ---------------------------- UC12 + UC29: COD & kết toán ----------------------------
    @GetMapping("/cod/summary")
    public ResponseEntity<ApiResponse<Map<String, Object>>> codSummary(@RequestHeader(value = "X-User-Code", required = false) String userCode) {
        return ResponseEntity.ok(ApiResponse.ok(settlementService.codSummary(userCode)));
    }

    @GetMapping("/settlements/my")
    public ResponseEntity<ApiResponse<List<SettlementDto>>> mySettlements(@RequestHeader(value = "X-User-Code", required = false) String userCode) {
        return ResponseEntity.ok(ApiResponse.ok(settlementService.mySettlements(userCode)));
    }

    @GetMapping("/settlements/reconciliation")
    public ResponseEntity<ApiResponse<Map<String, Object>>> reconciliation() {
        return ResponseEntity.ok(ApiResponse.ok(settlementService.reconciliation()));
    }

    @PostMapping("/settlements/run")
    public ResponseEntity<ApiResponse<List<SettlementDto>>> runSettlement(@RequestParam(required = false) String customerCode,
                                                                          @RequestHeader(value = "X-User-Code", required = false) String userCode) {
        List<SettlementDto> created = settlementService.runSettlement(customerCode, userCode == null ? "ADMIN" : userCode);
        return ResponseEntity.ok(ApiResponse.ok("Đã kết toán cho " + created.size() + " Shop", created));
    }

    // ---------------------------- UC28: Biểu phí & báo cáo ----------------------------
    @GetMapping("/fee-config")
    public ResponseEntity<ApiResponse<FeeConfigDto>> currentFeeConfig() {
        return ResponseEntity.ok(ApiResponse.ok(feeConfigService.current()));
    }

    @GetMapping("/fee-config/history")
    public ResponseEntity<ApiResponse<List<FeeConfigDto>>> feeConfigHistory() {
        return ResponseEntity.ok(ApiResponse.ok(feeConfigService.history()));
    }

    @PutMapping("/fee-config")
    public ResponseEntity<ApiResponse<FeeConfigDto>> updateFeeConfig(@Valid @RequestBody FeeConfigRequest req,
                                                                     @RequestHeader(value = "X-User-Code", required = false) String userCode) {
        return ResponseEntity.ok(ApiResponse.ok("Đã áp dụng biểu phí mới cho các đơn tạo từ bây giờ", feeConfigService.update(req, userCode)));
    }

    @GetMapping("/reports/summary")
    public ResponseEntity<ApiResponse<Map<String, Object>>> report(@RequestParam(required = false) String from,
                                                                   @RequestParam(required = false) String to) {
        return ResponseEntity.ok(ApiResponse.ok(reportService.summary(from, to)));
    }

    // ---------------------------- Mô hình ETA: đối chiếu thực tế & học lại (Gateway chỉ cho Admin gọi /reports) ----------------------------
    @GetMapping("/reports/eta-accuracy")
    public ResponseEntity<ApiResponse<EtaAccuracyReport>> etaAccuracy(@RequestParam(defaultValue = "ORDER") String source) {
        return ResponseEntity.ok(ApiResponse.ok(etaFeedbackService.accuracy(source)));
    }

    @PostMapping("/reports/eta-retrain")
    public ResponseEntity<ApiResponse<Object>> etaRetrain(@RequestParam(defaultValue = "ORDER") String source) {
        return ResponseEntity.ok(ApiResponse.ok("Đã bắt đầu huấn luyện lại mô hình", etaFeedbackService.retrain(source)));
    }

    @PostMapping("/reports/eta-retrain/reset")
    public ResponseEntity<ApiResponse<Object>> etaReset() {
        return ResponseEntity.ok(ApiResponse.ok("Đã quay về mô hình gốc", etaFeedbackService.resetModel()));
    }

    // ---------------------------- UC07: Mẫu kiện & CSV ----------------------------
    @GetMapping("/templates")
    public ResponseEntity<ApiResponse<List<TemplateDto>>> templates(@RequestHeader(value = "X-User-Code", required = false) String userCode) {
        return ResponseEntity.ok(ApiResponse.ok(templateBulkService.listTemplates(userCode)));
    }

    @PostMapping("/templates")
    public ResponseEntity<ApiResponse<TemplateDto>> createTemplate(@Valid @RequestBody TemplateRequest req,
                                                                   @RequestHeader(value = "X-User-Code", required = false) String userCode) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.created("Đã lưu mẫu kiện hàng", templateBulkService.createTemplate(req, userCode)));
    }

    @PutMapping("/templates/{id}")
    public ResponseEntity<ApiResponse<TemplateDto>> updateTemplate(@PathVariable Long id, @Valid @RequestBody TemplateRequest req,
                                                                   @RequestHeader(value = "X-User-Code", required = false) String userCode) {
        return ResponseEntity.ok(ApiResponse.ok("Đã cập nhật mẫu kiện hàng", templateBulkService.updateTemplate(id, req, userCode)));
    }

    @DeleteMapping("/templates/{id}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> deleteTemplate(@PathVariable Long id,
                                                                           @RequestHeader(value = "X-User-Code", required = false) String userCode) {
        return ResponseEntity.ok(ApiResponse.ok("Đã xóa mẫu kiện hàng", templateBulkService.deleteTemplate(id, userCode)));
    }

    @GetMapping(value = "/bulk/sample", produces = "text/csv")
    public ResponseEntity<byte[]> sampleCsv() {
        byte[] bom = new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
        byte[] body = TemplateBulkService.sampleCsv().getBytes(StandardCharsets.UTF_8);
        byte[] out = new byte[bom.length + body.length];
        System.arraycopy(bom, 0, out, 0, bom.length);
        System.arraycopy(body, 0, out, bom.length, body.length);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"spx-mau-tao-don-hang-loat.csv\"")
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .body(out);
    }

    @PostMapping("/bulk")
    public ResponseEntity<ApiResponse<BulkOrderResult>> bulk(@Valid @RequestBody BulkOrderRequest req,
                                                             @RequestHeader(value = "X-User-Code", required = false) String userCode,
                                                             @RequestHeader(value = "X-User-Name", required = false) String userName,
                                                             @RequestHeader(value = "X-User-Phone", required = false) String userPhone) {
        BulkOrderResult result = templateBulkService.importCsv(req, userCode, userName, userPhone);
        if (result.dryRun()) {
            return ResponseEntity.ok(ApiResponse.ok(result.errors().isEmpty()
                    ? "File hợp lệ: " + result.validRows() + " đơn sẵn sàng tạo"
                    : "File có " + result.errors().size() + " lỗi cần sửa", result));
        }
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.created("Đã tạo " + result.created().size() + " vận đơn từ file CSV", result));
    }

    // ---------------------------- UC30: Thanh toán Sandbox ----------------------------
    @PostMapping("/{trackingCode}/payments")
    public ResponseEntity<ApiResponse<CreatePaymentResponse>> createPayment(@PathVariable String trackingCode,
                                                                            @RequestHeader(value = "X-User-Code", required = false) String userCode) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.created("Đã tạo giao dịch, chuyển sang cổng thanh toán", paymentService.createPayment(trackingCode, userCode)));
    }

    @GetMapping("/payments/{txnRef}")
    public ResponseEntity<ApiResponse<PaymentStatusDto>> paymentStatus(@PathVariable String txnRef,
                                                                       @RequestHeader(value = "X-User-Code", required = false) String userCode,
                                                                       @RequestHeader(value = "X-User-Role", required = false) String role) {
        return ResponseEntity.ok(ApiResponse.ok(paymentService.getStatus(txnRef, userCode, role)));
    }

    @PostMapping("/payments/sandbox/session")
    public ResponseEntity<ApiResponse<Map<String, Object>>> sandboxSession(@Valid @RequestBody SandboxSignedParams p) {
        return ResponseEntity.ok(ApiResponse.ok(paymentService.sandboxSession(p)));
    }

    @PostMapping("/payments/sandbox/pay")
    public ResponseEntity<ApiResponse<PaymentStatusDto>> sandboxPay(@Valid @RequestBody SandboxPayRequest req) {
        PaymentStatusDto result = paymentService.sandboxPay(req);
        return ResponseEntity.ok(ApiResponse.ok(result.message(), result));
    }

    @PostMapping("/payments/sandbox/cancel")
    public ResponseEntity<ApiResponse<PaymentStatusDto>> sandboxCancel(@Valid @RequestBody SandboxSignedParams p) {
        return ResponseEntity.ok(ApiResponse.ok("Đã hủy giao dịch", paymentService.sandboxCancel(p)));
    }

    /** IPN công khai (được bảo vệ bằng chữ ký HMAC của cổng thanh toán). */
    @PostMapping("/payments/ipn")
    public ResponseEntity<ApiResponse<PaymentStatusDto>> ipn(@RequestBody Map<String, String> body) {
        String hash = body.get("secureHash");
        Map<String, String> params = new java.util.LinkedHashMap<>(body);
        params.remove("secureHash");
        return ResponseEntity.ok(ApiResponse.ok(paymentService.handleIpn(params, hash)));
    }
}
