package com.flashsale.order.dto.response;

import com.flashsale.order.entity.Order;
import com.flashsale.order.enums.OrderStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderResponse {

    private String orderId;
    private Long userId;
    private Long productId;
    private Integer quantity;
    private Long amount;
    private OrderStatus status;
    private LocalDateTime reservationExpiresAt;
    private LocalDateTime createdAt;

    public static OrderResponse from(Order order) {
        return OrderResponse.builder()
                .orderId(order.getId())
                .userId(order.getUserId())
                .productId(order.getProductId())
                .quantity(order.getQuantity())
                .amount(order.getAmount())
                .status(order.getStatus())
                .reservationExpiresAt(order.getReservationExpiresAt())
                .createdAt(order.getCreatedAt())
                .build();
    }
}
