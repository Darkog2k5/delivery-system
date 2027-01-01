package vn.ptit.spx.orderservice.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.ptit.spx.orderservice.domain.LocationCatalog;
import vn.ptit.spx.orderservice.domain.ShippingFeeCalculator;
import vn.ptit.spx.orderservice.domain.WaybillStateMachine;
import vn.ptit.spx.orderservice.dto.*;
import vn.ptit.spx.orderservice.entity.Order;
import vn.ptit.spx.orderservice.exception.ApiException;
import vn.ptit.spx.orderservice.messaging.OrderEventPublisher;
import vn.ptit.spx.orderservice.repository.OrderRepository;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Objects;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;

@Service
public class OrderService {

    private static final DateTimeFormatter DATE_PREFIX = DateTimeFormatter.ofPattern("yyyyMMdd");
    /** Bỏ 0/O và 1/I/L để khách đọc mã qua điện thoại không bị nhầm. 31^8 ≈ 8,5 × 10^11 mã mỗi ngày. */
    static final String TRACKING_ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ";
    static final int TRACKING_RANDOM_LENGTH = 8;
    private static final SecureRandom TRACKING_RANDOM = new SecureRandom();

    private final OrderRepository orderRepository;
    private final OrderEventPublisher orderEventPublisher;
    private final EtaPredictionClient etaPredictionClient;
    private final String publicTrackBaseUrl;
    private final FeeConfigService feeConfigService;

    public OrderService(
            OrderRepository orderRepository,
            OrderEventPublisher orderEventPublisher,
            EtaPredictionClient etaPredictionClient,
            @Value("${integration.public-track-base-url:http://localhost:3000/track}") String publicTrackBaseUrl,
            FeeConfigService feeConfigService
    ) {
        this.orderRepository = orderRepository;
        this.orderEventPublisher = orderEventPublisher;
        this.etaPredictionClient = etaPredictionClient;
        this.publicTrackBaseUrl = publicTrackBaseUrl;
        this.feeConfigService = feeConfigService;
    }

    public ShippingFeeCalculator.FeeCalculationResult calculateFee(CalculateFeeRequest request) {
        return ShippingFeeCalculator.calculate(
                request.senderDistrict(),
                request.receiverDistrict(),
                request.resolvedWeightGram(),
                request.weightKg(),
                request.lengthCm(),
                request.widthCm(),
                request.heightCm(),
                feeConfigService.currentRule()
        );
    }

    @Transactional
    public OrderDto createOrder(
            CreateOrderRequest req,
            String customerCode,
            String encodedCustomerName,
            String customerPhone
    ) {
        ShippingFeeCalculator.FeeCalculationResult fee = ShippingFeeCalculator.calculate(
                req.senderDistrict(),
                req.receiverDistrict(),
                req.resolvedWeightGram(),
                req.weightKg(),
                req.lengthCm(),
                req.widthCm(),
                req.heightCm(),
                feeConfigService.currentRule()
        );

        String decodedCustomerName = decodeName(encodedCustomerName, "Shop Khách hàng");
        String resolvedCustomerCode = (customerCode != null && !customerCode.isBlank()) ? customerCode : "SHOP_GUEST";

        double l = req.lengthCm() != null && req.lengthCm() > 0 ? req.lengthCm() : 10.0;
        double w = req.widthCm() != null && req.widthCm() > 0 ? req.widthCm() : 10.0;
        double h = req.heightCm() != null && req.heightCm() > 0 ? req.heightCm() : 10.0;

        String resolvedSenderDistrict = LocationCatalog.resolveOrThrow(req.senderDistrict(), "senderDistrict").district();
        String resolvedReceiverDistrict = LocationCatalog.resolveOrThrow(req.receiverDistrict(), "receiverDistrict").district();

        EtaPredictionClient.EtaWindow eta = etaPredictionClient.predictOrFallback(
                resolvedSenderDistrict,
                resolvedReceiverDistrict,
                fee.actualWeightGram(),
                l,
                w,
                h,
                fee.routeType()
        );

        Order order = new Order();
        order.setTrackingCode(generateUniqueTrackingCode());
        order.setCustomerCode(resolvedCustomerCode);
        order.setCustomerName(decodedCustomerName);
        order.setSenderName(req.senderName() != null && !req.senderName().isBlank() ? req.senderName().trim() : decodedCustomerName);
        order.setSenderPhone(req.senderPhone() != null && !req.senderPhone().isBlank() ? req.senderPhone().trim() : (customerPhone != null ? customerPhone : ""));
        order.setSenderAddress(req.senderAddress().trim());
        order.setSenderDistrict(resolvedSenderDistrict);
        order.setReceiverName(req.receiverName().trim());
        order.setReceiverPhone(req.receiverPhone().trim());
        order.setReceiverAddress(req.receiverAddress().trim());
        order.setReceiverDistrict(resolvedReceiverDistrict);
        order.setItemName(req.itemName().trim());
        order.setActualWeightGram(fee.actualWeightGram());
        order.setLengthCm(l);
        order.setWidthCm(w);
        order.setHeightCm(h);
        order.setVolumetricWeightGram(fee.volumetricWeightGram());
        order.setChargeableWeightGram(fee.chargeableWeightGram());
        order.setDistanceKm(fee.distanceKm());
        order.setShippingFee(fee.shippingFee());
        order.setCodAmount(req.codAmount() != null ? req.codAmount() : 0L);
        order.setNote(req.note());
        order.setHubCode(fee.originHubCode());
        order.setOrderStatus(WaybillStateMachine.CREATED);
        order.setDeliveryAttempts(0);
        order.setEstimatedDeliveryFrom(eta.estimatedDeliveryFrom());
        order.setEstimatedDeliveryTo(eta.estimatedDeliveryTo());
        order.setRouteType(eta.routeType());
        order.setCodStatus(order.getCodAmount() > 0 ? CodStatus.PENDING : CodStatus.NONE);
        order.setPaymentStatus("UNPAID");

        Order saved = orderRepository.save(order);
        orderEventPublisher.publishOrderCreated(saved);
        return OrderDto.from(saved);
    }

    public List<OrderDto> listMyOrders(String customerCode) {
        return orderRepository.findByCustomerCodeOrderByCreatedAtDesc(customerCode)
                .stream().map(OrderDto::from).toList();
    }

    public List<OrderDto> listAllOrders() {
        return orderRepository.findAllByOrderByCreatedAtDesc()
                .stream().map(OrderDto::from).toList();
    }

    public OrderDto getOrderByTrackingCode(String trackingCode) {
        Order order = findOrderOrThrow(trackingCode);
        return OrderDto.from(order);
    }

    public OrderLabelDto getShippingLabel(String trackingCode) {
        Order o = findOrderOrThrow(trackingCode);
        String qrUrl = publicTrackBaseUrl + "?code=" + o.getTrackingCode();
        return new OrderLabelDto(
                o.getTrackingCode(),
                "CODE128",
                o.getTrackingCode(),
                qrUrl,
                "100x150",
                o.getHubCode(),
                o.getSenderName(),
                o.getSenderPhone(),
                o.getSenderAddress() + ", " + o.getSenderDistrict(),
                o.getReceiverName(),
                o.getReceiverPhone(),
                o.getReceiverAddress() + ", " + o.getReceiverDistrict(),
                o.getItemName(),
                o.getChargeableWeightGram(),
                o.getCodAmount(),
                o.getShippingFee(),
                o.getNote(),
                o.getOrderStatus(),
                o.getEstimatedDeliveryFrom(),
                o.getEstimatedDeliveryTo(),
                o.getRouteType(),
                o.getCreatedAt()
        );
    }

    @Transactional
    public OrderDto updateOrderStatus(String trackingCode, OrderStatusUpdateRequest req) {
        Order order = findOrderOrThrow(trackingCode);
        WaybillStateMachine.validateTransition(order.getOrderStatus(), req.targetStatus(), order.getDeliveryAttempts());

        order.setOrderStatus(req.targetStatus());
        if (req.assignedShipperCode() != null && !req.assignedShipperCode().isBlank()) {
            order.setAssignedShipperCode(req.assignedShipperCode());
        }
        if (WaybillStateMachine.FAILED.equals(req.targetStatus())) {
            int nextAttempts = req.deliveryAttempts() != null ? req.deliveryAttempts() : order.getDeliveryAttempts() + 1;
            order.setDeliveryAttempts(nextAttempts);
            order.setFailReason(req.failReason());
        }
        if (req.proofImageUrl() != null) order.setProofImageUrl(req.proofImageUrl());
        if (req.receiverSignature() != null) order.setReceiverSignature(req.receiverSignature());

        return OrderDto.from(orderRepository.save(order));
    }

    /**
     * UC10: Shop hủy vận đơn khi hàng chưa được lấy (CREATED / WAITING_FOR_PICKUP).
     * Chỉ chủ đơn (Shop) hoặc Quản trị viên được hủy. Sau khi hủy, sự kiện order.cancelled
     * được phát sang Miền Điều phối và Miền Hành trình (Choreography SAGA).
     */
    @Transactional
    public OrderDto cancelOrder(String trackingCode, CancelOrderRequest req, String actorCode, String actorRole) {
        Order order = findOrderOrThrow(trackingCode);

        boolean isAdmin = "ROLE_ADMIN".equals(actorRole);
        boolean isOwner = actorCode != null && actorCode.equalsIgnoreCase(order.getCustomerCode());
        if (!isAdmin && !isOwner) {
            throw new ApiException(HttpStatus.FORBIDDEN,
                    "Bạn chỉ được hủy vận đơn do chính Shop của mình tạo",
                    "ERR_NOT_ORDER_OWNER",
                    "trackingCode");
        }

        if (WaybillStateMachine.CANCELLED.equals(order.getOrderStatus())) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Vận đơn đã được hủy trước đó",
                    "ERR_ORDER_ALREADY_CANCELLED",
                    "trackingCode");
        }
        if (!WaybillStateMachine.isCancellable(order.getOrderStatus())) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Không thể hủy vận đơn ở trạng thái " + order.getOrderStatus()
                            + ". Chỉ được hủy khi tài xế chưa lấy hàng.",
                    "ERR_ORDER_NOT_CANCELLABLE",
                    "trackingCode");
        }

        String reason = req != null && req.reason() != null && !req.reason().isBlank()
                ? req.reason().trim()
                : "Shop chủ động hủy đơn";

        order.setOrderStatus(WaybillStateMachine.CANCELLED);
        order.setCancelReason(reason);
        order.setCancelledBy(actorCode != null && !actorCode.isBlank() ? actorCode : "SYSTEM");
        order.setCancelledAt(Instant.now());

        Order saved = orderRepository.save(order);
        orderEventPublisher.publishOrderCancelled(saved);
        return OrderDto.from(saved);
    }

    @Transactional
    public void syncFromDispatchEvent(String trackingCode, String newStatus, String shipperCode, Integer attempts, String failReason, String proofImageUrl, String signature) {
        syncFromDispatchEvent(trackingCode, newStatus, shipperCode, attempts, failReason, proofImageUrl, signature, null);
    }

    @Transactional
    public void syncFromDispatchEvent(String trackingCode, String newStatus, String shipperCode, Integer attempts, String failReason, String proofImageUrl, String signature, String hubCode) {
        syncFromDispatchEvent(trackingCode, newStatus, shipperCode, attempts, failReason,
                proofImageUrl, signature, hubCode, null);
    }

    @Transactional
    public void syncFromDispatchEvent(String trackingCode, String newStatus, String shipperCode,
                                      Integer attempts, String failReason, String proofImageUrl,
                                      String signature, String hubCode, String redeliveryAt) {
        orderRepository.findByTrackingCodeIgnoreCase(trackingCode).ifPresent(order -> {
            String previousStatus = order.getOrderStatus();
            boolean newlyFailed = WaybillStateMachine.FAILED.equals(newStatus)
                    && !WaybillStateMachine.FAILED.equals(previousStatus);
            if (newStatus != null && !newStatus.isBlank() && !newStatus.equals(order.getOrderStatus())) {
                if (WaybillStateMachine.CANCELLED.equals(order.getOrderStatus())) {
                    // SAGA compensation (UC10): Miền Điều phối từ chối hủy vì tài xế đã lấy hàng trước đó
                    order.setCancelReason(null);
                    order.setCancelledBy(null);
                    order.setCancelledAt(null);
                }
                order.setOrderStatus(newStatus);
                // UC12: Shipper giao thành công -> tiền COD đang nằm trong tay tài xế
                if (WaybillStateMachine.DELIVERED.equals(newStatus) && order.getCodAmount() > 0
                        && (order.getCodStatus() == null || CodStatus.PENDING.equals(order.getCodStatus()))) {
                    order.setCodStatus(CodStatus.COLLECTED);
                }
            }
            if (shipperCode != null && !shipperCode.isBlank()) {
                order.setAssignedShipperCode(shipperCode);
            }
            if (hubCode != null && !hubCode.isBlank()) {
                order.setHubCode(hubCode);
            }
            if (attempts != null) {
                order.setDeliveryAttempts(attempts);
            }
            if (failReason != null) {
                order.setFailReason(failReason);
            }
            if (proofImageUrl != null) {
                order.setProofImageUrl(proofImageUrl);
            }
            if (signature != null) {
                order.setReceiverSignature(signature);
            }

            boolean hasRedeliverySchedule = WaybillStateMachine.FAILED.equals(newStatus)
                    && redeliveryAt != null && !redeliveryAt.isBlank();
            boolean etaChanged = false;
            if (newlyFailed || hasRedeliverySchedule) {
                Instant referenceTime = hasRedeliverySchedule ? Instant.parse(redeliveryAt) : Instant.now();
                EtaPredictionClient.EtaWindow eta = etaPredictionClient.predictOrFallback(
                        order.getSenderDistrict(), order.getReceiverDistrict(), order.getActualWeightGram(),
                        order.getLengthCm(), order.getWidthCm(), order.getHeightCm(), order.getRouteType(),
                        referenceTime);
                etaChanged = !Objects.equals(order.getEstimatedDeliveryFrom(), eta.estimatedDeliveryFrom())
                        || !Objects.equals(order.getEstimatedDeliveryTo(), eta.estimatedDeliveryTo());
                order.setEstimatedDeliveryFrom(eta.estimatedDeliveryFrom());
                order.setEstimatedDeliveryTo(eta.estimatedDeliveryTo());
                order.setRouteType(eta.routeType());
            }

            orderRepository.save(order);
            if (newlyFailed || (hasRedeliverySchedule && etaChanged)) {
                String reason = hasRedeliverySchedule
                        ? "AI đã tính lại ngày giao dự kiến theo lịch giao lại " + redeliveryAt
                        : "AI đã tính lại ngày giao dự kiến sau sự cố giao hàng lần " + order.getDeliveryAttempts();
                orderEventPublisher.publishEtaRecalculated(order, reason);
            }
        });
    }

    private Order findOrderOrThrow(String trackingCode) {
        return orderRepository.findByTrackingCodeIgnoreCase(trackingCode.trim())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                        "Không tìm thấy vận đơn với mã: " + trackingCode,
                        "ERR_ORDER_NOT_FOUND",
                        "trackingCode"));
    }

    private String generateUniqueTrackingCode() {
        String datePart = LocalDate.now().format(DATE_PREFIX);
        String candidate;
        do {
            candidate = "FDL" + datePart + randomTrackingSuffix();
        } while (orderRepository.existsByTrackingCodeIgnoreCase(candidate));
        return candidate;
    }

    /** Phần ngẫu nhiên khó đoán của mã vận đơn: không thể quét lần lượt các mã trên trang tra cứu công khai. */
    static String randomTrackingSuffix() {
        StringBuilder sb = new StringBuilder(TRACKING_RANDOM_LENGTH);
        for (int i = 0; i < TRACKING_RANDOM_LENGTH; i++) {
            sb.append(TRACKING_ALPHABET.charAt(TRACKING_RANDOM.nextInt(TRACKING_ALPHABET.length())));
        }
        return sb.toString();
    }

    private String decodeName(String value, String fallback) {
        if (value == null || value.isBlank()) return fallback;
        try {
            return URLDecoder.decode(value, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return value;
        }
    }
}
