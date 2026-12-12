package vn.ptit.spx.orderservice.dto;

import jakarta.validation.constraints.Size;

/** UC10: Yêu cầu hủy vận đơn của Shop (lý do có thể bỏ trống). */
public record CancelOrderRequest(
        @Size(max = 255, message = "Lý do hủy tối đa 255 ký tự")
        String reason
) {}
