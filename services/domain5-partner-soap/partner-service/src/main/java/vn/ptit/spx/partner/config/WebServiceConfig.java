package vn.ptit.spx.partner.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.oxm.jaxb.Jaxb2Marshaller;
import org.springframework.ws.config.annotation.WsConfigurer;
import org.springframework.ws.server.EndpointInterceptor;
import org.springframework.ws.server.endpoint.adapter.method.MethodArgumentResolver;
import org.springframework.ws.server.endpoint.adapter.method.MethodReturnValueHandler;
import org.springframework.ws.soap.server.endpoint.interceptor.PayloadValidatingInterceptor;
import org.springframework.ws.wsdl.wsdl11.DefaultWsdl11Definition;
import org.springframework.xml.xsd.SimpleXsdSchema;
import org.springframework.xml.xsd.XsdSchema;
import vn.ptit.spx.partner.fault.PartnerFaultResolver;

import java.util.List;

/**
 * Cấu hình SOAP (Spring-WS, contract-first):
 * <ul>
 *   <li>WSDL 1.1 sinh tự động từ {@code xsd/partner.xsd}: GET /ws/partner.wsdl</li>
 *   <li>Endpoint SOAP: POST /ws/partner (SOAP 1.1)</li>
 *   <li>Kiểm tra mọi request theo XSD trước khi vào endpoint (sai kiểu/thiếu trường -> SOAP Fault Client)</li>
 * </ul>
 */
@Configuration
public class WebServiceConfig implements WsConfigurer {

    public static final String NAMESPACE = "http://fdeli.vn/ws/partner/v1";

    @Bean
    public XsdSchema partnerSchema() {
        return new SimpleXsdSchema(new ClassPathResource("xsd/partner.xsd"));
    }

    /** Bean tên "partner" -> WSDL phục vụ tại /ws/partner.wsdl */
    @Bean(name = "partner")
    public DefaultWsdl11Definition partnerWsdl(XsdSchema partnerSchema) {
        DefaultWsdl11Definition wsdl = new DefaultWsdl11Definition();
        wsdl.setPortTypeName("PartnerPort");
        wsdl.setServiceName("FDeliPartnerService");
        wsdl.setLocationUri("/ws/partner");
        wsdl.setTargetNamespace(NAMESPACE);
        wsdl.setSchema(partnerSchema);
        return wsdl;
    }

    @Bean
    public Jaxb2Marshaller partnerMarshaller() {
        Jaxb2Marshaller marshaller = new Jaxb2Marshaller();
        marshaller.setPackagesToScan("vn.ptit.spx.partner.ws");
        return marshaller;
    }

    @Bean
    public PartnerFaultResolver partnerFaultResolver(Jaxb2Marshaller partnerMarshaller) {
        return new PartnerFaultResolver(partnerMarshaller);
    }

    @Override
    public void addInterceptors(List<EndpointInterceptor> interceptors) {
        PayloadValidatingInterceptor validator = new PayloadValidatingInterceptor();
        validator.setXsdSchema(partnerSchema());
        validator.setValidateRequest(true);
        validator.setValidateResponse(false);
        interceptors.add(validator);
    }

    @Override
    public void addArgumentResolvers(List<MethodArgumentResolver> argumentResolvers) {
        // dùng resolver mặc định (JAXB2)
    }

    @Override
    public void addReturnValueHandlers(List<MethodReturnValueHandler> returnValueHandlers) {
        // dùng handler mặc định (JAXB2)
    }
}
