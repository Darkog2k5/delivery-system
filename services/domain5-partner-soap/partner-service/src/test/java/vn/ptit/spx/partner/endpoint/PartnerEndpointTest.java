package vn.ptit.spx.partner.endpoint;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.ApplicationContext;
import org.springframework.ws.test.server.MockWebServiceClient;
import org.springframework.ws.wsdl.wsdl11.DefaultWsdl11Definition;
import org.springframework.xml.transform.StringSource;
import vn.ptit.spx.partner.downstream.DownstreamException;
import vn.ptit.spx.partner.downstream.FdeliPort;

import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.stream.StreamResult;
import java.io.StringWriter;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.ws.test.server.RequestCreators.withPayload;
import static org.springframework.ws.test.server.ResponseMatchers.*;

/** Kiểm thử SOAP end-to-end trong service: WSDL, định tuyến @PayloadRoot, kiểm tra XSD và SOAP Fault. */
@SpringBootTest
class PartnerEndpointTest {

    private static final String NS = "http://fdeli.vn/ws/partner/v1";
    private static final Map<String, String> NSMAP = Map.of("p", NS);

    @Autowired private ApplicationContext context;
    @MockBean private FdeliPort fdeli;
    private MockWebServiceClient client;

    @BeforeEach
    void setUp() throws Exception {
        client = MockWebServiceClient.createClient(context);
        ObjectMapper m = new ObjectMapper();
        when(fdeli.calculateFee(any())).thenReturn(m.readTree(
                "{\"distanceKm\":4.82,\"routeType\":\"INTRA_PROVINCE\",\"routeTypeLabel\":\"Nội tỉnh\",\"chargeableWeightGram\":600,\"shippingFee\":32500}"));
        when(fdeli.predictEta(any())).thenReturn(m.readTree(
                "{\"estimatedDeliveryFrom\":\"2026-12-20\",\"estimatedDeliveryTo\":\"2026-12-21\"}"));
    }

    @Test
    void wsdlIsGeneratedFromXsd_withAllOperations() throws Exception {
        DefaultWsdl11Definition def = context.getBean("partner", DefaultWsdl11Definition.class);
        StringWriter out = new StringWriter();
        Transformer t = TransformerFactory.newInstance().newTransformer();
        t.transform(def.getSource(), new StreamResult(out));
        String wsdl = out.toString();
        for (String op : new String[]{"CalculateFee", "CreateShipment", "TrackShipment", "CancelShipment"}) {
            assertTrue(wsdl.contains("operation name=\"" + op + "\""), "WSDL thiếu operation " + op);
        }
        assertTrue(wsdl.contains("FDeliPartnerService"));
    }

    @Test
    void calculateFee_composesOrderAndEtaServices() {
        client.sendRequest(withPayload(new StringSource("""
                <p:CalculateFeeRequest xmlns:p="http://fdeli.vn/ws/partner/v1">
                  <p:senderDistrict>Quận 1</p:senderDistrict>
                  <p:receiverDistrict>Quận 5</p:receiverDistrict>
                  <p:weightGram>500</p:weightGram>
                  <p:lengthCm>20</p:lengthCm>
                  <p:widthCm>15</p:widthCm>
                  <p:heightCm>10</p:heightCm>
                </p:CalculateFeeRequest>""")))
                .andExpect(noFault())
                .andExpect(xpath("/p:CalculateFeeResponse/p:shippingFee", NSMAP).evaluatesTo(32500))
                .andExpect(xpath("/p:CalculateFeeResponse/p:estimatedDeliveryFrom", NSMAP).evaluatesTo("2026-12-20"))
                .andExpect(xpath("/p:CalculateFeeResponse/p:etaSource", NSMAP).evaluatesTo("ML_MODEL"));
    }

    @Test
    void calculateFee_stillWorksWhenEtaServiceDown() {
        when(fdeli.predictEta(any())).thenThrow(new DownstreamException("eta-service", 503, "down", "ERR_SERVICE_UNAVAILABLE"));
        client.sendRequest(withPayload(new StringSource("""
                <p:CalculateFeeRequest xmlns:p="http://fdeli.vn/ws/partner/v1">
                  <p:senderDistrict>Quận 1</p:senderDistrict><p:receiverDistrict>Quận 5</p:receiverDistrict>
                  <p:weightGram>500</p:weightGram><p:lengthCm>20</p:lengthCm><p:widthCm>15</p:widthCm><p:heightCm>10</p:heightCm>
                </p:CalculateFeeRequest>""")))
                .andExpect(noFault())
                .andExpect(xpath("/p:CalculateFeeResponse/p:etaSource", NSMAP).evaluatesTo("UNAVAILABLE"));
    }

    @Test
    void invalidPayload_isRejectedBySchemaValidation() {
        // weightGram âm và thiếu heightCm -> vi phạm XSD, bị chặn trước khi vào endpoint
        client.sendRequest(withPayload(new StringSource("""
                <p:CalculateFeeRequest xmlns:p="http://fdeli.vn/ws/partner/v1">
                  <p:senderDistrict>Quận 1</p:senderDistrict><p:receiverDistrict>Quận 5</p:receiverDistrict>
                  <p:weightGram>-5</p:weightGram><p:lengthCm>20</p:lengthCm><p:widthCm>15</p:widthCm>
                </p:CalculateFeeRequest>""")))
                .andExpect(clientOrSenderFault());
    }

    @Test
    void businessError_returnsSoapFaultWithPartnerErrorDetail() {
        when(fdeli.login("SHOP_01", "sai")).thenThrow(new DownstreamException("user-service", 401, "Sai tài khoản hoặc mật khẩu", "ERR_INVALID_CREDENTIALS"));
        client.sendRequest(withPayload(new StringSource("""
                <p:CancelShipmentRequest xmlns:p="http://fdeli.vn/ws/partner/v1">
                  <p:credentials><p:username>SHOP_01</p:username><p:password>sai</p:password></p:credentials>
                  <p:trackingCode>FDL1</p:trackingCode>
                </p:CancelShipmentRequest>""")))
                .andExpect(clientOrSenderFault("Sai tài khoản hoặc mật khẩu"));
    }
}
