package vn.ptit.spx.partner.endpoint;

import org.springframework.ws.server.endpoint.annotation.Endpoint;
import org.springframework.ws.server.endpoint.annotation.PayloadRoot;
import org.springframework.ws.server.endpoint.annotation.RequestPayload;
import org.springframework.ws.server.endpoint.annotation.ResponsePayload;
import vn.ptit.spx.partner.config.WebServiceConfig;
import vn.ptit.spx.partner.saga.CreateShipmentSaga;
import vn.ptit.spx.partner.service.PartnerQueryService;
import vn.ptit.spx.partner.ws.CalculateFeeRequest;
import vn.ptit.spx.partner.ws.CalculateFeeResponse;
import vn.ptit.spx.partner.ws.CancelShipmentRequest;
import vn.ptit.spx.partner.ws.CancelShipmentResponse;
import vn.ptit.spx.partner.ws.CreateShipmentRequest;
import vn.ptit.spx.partner.ws.CreateShipmentResponse;
import vn.ptit.spx.partner.ws.TrackShipmentRequest;
import vn.ptit.spx.partner.ws.TrackShipmentResponse;

/**
 * SOAP endpoint của FDeli Partner Service. Mỗi phương thức ứng với một operation trong WSDL,
 * định tuyến theo phần tử gốc của SOAP Body ({@code @PayloadRoot}).
 */
@Endpoint
public class PartnerEndpoint {

    private static final String NS = WebServiceConfig.NAMESPACE;

    private final PartnerQueryService queries;
    private final CreateShipmentSaga createShipmentSaga;

    public PartnerEndpoint(PartnerQueryService queries, CreateShipmentSaga createShipmentSaga) {
        this.queries = queries;
        this.createShipmentSaga = createShipmentSaga;
    }

    @PayloadRoot(namespace = NS, localPart = "CalculateFeeRequest")
    @ResponsePayload
    public CalculateFeeResponse calculateFee(@RequestPayload CalculateFeeRequest request) {
        return queries.calculateFee(request);
    }

    @PayloadRoot(namespace = NS, localPart = "CreateShipmentRequest")
    @ResponsePayload
    public CreateShipmentResponse createShipment(@RequestPayload CreateShipmentRequest request) {
        return createShipmentSaga.execute(request);
    }

    @PayloadRoot(namespace = NS, localPart = "TrackShipmentRequest")
    @ResponsePayload
    public TrackShipmentResponse trackShipment(@RequestPayload TrackShipmentRequest request) {
        return queries.track(request);
    }

    @PayloadRoot(namespace = NS, localPart = "CancelShipmentRequest")
    @ResponsePayload
    public CancelShipmentResponse cancelShipment(@RequestPayload CancelShipmentRequest request) {
        return queries.cancel(request);
    }
}
