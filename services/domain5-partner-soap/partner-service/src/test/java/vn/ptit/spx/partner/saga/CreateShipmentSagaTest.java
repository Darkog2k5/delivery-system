package vn.ptit.spx.partner.saga;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import vn.ptit.spx.partner.downstream.DownstreamException;
import vn.ptit.spx.partner.downstream.FdeliPort;
import vn.ptit.spx.partner.fault.PartnerException;
import vn.ptit.spx.partner.ws.*;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Orchestrated saga: thứ tự gọi dịch vụ, bù trừ khi lỗi, và phân loại SOAP Fault. */
class CreateShipmentSagaTest {

    private static final ObjectMapper M = new ObjectMapper();
    private FdeliPort fdeli;

    private static JsonNode json(String s) {
        try {
            return M.readTree(s);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @BeforeEach
    void setUp() {
        fdeli = mock(FdeliPort.class);
        when(fdeli.login("SHOP_01", "123456")).thenReturn(new FdeliPort.Session("tok", "SHOP_01", "ROLE_CUSTOMER"));
        when(fdeli.calculateFee(any())).thenReturn(json("{\"shippingFee\":32500,\"distanceKm\":4.8,\"routeTypeLabel\":\"Nội thành\"}"));
        when(fdeli.createOrder(eq("tok"), any())).thenReturn(json(
                "{\"trackingCode\":\"FDLTEST01\",\"orderStatus\":\"CREATED\",\"shippingFee\":32500,"
                        + "\"estimatedDeliveryFrom\":\"2026-12-20\",\"estimatedDeliveryTo\":\"2026-12-21\"}"));
        when(fdeli.getLabel("tok", "FDLTEST01")).thenReturn(json("{\"barcodeFormat\":\"CODE128\",\"barcodeValue\":\"FDLTEST01\",\"qrTrackingUrl\":\"http://x/t/FDLTEST01\"}"));
        when(fdeli.createPayment("tok", "FDLTEST01")).thenReturn(json("{\"txnRef\":\"PAY1\",\"amount\":32500,\"paymentUrl\":\"http://pay/PAY1\"}"));
    }

    private CreateShipmentRequest request() {
        CreateShipmentRequest r = new CreateShipmentRequest();
        Credentials c = new Credentials();
        c.setUsername("SHOP_01");
        c.setPassword("123456");
        r.setCredentials(c);
        Contact sender = new Contact();
        sender.setAddress("120 Lê Lợi");
        sender.setDistrict("Quận 1");
        r.setSender(sender);
        Contact receiver = new Contact();
        receiver.setName("Nguyễn Văn A");
        receiver.setPhone("0909111222");
        receiver.setAddress("88 Võ Văn Ngân");
        receiver.setDistrict("Quận 5");
        r.setReceiver(receiver);
        Parcel p = new Parcel();
        p.setItemName("Áo thun");
        p.setWeightGram(500);
        p.setLengthCm(20);
        p.setWidthCm(15);
        p.setHeightCm(10);
        r.setParcel(p);
        return r;
    }

    private static List<String> steps(SagaLog log) {
        return log.getStep().stream().map(s -> s.getName().value() + ":" + s.getStatus().value()).toList();
    }

    @Test
    void happyPath_runsAllStepsInOrder() {
        CreateShipmentRequest req = request();
        req.setPrepayOnline(true);
        CreateShipmentResponse res = new CreateShipmentSaga(fdeli, false).execute(req);

        assertEquals("FDLTEST01", res.getTrackingCode());
        assertEquals("http://pay/PAY1", res.getPaymentUrl());
        assertEquals(2026, res.getEstimatedDeliveryFrom().getYear());
        assertEquals(SagaStatus.COMPLETED, res.getSaga().getStatus());
        assertEquals(List.of("AUTHENTICATE:DONE", "QUOTE:DONE", "CREATE_ORDER:DONE", "OPEN_PAYMENT:DONE", "ISSUE_LABEL:DONE"),
                steps(res.getSaga()));
        verify(fdeli, never()).cancelOrder(any(), any(), any());
    }

    @Test
    void failureAfterOrderCreated_compensatesByCancellingOrder() {
        when(fdeli.getLabel("tok", "FDLTEST01")).thenThrow(new DownstreamException("order-service", 503, "Order Service không phản hồi", "ERR_SERVICE_UNAVAILABLE"));

        PartnerException ex = assertThrows(PartnerException.class, () -> new CreateShipmentSaga(fdeli, false).execute(request()));

        verify(fdeli).cancelOrder(eq("tok"), eq("FDLTEST01"), anyString());
        assertEquals(PartnerException.FaultType.SERVER, ex.getFaultType());
        assertEquals(SagaStatus.COMPENSATED, ex.getSaga().getStatus());
        assertEquals(List.of("AUTHENTICATE:DONE", "QUOTE:DONE", "CREATE_ORDER:DONE", "OPEN_PAYMENT:SKIPPED",
                "ISSUE_LABEL:FAILED", "COMPENSATE_CANCEL_ORDER:COMPENSATED"), steps(ex.getSaga()));
    }

    @Test
    void demoFailAtStep_onlyWhenEnabled() {
        CreateShipmentRequest req = request();
        req.setDemoFailAtStep(SagaStepName.ISSUE_LABEL);

        PartnerException disabled = assertThrows(PartnerException.class, () -> new CreateShipmentSaga(fdeli, false).execute(req));
        assertEquals("ERR_DEMO_FAULTS_DISABLED", disabled.getErrorCode());
        verify(fdeli, never()).createOrder(any(), any());

        PartnerException injected = assertThrows(PartnerException.class, () -> new CreateShipmentSaga(fdeli, true).execute(req));
        assertEquals("ERR_DEMO_INJECTED_FAILURE", injected.getErrorCode());
        assertEquals(SagaStatus.COMPENSATED, injected.getSaga().getStatus());
        verify(fdeli, never()).getLabel(any(), any());
        verify(fdeli).cancelOrder(eq("tok"), eq("FDLTEST01"), anyString());
    }

    @Test
    void feeAboveLimit_failsBeforeAnySideEffect() {
        CreateShipmentRequest req = request();
        req.setMaxAcceptableFee(30_000L);

        PartnerException ex = assertThrows(PartnerException.class, () -> new CreateShipmentSaga(fdeli, false).execute(req));
        assertEquals("ERR_FEE_EXCEEDS_LIMIT", ex.getErrorCode());
        assertEquals(PartnerException.FaultType.CLIENT, ex.getFaultType());
        assertEquals(SagaStatus.FAILED, ex.getSaga().getStatus(), "Chưa tạo đơn nên không có gì để bù trừ");
        verify(fdeli, never()).createOrder(any(), any());
    }

    @Test
    void nonShopAccount_isRejectedAsClientFault() {
        when(fdeli.login("SHIPPER_01", "123456")).thenReturn(new FdeliPort.Session("t2", "SHIPPER_01", "ROLE_SHIPPER"));
        CreateShipmentRequest req = request();
        req.getCredentials().setUsername("SHIPPER_01");

        PartnerException ex = assertThrows(PartnerException.class, () -> new CreateShipmentSaga(fdeli, false).execute(req));
        assertEquals("ERR_NOT_A_SHOP_ACCOUNT", ex.getErrorCode());
        assertEquals(PartnerException.FaultType.CLIENT, ex.getFaultType());
        verify(fdeli, never()).calculateFee(any());
    }

    @Test
    void wrongPassword_mapsDownstream401ToClientFault() {
        when(fdeli.login("SHOP_01", "sai")).thenThrow(new DownstreamException("user-service", 401, "Sai mật khẩu", "ERR_INVALID_CREDENTIALS"));
        CreateShipmentRequest req = request();
        req.getCredentials().setPassword("sai");

        PartnerException ex = assertThrows(PartnerException.class, () -> new CreateShipmentSaga(fdeli, false).execute(req));
        assertEquals("ERR_INVALID_CREDENTIALS", ex.getErrorCode());
        assertEquals(PartnerException.FaultType.CLIENT, ex.getFaultType());
        assertEquals(SagaStatus.FAILED, ex.getSaga().getStatus());
    }
}
