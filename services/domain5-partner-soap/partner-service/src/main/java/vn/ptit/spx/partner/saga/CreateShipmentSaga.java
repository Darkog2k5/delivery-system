package vn.ptit.spx.partner.saga;

import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import vn.ptit.spx.partner.downstream.FdeliPort;
import vn.ptit.spx.partner.fault.PartnerException;
import vn.ptit.spx.partner.support.XmlDates;
import vn.ptit.spx.partner.ws.Contact;
import vn.ptit.spx.partner.ws.CreateShipmentRequest;
import vn.ptit.spx.partner.ws.CreateShipmentResponse;
import vn.ptit.spx.partner.ws.Parcel;
import vn.ptit.spx.partner.ws.SagaLog;
import vn.ptit.spx.partner.ws.SagaStatus;
import vn.ptit.spx.partner.ws.SagaStepName;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * SOA – ORCHESTRATION (Saga có điều phối trung tâm) cho nghiệp vụ "đối tác tạo vận đơn".
 *
 * <p>Khác với luồng trạng thái vận đơn (choreography: các dịch vụ tự phản ứng với sự kiện RabbitMQ),
 * ở đây Partner Service là bộ điều phối duy nhất, gọi tuần tự từng dịch vụ và nắm toàn bộ tiến trình:</p>
 * <ol>
 *   <li>AUTHENTICATE – user-service: đăng nhập tài khoản Shop của đối tác, bắt buộc vai trò Shop</li>
 *   <li>QUOTE – order-service: báo giá cước, từ chối nếu vượt {@code maxAcceptableFee}</li>
 *   <li>CREATE_ORDER – order-service: tạo vận đơn (order-service tự gọi ETA và phát sự kiện order.created)</li>
 *   <li>OPEN_PAYMENT – order-service: mở phiên thanh toán online nếu đối tác yêu cầu</li>
 *   <li>ISSUE_LABEL – order-service: lấy dữ liệu tem in (mã vạch, QR)</li>
 * </ol>
 * <p>Nếu một bước sau CREATE_ORDER lỗi, bộ điều phối chạy giao dịch bù trừ COMPENSATE_CANCEL_ORDER
 * (hủy vận đơn vừa tạo) theo thứ tự ngược, để hệ thống không còn đơn "mồ côi".</p>
 */
@Component
public class CreateShipmentSaga {

    private static final Logger log = LoggerFactory.getLogger(CreateShipmentSaga.class);

    private final FdeliPort fdeli;
    private final boolean demoFaultsEnabled;

    public CreateShipmentSaga(FdeliPort fdeli, @Value("${partner.demo-faults-enabled:false}") boolean demoFaultsEnabled) {
        this.fdeli = fdeli;
        this.demoFaultsEnabled = demoFaultsEnabled;
    }

    private record Compensation(SagaStepName name, String service, Runnable action, String description) {}

    public CreateShipmentResponse execute(CreateShipmentRequest req) {
        validate(req);
        SagaStepName failAt = req.getDemoFailAtStep();
        if (failAt != null && !demoFaultsEnabled) {
            throw PartnerException.client("ERR_DEMO_FAULTS_DISABLED",
                    "demoFailAtStep chỉ dùng khi bật chế độ demo (PARTNER_DEMO_FAULTS=true)");
        }

        SagaRecorder saga = new SagaRecorder(failAt);
        Deque<Compensation> compensations = new ArrayDeque<>();
        Contact sender = req.getSender();
        Contact receiver = req.getReceiver();
        Parcel parcel = req.getParcel();

        try {
            // 1. Xác thực đối tác bằng tài khoản Shop
            FdeliPort.Session session = saga.run(SagaStepName.AUTHENTICATE, "user-service", () -> {
                FdeliPort.Session s = fdeli.login(req.getCredentials().getUsername(), req.getCredentials().getPassword());
                if (!"ROLE_CUSTOMER".equals(s.role())) {
                    throw new SagaRecorder.StepFailure(PartnerException.FaultType.CLIENT, "ERR_NOT_A_SHOP_ACCOUNT",
                            "Tài khoản " + s.userCode() + " không phải tài khoản Shop nên không được tạo vận đơn");
                }
                return s;
            }, s -> "Đăng nhập Shop " + s.userCode());

            // 2. Báo giá + kiểm tra ngưỡng cước đối tác chấp nhận
            JsonNode quote = saga.run(SagaStepName.QUOTE, "order-service", () -> {
                JsonNode q = fdeli.calculateFee(feeBody(sender.getDistrict(), receiver.getDistrict(), parcel));
                long fee = q.path("shippingFee").asLong();
                Long max = req.getMaxAcceptableFee();
                if (max != null && fee > max) {
                    throw new SagaRecorder.StepFailure(PartnerException.FaultType.CLIENT, "ERR_FEE_EXCEEDS_LIMIT",
                            "Cước " + fee + "đ vượt mức đối tác chấp nhận " + max + "đ");
                }
                return q;
            }, q -> "Cước " + q.path("shippingFee").asLong() + "đ · " + q.path("distanceKm").asDouble() + " km · "
                    + q.path("routeTypeLabel").asText());

            // 3. Tạo vận đơn – từ đây trở đi có tác dụng phụ nên phải đăng ký bù trừ
            JsonNode order = saga.run(SagaStepName.CREATE_ORDER, "order-service",
                    () -> fdeli.createOrder(session.token(), orderBody(sender, receiver, parcel)),
                    o -> "Đã tạo vận đơn " + o.path("trackingCode").asText() + " (trạng thái " + o.path("orderStatus").asText() + ")");
            String trackingCode = order.path("trackingCode").asText();
            compensations.push(new Compensation(SagaStepName.COMPENSATE_CANCEL_ORDER, "order-service",
                    () -> fdeli.cancelOrder(session.token(), trackingCode, "Tự động hủy: saga tạo đơn từ đối tác thất bại"),
                    "Đã hủy vận đơn " + trackingCode + " để hoàn tác"));

            // 4. Thanh toán trước (tùy chọn)
            String paymentUrl = null;
            if (Boolean.TRUE.equals(req.isPrepayOnline())) {
                JsonNode payment = saga.run(SagaStepName.OPEN_PAYMENT, "order-service",
                        () -> fdeli.createPayment(session.token(), trackingCode),
                        p -> "Mở phiên thanh toán " + p.path("txnRef").asText() + " · " + p.path("amount").asLong() + "đ");
                paymentUrl = payment.path("paymentUrl").asText(null);
            } else {
                saga.skip(SagaStepName.OPEN_PAYMENT, "order-service", "Đối tác không yêu cầu thanh toán trước (cước trừ khi đối soát)");
            }

            // 5. Lấy dữ liệu tem in
            JsonNode label = saga.run(SagaStepName.ISSUE_LABEL, "order-service",
                    () -> fdeli.getLabel(session.token(), trackingCode),
                    l -> "Tem " + l.path("barcodeFormat").asText("CODE128") + " " + l.path("barcodeValue").asText());

            SagaLog sagaLog = saga.finish(SagaStatus.COMPLETED);
            log.info("[{}] CreateShipment COMPLETED -> {}", sagaLog.getSagaId(), trackingCode);
            return buildResponse(order, quote, paymentUrl, label, sagaLog);

        } catch (SagaRecorder.StepFailure failure) {
            SagaStatus status = runCompensations(saga, compensations);
            SagaLog sagaLog = saga.finish(status);
            log.warn("[{}] CreateShipment {} – {}", sagaLog.getSagaId(), status, failure.getMessage());
            String message = switch (status) {
                case COMPENSATED -> failure.getMessage() + ". Đã hoàn tác các bước trước đó, không có vận đơn nào được giữ lại.";
                case COMPENSATION_FAILED -> failure.getMessage() + ". CẢNH BÁO: hoàn tác chưa trọn vẹn, xem nhật ký saga.";
                default -> failure.getMessage();
            };
            throw new PartnerException(failure.faultType, failure.errorCode, message, sagaLog);
        }
    }

    private SagaStatus runCompensations(SagaRecorder saga, Deque<Compensation> compensations) {
        if (compensations.isEmpty()) return SagaStatus.FAILED;
        boolean allOk = true;
        while (!compensations.isEmpty()) {
            Compensation c = compensations.pop();
            allOk &= saga.compensate(c.name(), c.service(), c.action(), c.description());
        }
        return allOk ? SagaStatus.COMPENSATED : SagaStatus.COMPENSATION_FAILED;
    }

    private void validate(CreateShipmentRequest req) {
        Contact receiver = req.getReceiver();
        if (receiver.getName() == null || receiver.getName().isBlank()) {
            throw PartnerException.client("ERR_VALIDATION", "Thiếu tên người nhận (receiver/name)");
        }
        if (receiver.getPhone() == null || receiver.getPhone().isBlank()) {
            throw PartnerException.client("ERR_VALIDATION", "Thiếu số điện thoại người nhận (receiver/phone)");
        }
        Long cod = req.getParcel().getCodAmount();
        if (cod != null && cod < 0) {
            throw PartnerException.client("ERR_VALIDATION", "Tiền thu hộ COD không được âm");
        }
    }

    static Map<String, Object> feeBody(String senderDistrict, String receiverDistrict, Parcel p) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("senderDistrict", senderDistrict);
        body.put("receiverDistrict", receiverDistrict);
        body.put("actualWeightGram", p.getWeightGram());
        body.put("lengthCm", p.getLengthCm());
        body.put("widthCm", p.getWidthCm());
        body.put("heightCm", p.getHeightCm());
        return body;
    }

    private static Map<String, Object> orderBody(Contact sender, Contact receiver, Parcel p) {
        Map<String, Object> body = feeBody(sender.getDistrict(), receiver.getDistrict(), p);
        body.put("senderName", sender.getName());
        body.put("senderPhone", sender.getPhone());
        body.put("senderAddress", sender.getAddress());
        body.put("receiverName", receiver.getName());
        body.put("receiverPhone", receiver.getPhone());
        body.put("receiverAddress", receiver.getAddress());
        body.put("itemName", p.getItemName());
        body.put("codAmount", p.getCodAmount() == null ? 0L : p.getCodAmount());
        body.put("note", p.getNote());
        return body;
    }

    private static CreateShipmentResponse buildResponse(JsonNode order, JsonNode quote, String paymentUrl, JsonNode label, SagaLog saga) {
        CreateShipmentResponse res = new CreateShipmentResponse();
        res.setTrackingCode(order.path("trackingCode").asText());
        res.setOrderStatus(order.path("orderStatus").asText());
        res.setShippingFee(order.path("shippingFee").asLong(quote.path("shippingFee").asLong()));
        res.setEstimatedDeliveryFrom(XmlDates.parse(order.path("estimatedDeliveryFrom").asText(null)));
        res.setEstimatedDeliveryTo(XmlDates.parse(order.path("estimatedDeliveryTo").asText(null)));
        res.setPaymentUrl(paymentUrl);
        res.setLabelBarcode(label.path("barcodeValue").asText(order.path("trackingCode").asText()));
        res.setLabelQrUrl(label.path("qrTrackingUrl").asText(null));
        res.setSaga(saga);
        return res;
    }
}
