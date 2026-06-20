package com.flashsale.order.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flashsale.order.dto.request.PaymentRequest;
import com.flashsale.order.dto.response.PaymentResponse;
import com.flashsale.order.entity.Order;
import com.flashsale.order.entity.Payment;
import com.flashsale.order.enums.OrderStatus;
import com.flashsale.order.enums.PaymentMethod;
import com.flashsale.order.enums.PaymentStatus;
import com.flashsale.order.exception.AmountMismatchException;
import com.flashsale.order.exception.InvalidOrderStateException;
import com.flashsale.order.exception.ResourceNotFoundException;
import com.flashsale.order.repository.OrderRepository;
import com.flashsale.order.repository.OutboxEventRepository;
import com.flashsale.order.repository.PaymentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PaymentInitiationTransactionTest {

    @Mock
    private PaymentRepository paymentRepository;
    @Mock
    private OrderRepository orderRepository;
    @Mock
    private OutboxEventRepository outboxEventRepository;

    private PaymentInitiationTransaction transaction;

    private Order pendingOrder;
    private PaymentRequest request;

    @BeforeEach
    void setUp() {
        transaction = new PaymentInitiationTransaction(paymentRepository, orderRepository, outboxEventRepository, new ObjectMapper());
        ReflectionTestUtils.setField(transaction, "paymentRequestedTopic", "payment.requested");

        pendingOrder = Order.builder()
                .id("ORD-ABC123").userId(101L).productId(1L).quantity(2)
                .amount(200_000L).status(OrderStatus.PENDING).idempotencyKey("order-key")
                .build();

        request = PaymentRequest.builder()
                .orderId("ORD-ABC123").amount(200_000L).paymentMethod(PaymentMethod.UPI).build();
    }

    @Test
    void execute_validPendingOrder_createsPaymentTransitionsOrderAndWritesOutboxEvent() {
        when(orderRepository.findById("ORD-ABC123")).thenReturn(Optional.of(pendingOrder));
        when(paymentRepository.findByOrderId("ORD-ABC123")).thenReturn(Optional.empty());
        when(paymentRepository.save(any(Payment.class))).thenAnswer(inv -> inv.getArgument(0));
        when(orderRepository.updateStatusIfCurrent("ORD-ABC123", OrderStatus.PENDING, OrderStatus.PAYMENT_PENDING, 1))
                .thenReturn(1);

        PaymentResponse response = transaction.execute(request, "pay-key-1");

        assertThat(response.getOrderId()).isEqualTo("ORD-ABC123");
        assertThat(response.getStatus()).isEqualTo(PaymentStatus.PROCESSING);
        verify(outboxEventRepository).save(any());
    }

    @Test
    void execute_orderNotPending_throwsInvalidOrderStateException() {
        pendingOrder.setStatus(OrderStatus.CONFIRMED);
        when(orderRepository.findById("ORD-ABC123")).thenReturn(Optional.of(pendingOrder));
        when(paymentRepository.findByOrderId("ORD-ABC123")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> transaction.execute(request, "pay-key-1"))
                .isInstanceOf(InvalidOrderStateException.class);

        verify(paymentRepository, never()).save(any());
        verify(outboxEventRepository, never()).save(any());
    }

    @Test
    void execute_amountMismatch_throwsAmountMismatchException() {
        PaymentRequest wrongAmount = PaymentRequest.builder()
                .orderId("ORD-ABC123").amount(999L).paymentMethod(PaymentMethod.UPI).build();
        when(orderRepository.findById("ORD-ABC123")).thenReturn(Optional.of(pendingOrder));
        when(paymentRepository.findByOrderId("ORD-ABC123")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> transaction.execute(wrongAmount, "pay-key-1"))
                .isInstanceOf(AmountMismatchException.class);

        verify(paymentRepository, never()).save(any());
    }

    @Test
    void execute_orderNotFound_throwsResourceNotFoundException() {
        when(orderRepository.findById("ORD-ABC123")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> transaction.execute(request, "pay-key-1"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void execute_paymentAlreadyExistsForOrder_returnsExistingPaymentIdempotently() {
        Payment existing = Payment.builder()
                .id("PAY-EXISTING").orderId("ORD-ABC123").amount(200_000L)
                .paymentMethod(PaymentMethod.UPI).status(PaymentStatus.SUCCESS).build();
        when(orderRepository.findById("ORD-ABC123")).thenReturn(Optional.of(pendingOrder));
        when(paymentRepository.findByOrderId("ORD-ABC123")).thenReturn(Optional.of(existing));

        PaymentResponse response = transaction.execute(request, "pay-key-1");

        assertThat(response.getPaymentId()).isEqualTo("PAY-EXISTING");
        assertThat(response.getStatus()).isEqualTo(PaymentStatus.SUCCESS);
        verify(paymentRepository, never()).save(any());
        verify(orderRepository, never()).updateStatusIfCurrent(any(), any(), any(), any());
    }
}
