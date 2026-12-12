package vn.ptit.spx.orderservice.service;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.TestPropertySource;
import vn.ptit.spx.orderservice.domain.WaybillStateMachine;
import vn.ptit.spx.orderservice.dto.CancelOrderRequest;
import vn.ptit.spx.orderservice.dto.OrderDto;
import vn.ptit.spx.orderservice.exception.ApiException;

import static org.junit.jupiter.api.Assertions.*;

/**
 * UC10: Hủy vận đơn. Dữ liệu mẫu (OrderDataSeeder):
 * FDL20260501001 (SHOP_01, CREATED), FDL20260501003 (SHOP_01, WAITING_FOR_PICKUP),
 * FDL20260501002 (SHOP_02, CREATED), FDL20260501005 (SHOP_02, PICKED_UP).
 */
@SpringBootTest
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:order_cancel_test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
        "rabbitmq.enabled=false",
        "integration.dispatch-event-url=http://127.0.0.1:1/none",
        "integration.tracking-event-url=http://127.0.0.1:1/none"
})
class OrderCancelTests {

    @Autowired
    private OrderService orderService;

    @Test
    void ownerCanCancelCreatedOrder() {
        OrderDto result = orderService.cancelOrder("FDL20260501001",
                new CancelOrderRequest("Khách đổi ý không mua nữa"), "SHOP_01", "ROLE_CUSTOMER");

        assertEquals(WaybillStateMachine.CANCELLED, result.orderStatus());
        assertEquals("Khách đổi ý không mua nữa", result.cancelReason());
        assertEquals("SHOP_01", result.cancelledBy());
        assertNotNull(result.cancelledAt());

        ApiException again = assertThrows(ApiException.class, () ->
                orderService.cancelOrder("FDL20260501001", null, "SHOP_01", "ROLE_CUSTOMER"));
        assertEquals("ERR_ORDER_ALREADY_CANCELLED", again.getErrorCode());
    }

    @Test
    void ownerCanCancelWaitingForPickupOrderWithDefaultReason() {
        OrderDto result = orderService.cancelOrder("FDL20260501003", null, "SHOP_01", "ROLE_CUSTOMER");
        assertEquals(WaybillStateMachine.CANCELLED, result.orderStatus());
        assertEquals("Shop chủ động hủy đơn", result.cancelReason());
    }

    @Test
    void otherShopCannotCancel() {
        ApiException ex = assertThrows(ApiException.class, () ->
                orderService.cancelOrder("FDL20260501002", null, "SHOP_01", "ROLE_CUSTOMER"));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatus());
        assertEquals("ERR_NOT_ORDER_OWNER", ex.getErrorCode());
    }

    @Test
    void cannotCancelAfterPickupEvenAsAdmin() {
        ApiException ex = assertThrows(ApiException.class, () ->
                orderService.cancelOrder("FDL20260501005", null, "ADMIN_01", "ROLE_ADMIN"));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatus());
        assertEquals("ERR_ORDER_NOT_CANCELLABLE", ex.getErrorCode());
    }

    @Test
    void dispatchCompensationRestoresStatusAndClearsCancelInfo() {
        orderService.cancelOrder("FDL20260501002", null, "ADMIN_01", "ROLE_ADMIN");
        // Miền Điều phối báo tài xế đã lấy hàng trước khi nhận được lệnh hủy
        orderService.syncFromDispatchEvent("FDL20260501002", "PICKED_UP", "SHIPPER_02", null, null, null, null);

        OrderDto after = orderService.getOrderByTrackingCode("FDL20260501002");
        assertEquals(WaybillStateMachine.PICKED_UP, after.orderStatus());
        assertNull(after.cancelReason());
        assertNull(after.cancelledAt());
    }

    @Test
    void stateMachineTreatsCancelledAsTerminal() {
        assertDoesNotThrow(() -> WaybillStateMachine.validateTransition("CREATED", "CANCELLED", 0));
        assertDoesNotThrow(() -> WaybillStateMachine.validateTransition("WAITING_FOR_PICKUP", "CANCELLED", 0));
        ApiException fromPicked = assertThrows(ApiException.class, () ->
                WaybillStateMachine.validateTransition("PICKED_UP", "CANCELLED", 0));
        assertEquals("ERR_INVALID_STATE_TRANSITION", fromPicked.getErrorCode());
        ApiException fromCancelled = assertThrows(ApiException.class, () ->
                WaybillStateMachine.validateTransition("CANCELLED", "WAITING_FOR_PICKUP", 0));
        assertEquals("ERR_INVALID_STATE_TRANSITION", fromCancelled.getErrorCode());
    }
}
