package vn.ptit.spx.partner.service;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;
import vn.ptit.spx.partner.downstream.DownstreamException;
import vn.ptit.spx.partner.downstream.FdeliPort;
import vn.ptit.spx.partner.fault.PartnerException;
import vn.ptit.spx.partner.support.XmlDates;
import vn.ptit.spx.partner.ws.CalculateFeeRequest;
import vn.ptit.spx.partner.ws.CalculateFeeResponse;
import vn.ptit.spx.partner.ws.CancelShipmentRequest;
import vn.ptit.spx.partner.ws.CancelShipmentResponse;
import vn.ptit.spx.partner.ws.EtaSource;
import vn.ptit.spx.partner.ws.TrackShipmentRequest;
import vn.ptit.spx.partner.ws.TrackShipmentResponse;
import vn.ptit.spx.partner.ws.TrackingEvent;

import java.util.LinkedHashMap;
import java.util.Map;

/** Các thao tác SOAP một bước / kết hợp dịch vụ (service composition), không cần saga. */
@Service
public class PartnerQueryService {

    private final FdeliPort fdeli;

    public PartnerQueryService(FdeliPort fdeli) {
        this.fdeli = fdeli;
    }

    /**
     * SOA – Service Composition: một thao tác SOAP ghép kết quả của 2 dịch vụ khác nhau
     * (cước từ Order Service – Java, khoảng ngày giao từ ETA Service – Python/ML).
     * ETA lỗi không làm hỏng báo giá: trả etaSource=UNAVAILABLE.
     */
    public CalculateFeeResponse calculateFee(CalculateFeeRequest req) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("senderDistrict", req.getSenderDistrict());
        body.put("receiverDistrict", req.getReceiverDistrict());
        body.put("actualWeightGram", req.getWeightGram());
        body.put("lengthCm", req.getLengthCm());
        body.put("widthCm", req.getWidthCm());
        body.put("heightCm", req.getHeightCm());

        JsonNode fee = fdeli.calculateFee(body);
        CalculateFeeResponse res = new CalculateFeeResponse();
        res.setDistanceKm(fee.path("distanceKm").asDouble());
        res.setRouteType(fee.path("routeType").asText());
        res.setRouteTypeLabel(fee.path("routeTypeLabel").asText());
        res.setChargeableWeightGram(fee.path("chargeableWeightGram").asInt());
        res.setShippingFee(fee.path("shippingFee").asLong());
        try {
            JsonNode eta = fdeli.predictEta(body);
            res.setEstimatedDeliveryFrom(XmlDates.parse(eta.path("estimatedDeliveryFrom").asText(null)));
            res.setEstimatedDeliveryTo(XmlDates.parse(eta.path("estimatedDeliveryTo").asText(null)));
            res.setEtaSource(res.getEstimatedDeliveryFrom() != null ? EtaSource.ML_MODEL : EtaSource.UNAVAILABLE);
        } catch (DownstreamException etaDown) {
            res.setEtaSource(EtaSource.UNAVAILABLE);
        }
        return res;
    }

    public TrackShipmentResponse track(TrackShipmentRequest req) {
        JsonNode t = fdeli.track(req.getTrackingCode().trim());
        TrackShipmentResponse res = new TrackShipmentResponse();
        res.setTrackingCode(t.path("trackingCode").asText());
        res.setCurrentStatus(t.path("currentStatus").asText());
        res.setSenderDistrict(t.path("senderDistrict").asText(null));
        res.setReceiverDistrict(t.path("receiverDistrict").asText(null));
        res.setEstimatedDeliveryFrom(XmlDates.parse(t.path("estimatedDeliveryFrom").asText(null)));
        res.setEstimatedDeliveryTo(XmlDates.parse(t.path("estimatedDeliveryTo").asText(null)));
        for (JsonNode e : t.path("timeline")) {
            TrackingEvent ev = new TrackingEvent();
            ev.setStatus(e.path("status").asText());
            ev.setTitle(e.path("title").asText());
            ev.setDescription(e.path("description").asText(null));
            ev.setLocation(e.path("location").asText(null));
            ev.setOccurredAt(XmlDates.parse(e.path("occurredAt").asText(null)));
            if (ev.getOccurredAt() != null) res.getEvent().add(ev);
        }
        return res;
    }

    public CancelShipmentResponse cancel(CancelShipmentRequest req) {
        FdeliPort.Session session = fdeli.login(req.getCredentials().getUsername(), req.getCredentials().getPassword());
        if (!"ROLE_CUSTOMER".equals(session.role())) {
            throw PartnerException.client("ERR_NOT_A_SHOP_ACCOUNT", "Chỉ tài khoản Shop mới hủy được vận đơn của mình");
        }
        String reason = req.getReason() == null || req.getReason().isBlank() ? "Đối tác hủy qua SOAP" : req.getReason();
        JsonNode order = fdeli.cancelOrder(session.token(), req.getTrackingCode().trim(), reason);
        CancelShipmentResponse res = new CancelShipmentResponse();
        res.setTrackingCode(order.path("trackingCode").asText(req.getTrackingCode()));
        res.setOrderStatus(order.path("orderStatus").asText("CANCELLED"));
        res.setMessage("Đã hủy vận đơn");
        return res;
    }
}
