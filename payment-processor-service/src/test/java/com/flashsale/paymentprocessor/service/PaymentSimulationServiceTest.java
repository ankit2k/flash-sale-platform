package com.flashsale.paymentprocessor.service;

import com.flashsale.paymentprocessor.entity.ProcessedPaymentEvent;
import com.flashsale.paymentprocessor.event.ForceStatus;
import com.flashsale.paymentprocessor.event.PaymentMethod;
import com.flashsale.paymentprocessor.event.PaymentRequestedEvent;
import com.flashsale.paymentprocessor.event.PaymentStatus;
import com.flashsale.paymentprocessor.kafka.producer.PaymentResultProducer;
import com.flashsale.paymentprocessor.repository.ProcessedPaymentEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PaymentSimulationServiceTest {

    @Mock
    private ProcessedPaymentEventRepository processedRepository;
    @Mock
    private PaymentResultProducer resultProducer;

    private PaymentSimulationService service;

    @BeforeEach
    void setUp() {
        service = new PaymentSimulationService(processedRepository, resultProducer);
        // Keep tests fast - simulated gateway latency would otherwise add up to 800ms per test.
        ReflectionTestUtils.setField(service, "minDelayMs", 1L);
        ReflectionTestUtils.setField(service, "maxDelayMs", 2L);
        ReflectionTestUtils.setField(service, "successRate", 0.8d);
    }

    private PaymentRequestedEvent event(ForceStatus forceStatus) {
        return new PaymentRequestedEvent("evt-1", "ORD-1", "PAY-1", 101L, 1L, 50_000L,
                PaymentMethod.UPI, forceStatus, LocalDateTime.now());
    }

    @Test
    void process_withForceStatusSuccess_publishesSuccessAndRecordsLedgerEntry() {
        when(processedRepository.findByOrderId("ORD-1")).thenReturn(Optional.empty());
        when(processedRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.process(event(ForceStatus.SUCCESS));

        verify(resultProducer).publishResult(any(), eq(PaymentStatus.SUCCESS), any(), isNull());
        verify(processedRepository).save(argThat(p -> p.getResult() == PaymentStatus.SUCCESS && p.getOrderId().equals("ORD-1")));
    }

    @Test
    void process_withForceStatusFailed_publishesFailedWithReason() {
        when(processedRepository.findByOrderId("ORD-1")).thenReturn(Optional.empty());
        when(processedRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.process(event(ForceStatus.FAILED));

        verify(resultProducer).publishResult(any(), eq(PaymentStatus.FAILED), any(), any());
        verify(processedRepository).save(argThat(p -> p.getResult() == PaymentStatus.FAILED));
    }

    @Test
    void process_duplicateEventForSameOrder_replaysExistingResultWithoutResimulating() {
        ProcessedPaymentEvent existing = ProcessedPaymentEvent.builder()
                .orderId("ORD-1").paymentId("PAY-1").result(PaymentStatus.SUCCESS).gatewayReference("GW-OLD").build();
        when(processedRepository.findByOrderId("ORD-1")).thenReturn(Optional.of(existing));

        service.process(event(null));

        verify(resultProducer).publishResult(any(), eq(PaymentStatus.SUCCESS), eq("GW-OLD"), isNull());
        verify(processedRepository, never()).save(any());
    }
}
