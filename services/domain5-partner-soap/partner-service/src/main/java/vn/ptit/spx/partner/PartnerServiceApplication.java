package vn.ptit.spx.partner;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Domain 5 – FDeli Partner Integration Service.
 * Cung cấp dịch vụ SOAP (WSDL contract-first) cho đối tác bên ngoài, đứng trước các dịch vụ REST nội bộ
 * và điều phối (orchestrate) nghiệp vụ tạo vận đơn nhiều bước theo mô hình Saga có bù trừ.
 */
@SpringBootApplication
public class PartnerServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(PartnerServiceApplication.class, args);
    }
}
