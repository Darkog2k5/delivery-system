package vn.ptit.spx.orderservice.service;

import org.junit.jupiter.api.Test;
import vn.ptit.spx.orderservice.entity.Order;
import vn.ptit.spx.orderservice.messaging.OrderEventPublisher;
import vn.ptit.spx.orderservice.repository.OrderRepository;
import java.time.Instant;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EtaIncidentSyncTest {
    @Test
    void failureRecalculatesOnceAndHubSyncPreservesDeliveryFeedback() {
        var repo = mock(OrderRepository.class);
        var events = mock(OrderEventPublisher.class);
        var eta = mock(EtaPredictionClient.class);
        var feedback = mock(EtaFeedbackService.class);
        var service = new OrderService(repo, events, eta, "", mock(FeeConfigService.class),
                feedback, mock(OsrmRoadDistanceClient.class));
        var order = new Order();
        order.setOrderStatus("OUT_FOR_DELIVERY");
        order.setSenderDistrict("Quận 1");
        order.setReceiverDistrict("TP. Thủ Đức");
        order.setRouteType("INTRA_PROVINCE");
        order.setActualWeightGram(800);
        order.setLengthCm(10); order.setWidthCm(10); order.setHeightCm(10);
        order.setDistanceKm(12.5);
        when(repo.findByTrackingCodeIgnoreCase("TEST")).thenReturn(Optional.of(order));
        when(eta.predictOrFallback(anyString(), anyString(), anyInt(), anyDouble(), anyDouble(),
                anyDouble(), anyString(), anyDouble(), any(Instant.class)))
                .thenReturn(new EtaPredictionClient.EtaWindow("2027-01-03", "2027-01-04", "INTRA_PROVINCE", "MODEL"));
        service.syncFromDispatchEvent("TEST", "FAILED", "S", 1, "Absent", null, null, null, "HUB-TD");
        assertEquals("HUB-TD", order.getHubCode());
        assertEquals("2027-01-04", order.getEstimatedDeliveryTo());
        verify(events).publishEtaRecalculated(eq(order), anyString());
        service.syncFromDispatchEvent("TEST", "FAILED", "S", 1, "Absent", null, null, null, "HUB-TD");
        verifyNoMoreInteractions(events);
        var deliveredAt = Instant.parse("2027-01-03T10:00:00Z");
        service.syncFromDispatchEvent("TEST", "DELIVERED", "S", 2, null, null, null,
                deliveredAt.toString(), "HUB-Q1");
        verify(feedback).recordDelivered(order, deliveredAt);
        assertEquals("HUB-Q1", order.getHubCode());
    }
}
