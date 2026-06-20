package com.flashsale.order.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flashsale.order.dto.request.PaymentRequest;
import com.flashsale.order.dto.response.PaymentResponse;
import com.flashsale.order.entity.Order;
import com.flashsale.order.entity.OutboxEvent;
import com.flashsale.order.entity.Payment;
import com.flashsale.order.enums.OrderStatus;
import com.flashsale.order.enums.OutboxStatus;
import com.flashsale.order.enums.PaymentStatus;
import com.flashsale.order.exception.AmountMismatchException;
import com.flashsale.order.exception.InvalidOrderStateException;
import com.flashsale.order.exception.ResourceNotFoundException;
import com.flashsale.order.kafka.event.PaymentRequestedEvent;
import com.flashsale.order.repository.OrderRepository;
import com.flashsale.order.repository.OutboxEventRepository;
import com.flashsale.order.repository.PaymentRepository;
import com.flashsale.order.util.IdGenerator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;

/**
 * Holds the single @Transactional boundary for "initiate payment": Payment row,
 * Order status transition, and the outbox event are all committed atomically to
 * MySQL in one go. Deliberately a separate Spring bean (not a private method on
 * PaymentService) so the @Transactional annotation is actually intercepted by
 * Spring's proxy - calling an @Transactional method on `this` from within the same
 * class silently skips the proxy and the transaction boundary would be a no-op.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentInitiationTransaction {

    private final PaymentRepository paymentRepository;
    private final OrderRepository orderRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;

    @Value("${app.kafka.topics.payment-requested}")
    private String paymentRequestedTopic;

    @Transactional
    public PaymentResponse execute(PaymentRequest request, String idempotencyKey) {
        Order order = orderRepository.findById(request.getOrderId())
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + request.getOrderId()));

        Optional<Payment> existingForOrder = paymentRepository.findByOrderId(order.getId());
        if (existingForOrder.isPresent()) {
            Payment existing = existingForOrder.get();
            log.info("Payment already exists for order {} (status={}); returning existing record", order.getId(), existing.getStatus());
            return PaymentResponse.from(existing);
        }

        if (order.getStatus() != OrderStatus.PENDING) {
            throw new InvalidOrderStateException(
                    "Only PENDING orders can be paid. Order " + order.getId() + " is " + order.getStatus());
        }

        if (!order.getAmount().equals(request.getAmount())) {
            throw new AmountMismatchException(
                    "Payment amount " + request.getAmount() + " does not match order amount " + order.getAmount());
        }

        String paymentId = IdGenerator.paymentId();
        Payment payment = Payment.builder()
                .id(paymentId)
                .orderId(order.getId())
                .amount(request.getAmount())
                .paymentMethod(request.getPaymentMethod())
                .status(PaymentStatus.PROCESSING)
                .forceStatus(request.getForceStatus())
                .idempotencyKey(idempotencyKey)
                .build();
        payment = paymentRepository.save(payment);

        int updated = orderRepository.updateStatusIfCurrent(order.getId(), OrderStatus.PENDING, OrderStatus.PAYMENT_PENDING, 1);
        if (updated == 0) {
            throw new InvalidOrderStateException(
                    "Order " + order.getId() + " state changed concurrently; cannot initiate payment now");
        }

        PaymentRequestedEvent event = new PaymentRequestedEvent(
                IdGenerator.eventId(), order.getId(), payment.getId(), order.getUserId(), order.getProductId(),
                payment.getAmount(), payment.getPaymentMethod(), payment.getForceStatus(), LocalDateTime.now());

        outboxEventRepository.save(OutboxEvent.builder()
                .aggregateId(order.getId())
                .topic(paymentRequestedTopic)
                .eventKey(order.getId())
                .payload(toJson(event))
                .status(OutboxStatus.PENDING)
                .retryCount(0)
                .build());

        log.info("Payment {} initiated for order {} (amount={}, method={}, forceStatus={})",
                payment.getId(), order.getId(), payment.getAmount(), payment.getPaymentMethod(), payment.getForceStatus());

        return PaymentResponse.from(payment);
    }

    private String toJson(Object o) {
        try {
            return objectMapper.writeValueAsString(o);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize outbox payload", e);
        }
    }
}
