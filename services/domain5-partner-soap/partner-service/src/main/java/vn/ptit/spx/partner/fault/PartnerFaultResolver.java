package vn.ptit.spx.partner.fault;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.oxm.jaxb.Jaxb2Marshaller;
import org.springframework.ws.context.MessageContext;
import org.springframework.ws.server.endpoint.AbstractEndpointExceptionResolver;
import org.springframework.ws.soap.SoapBody;
import org.springframework.ws.soap.SoapFault;
import org.springframework.ws.soap.SoapMessage;
import vn.ptit.spx.partner.downstream.DownstreamException;
import vn.ptit.spx.partner.ws.PartnerError;

import java.util.Locale;

/**
 * Chuyển mọi exception của endpoint thành SOAP Fault chuẩn:
 * faultcode Client/Server + faultstring tiếng Việt + &lt;detail&gt;&lt;PartnerError&gt; (errorCode, message, saga).
 */
public class PartnerFaultResolver extends AbstractEndpointExceptionResolver {

    private static final Logger log = LoggerFactory.getLogger(PartnerFaultResolver.class);
    private static final Locale VI = Locale.forLanguageTag("vi");

    private final Jaxb2Marshaller marshaller;

    public PartnerFaultResolver(Jaxb2Marshaller marshaller) {
        this.marshaller = marshaller;
        setOrder(Ordered.HIGHEST_PRECEDENCE);
    }

    @Override
    protected boolean resolveExceptionInternal(MessageContext messageContext, Object endpoint, Exception ex) {
        PartnerException pe = toPartnerException(ex);
        SoapBody body = ((SoapMessage) messageContext.getResponse()).getSoapBody();
        SoapFault fault = pe.getFaultType() == PartnerException.FaultType.CLIENT
                ? body.addClientOrSenderFault(pe.getMessage(), VI)
                : body.addServerOrReceiverFault(pe.getMessage(), VI);

        PartnerError detail = new PartnerError();
        detail.setErrorCode(pe.getErrorCode());
        detail.setMessage(pe.getMessage());
        detail.setSaga(pe.getSaga());
        try {
            marshaller.marshal(detail, fault.addFaultDetail().getResult());
        } catch (Exception marshalError) {
            log.warn("Không ghi được chi tiết SOAP Fault: {}", marshalError.getMessage());
        }
        return true;
    }

    private PartnerException toPartnerException(Exception ex) {
        if (ex instanceof PartnerException pe) return pe;
        if (ex instanceof DownstreamException de) {
            return new PartnerException(de.isClientError() ? PartnerException.FaultType.CLIENT : PartnerException.FaultType.SERVER,
                    de.getErrorCode(), de.getMessage());
        }
        log.error("Lỗi không xử lý trong Partner Service", ex);
        return new PartnerException(PartnerException.FaultType.SERVER, "ERR_INTERNAL",
                "Lỗi hệ thống FDeli, vui lòng thử lại sau");
    }
}
