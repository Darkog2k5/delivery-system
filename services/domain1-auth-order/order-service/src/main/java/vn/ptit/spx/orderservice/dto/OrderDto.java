package vn.ptit.spx.orderservice.dto;

import vn.ptit.spx.orderservice.entity.Order;
import java.time.Instant;

public record OrderDto(
        Long id,
        String trackingCode,
        String customerCode,
        String customerName,
        String senderName,
        String senderPhone,
        String senderAddress,
        String senderDistrict,
        String receiverName,
        String receiverPhone,
        String receiverAddress,
        String receiverDistrict,
        String itemName,
        int actualWeightGram,
        double lengthCm,
        double widthCm,
        double heightCm,
        int volumetricWeightGram,
        int chargeableWeightGram,
        double distanceKm,
        long shippingFee,
        long codAmount,
        String note,
        String hubCode,
        String assignedShipperCode,
        String orderStatus,
        int deliveryAttempts,
        String failReason,
        String proofImageUrl,
        String receiverSignature,
        String estimatedDeliveryFrom,
        String estimatedDeliveryTo,
        String routeType,
        String cancelReason,
        String cancelledBy,
        Instant cancelledAt,
        Integer ratingStars,
        String ratingComment,
        String codStatus,
        String settlementCode,
        String paymentStatus,
        String paymentMethod,
        Instant paidAt,
        Instant createdAt,
        Instant updatedAt
) {
    public static OrderDto from(Order o) {
        return new OrderDto(
                o.getId(), o.getTrackingCode(), o.getCustomerCode(), o.getCustomerName(),
                o.getSenderName(), o.getSenderPhone(), o.getSenderAddress(), o.getSenderDistrict(),
                o.getReceiverName(), o.getReceiverPhone(), o.getReceiverAddress(), o.getReceiverDistrict(),
                o.getItemName(), o.getActualWeightGram(), o.getLengthCm(), o.getWidthCm(), o.getHeightCm(),
                o.getVolumetricWeightGram(), o.getChargeableWeightGram(), o.getDistanceKm(),
                o.getShippingFee(), o.getCodAmount(), o.getNote(), o.getHubCode(),
                o.getAssignedShipperCode(), o.getOrderStatus(), o.getDeliveryAttempts(),
                o.getFailReason(), o.getProofImageUrl(), o.getReceiverSignature(),
                o.getEstimatedDeliveryFrom(), o.getEstimatedDeliveryTo(), o.getRouteType(),
                o.getCancelReason(), o.getCancelledBy(), o.getCancelledAt(),
                o.getRatingStars(), o.getRatingComment(), o.getEffectiveCodStatus(), o.getSettlementCode(),
                o.isPaidOnline() ? "PAID" : "UNPAID", o.getPaymentMethod(), o.getPaidAt(),
                o.getCreatedAt(), o.getUpdatedAt()
        );
    }
}
