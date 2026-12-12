package vn.ptit.spx.orderservice.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import vn.ptit.spx.orderservice.service.SettlementService;

import java.util.List;
import java.util.Map;

/** UC22 → UC12: Miền 2 xác nhận tài xế đã nộp COD, Miền 1 chuyển trạng thái tiền của đơn sang REMITTED. */
@Component
@ConditionalOnProperty(name = "rabbitmq.enabled", havingValue = "true")
public class CodRemittedListener {

    private static final Logger log = LoggerFactory.getLogger(CodRemittedListener.class);
    private final SettlementService settlementService;

    public CodRemittedListener(SettlementService settlementService) {
        this.settlementService = settlementService;
    }

    @RabbitListener(queues = RabbitMqConfig.ORDER_COD_QUEUE)
    public void onCodRemitted(Map<String, Object> event) {
        try {
            Object codes = event.get("trackingCodes");
            List<String> list = codes instanceof List<?> l ? l.stream().map(String::valueOf).toList() : List.of();
            settlementService.markCodRemitted(list, String.valueOf(event.get("remittanceCode")));
        } catch (Exception ex) {
            log.error("Failed to process dispatch.cod.remitted: {}", ex.getMessage());
        }
    }
}
