package vn.ptit.spx.orderservice.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;
import vn.ptit.spx.orderservice.entity.Order;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Component
public class OrderEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(OrderEventPublisher.class);

    private final Optional<RabbitTemplate> rabbitTemplate;
    private final RestTemplate restTemplate = new RestTemplate();
    private final boolean rabbitEnabled;
    private final String dispatchEventUrl;
    private final String trackingEventUrl;
    private final String notificationUrl;

    public OrderEventPublisher(
            Optional<RabbitTemplate> rabbitTemplate,
            @Value("${rabbitmq.enabled:true}") boolean rabbitEnabled,
            @Value("${integration.dispatch-event-url}") String dispatchEventUrl,
            @Value("${integration.tracking-event-url}") String trackingEventUrl,
            @Value("${integration.notification-url:http://localhost:8084/api/notifications/internal/requests}") String notificationUrl
    ) {
        this.rabbitTemplate = rabbitTemplate;
        this.rabbitEnabled = rabbitEnabled;
        this.dispatchEventUrl = dispatchEventUrl;
        this.trackingEventUrl = trackingEventUrl;
        this.notificationUrl = notificationUrl;
    }

    /**
     * UC15 / UC32: Yêu cầu Miền 3 gửi thông báo tới một người dùng (in-app, kèm SMS/Email qua outbox nếu có channels).
     * Dùng cho các nghiệp vụ không gắn với hành trình: kết quả khiếu nại, kết toán COD, thanh toán online.
     */
    public void publishNotification(String targetUserCode, String title, String message, String trackingCode,
                                    String category, java.util.List<String> channels) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventId", UUID.randomUUID().toString());
        payload.put("eventType", "notification.requested");
        payload.put("targetUserCode", targetUserCode);
        payload.put("title", title);
        payload.put("message", message);
        payload.put("trackingCode", trackingCode);
        payload.put("category", category);
        payload.put("channels", channels == null ? java.util.List.of() : channels);
        payload.put("occurredAt", Instant.now().toString());

        if (rabbitEnabled && rabbitTemplate.isPresent()) {
            try {
                rabbitTemplate.get().convertAndSend(RabbitMqConfig.EXCHANGE_NAME, "notification.requested", payload);
                return;
            } catch (Exception ex) {
                log.warn("RabbitMQ publish notification failed, falling back to HTTP: {}", ex.getMessage());
            }
        }
        postHttp(notificationUrl, payload);
    }

    public void publishOrderCreated(Order order) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventId", UUID.randomUUID().toString());
        payload.put("eventType", "order.created");
        payload.put("trackingCode", order.getTrackingCode());
        payload.put("customerCode", order.getCustomerCode());
        payload.put("customerName", order.getCustomerName());
        payload.put("senderName", order.getSenderName());
        payload.put("senderPhone", order.getSenderPhone());
        payload.put("senderAddress", order.getSenderAddress());
        payload.put("senderDistrict", order.getSenderDistrict());
        payload.put("receiverName", order.getReceiverName());
        payload.put("receiverPhone", order.getReceiverPhone());
        payload.put("receiverAddress", order.getReceiverAddress());
        payload.put("receiverDistrict", order.getReceiverDistrict());
        payload.put("itemName", order.getItemName());
        payload.put("shippingFee", order.getShippingFee());
        payload.put("codAmount", order.getCodAmount());
        payload.put("hubCode", order.getHubCode());
        payload.put("destinationHubCode", vn.ptit.spx.orderservice.domain.LocationCatalog.getAll().stream()
                .filter(location -> location.district().equalsIgnoreCase(order.getReceiverDistrict()))
                .findFirst().map(vn.ptit.spx.orderservice.domain.LocationCatalog.DistrictLocation::hubCode).orElse(null));
        payload.put("orderStatus", order.getOrderStatus());
        payload.put("estimatedDeliveryFrom", order.getEstimatedDeliveryFrom());
        payload.put("estimatedDeliveryTo", order.getEstimatedDeliveryTo());
        payload.put("routeType", order.getRouteType());
        payload.put("location", order.getSenderDistrict());
        payload.put("description", "Đơn hàng đã được khởi tạo thành công tại " + order.getSenderDistrict());
        payload.put("occurredAt", Instant.now().toString());

        publish("order.created", payload);
    }

    /**
     * UC10: Phát sự kiện hủy đơn để Miền 2 (Điều phối) thu hồi đơn khỏi tài xế
     * và Miền 3 (Hành trình) ghi nhận mốc "Đơn hàng đã bị hủy".
     */
    public void publishOrderCancelled(Order order) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventId", UUID.randomUUID().toString());
        payload.put("eventType", "order.cancelled");
        payload.put("trackingCode", order.getTrackingCode());
        payload.put("customerCode", order.getCustomerCode());
        payload.put("orderStatus", order.getOrderStatus());
        payload.put("hubCode", order.getHubCode());
        payload.put("assignedShipperCode", order.getAssignedShipperCode());
        payload.put("cancelReason", order.getCancelReason());
        payload.put("location", order.getSenderDistrict());
        payload.put("description", "Đơn hàng đã bị hủy. Lý do: " + order.getCancelReason());
        payload.put("actorCode", order.getCancelledBy());
        payload.put("occurredAt", Instant.now().toString());

        publish("order.cancelled", payload);
    }

    /** Publish the revised delivery window after a failed attempt or a scheduled redelivery. */
    public void publishEtaRecalculated(Order order, String reason) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventId", UUID.randomUUID().toString());
        payload.put("eventType", "order.eta.recalculated");
        payload.put("trackingCode", order.getTrackingCode());
        payload.put("orderStatus", order.getOrderStatus());
        payload.put("hubCode", order.getHubCode());
        payload.put("assignedShipperCode", order.getAssignedShipperCode());
        payload.put("deliveryAttempts", order.getDeliveryAttempts());
        payload.put("failReason", order.getFailReason());
        payload.put("estimatedDeliveryFrom", order.getEstimatedDeliveryFrom());
        payload.put("estimatedDeliveryTo", order.getEstimatedDeliveryTo());
        payload.put("routeType", order.getRouteType());
        payload.put("location", order.getHubCode() != null ? order.getHubCode() : order.getReceiverDistrict());
        payload.put("description", reason + ": " + order.getEstimatedDeliveryFrom() + " - " + order.getEstimatedDeliveryTo());
        payload.put("actorCode", "ETA_AI");
        payload.put("occurredAt", Instant.now().toString());

        publish("order.eta.recalculated", payload);
    }

    private void publish(String routingKey, Map<String, Object> payload) {
        if (rabbitEnabled && rabbitTemplate.isPresent()) {
            try {
                rabbitTemplate.get().convertAndSend(RabbitMqConfig.EXCHANGE_NAME, routingKey, payload);
                return;
            } catch (Exception ex) {
                log.warn("RabbitMQ publish failed, falling back to HTTP integration: {}", ex.getMessage());
            }
        }

        postHttp(dispatchEventUrl, payload);
        postHttp(trackingEventUrl, payload);
    }

    private void postHttp(String url, Map<String, Object> payload) {
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            restTemplate.postForEntity(url, new HttpEntity<>(payload, headers), String.class);
        } catch (Exception ex) {
            log.warn("HTTP event fallback to {} failed: {}", url, ex.getMessage());
        }
    }
}
