package com.flashsale.order.kafka.consumer;

import com.flashsale.order.entity.Order;
import com.flashsale.order.entity.Payment;
import com.flashsale.order.enums.OrderStatus;
import com.flashsale.order.enums.PaymentStatus;
import com.flashsale.order.kafka.event.PaymentResultEvent;
import com.flashsale.order.repository.OrderRepository;
import com.flashsale.order.repository.PaymentRepository;
import com.flashsale.order.service.InventoryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * Applies a payment result inside a real transaction. Kept separate from the
 * Kafka listener bean so Spring can proxy the transactional boundary.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentResultApplier {

    private final PaymentRepository paymentRepository;
    private final OrderRepository orderRepository;
    private final InventoryService inventoryService;

    @Transactional
    public void applyResult(PaymentResultEvent event, PaymentStatus resultStatus) {
        Optional<Payment> paymentOpt = paymentRepository.findById(event.paymentId());
        if (paymentOpt.isEmpty()) {
            log.warn("Received result for unknown payment {} (order {}); ignoring", event.paymentId(), event.orderId());
            return;
        }
        Payment payment = paymentOpt.get();

        if (payment.getStatus() == PaymentStatus.SUCCESS || payment.getStatus() == PaymentStatus.FAILED) {
            log.info("Payment {} already in terminal state {}; ignoring duplicate {} event", payment.getId(), payment.getStatus(), resultStatus);
            return;
        }

        payment.setStatus(resultStatus);
        payment.setGatewayReference(event.gatewayReference());
        payment.setFailureReason(event.reason());

        Optional<Order> orderOpt = orderRepository.findById(event.orderId());
        if (orderOpt.isEmpty()) {
            log.warn("Payment result {} references unknown order {}", event.paymentId(), event.orderId());
            return;
        }
        Order order = orderOpt.get();

        if (resultStatus == PaymentStatus.SUCCESS) {
            int updated = orderRepository.updateStatusIfCurrent(order.getId(), OrderStatus.PAYMENT_PENDING, OrderStatus.CONFIRMED, 1);
            if (updated == 0) {
                log.warn("Order {} was not in PAYMENT_PENDING when payment.success arrived (current may have expired); payment recorded as SUCCESS but order state left untouched for manual reconciliation", order.getId());
            } else {
                log.info("Order {} CONFIRMED via payment {}", order.getId(), payment.getId());
            }
        } else {
            int updated = orderRepository.updateStatusIfCurrent(order.getId(), OrderStatus.PAYMENT_PENDING, OrderStatus.PAYMENT_FAILED, null);
            if (updated > 0) {
                inventoryService.release(order.getProductId(), order.getUserId(), order.getQuantity());
                log.info("Order {} marked PAYMENT_FAILED, inventory released for retry", order.getId());
            } else {
                log.warn("Order {} was not in PAYMENT_PENDING when payment.failed arrived; leaving state as-is", order.getId());
            }
        }
    }
}
