package vn.ptit.spx.orderservice.messaging;

import org.springframework.amqp.core.*;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnProperty(name = "rabbitmq.enabled", havingValue = "true")
public class RabbitMqConfig {

    public static final String EXCHANGE_NAME = "spx.events.exchange";
    public static final String ORDER_STATUS_SYNC_QUEUE = "spx.order.status.sync.queue";
    /** UC22: sự kiện bưu cục xác nhận tài xế nộp tiền COD. */
    public static final String ORDER_COD_QUEUE = "spx.order.cod.remitted.queue";

    @Bean
    public Queue orderCodQueue() {
        return QueueBuilder.durable(ORDER_COD_QUEUE).build();
    }

    @Bean
    public Binding bindOrderCod(Queue orderCodQueue, TopicExchange spxEventsExchange) {
        return BindingBuilder.bind(orderCodQueue).to(spxEventsExchange).with("dispatch.cod.remitted");
    }

    @Bean
    public TopicExchange spxEventsExchange() {
        return ExchangeBuilder.topicExchange(EXCHANGE_NAME).durable(true).build();
    }

    @Bean
    public Queue orderStatusSyncQueue() {
        return QueueBuilder.durable(ORDER_STATUS_SYNC_QUEUE).build();
    }

    @Bean
    public Binding bindOrderStatusSync(Queue orderStatusSyncQueue, TopicExchange spxEventsExchange) {
        return BindingBuilder.bind(orderStatusSyncQueue)
                .to(spxEventsExchange)
                .with("dispatch.status.updated");
    }

    @Bean
    public MessageConverter jackson2JsonMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }
}
