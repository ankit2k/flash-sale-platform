package com.flashsale.order.service;

import com.flashsale.order.dto.request.PaymentRequest;
import com.flashsale.order.dto.response.ApiResult;
import com.flashsale.order.dto.response.PaymentResponse;
import com.flashsale.order.entity.Payment;
import com.flashsale.order.enums.IdempotencyRequestType;
import com.flashsale.order.enums.PaymentMethod;
import com.flashsale.order.enums.PaymentStatus;
import com.flashsale.order.repository.PaymentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

    @Mock
    private PaymentRepository paymentRepository;
    @Mock
    private IdempotencyService idempotencyService;
    @Mock
    private PaymentInitiationTransaction paymentInitiationTransaction;

    private PaymentService paymentService;

    private PaymentRequest request;

    @BeforeEach
    void setUp() {
        paymentService = new PaymentService(paymentRepository, idempotencyService, paymentInitiationTransaction);
        request = PaymentRequest.builder()
                .orderId("ORD-ABC123")
                .amount(200_000L)
                .paymentMethod(PaymentMethod.UPI)
                .build();
    }

    @Test
    void initiatePayment_freshClaim_delegatesToTransactionAndCachesResponse() {
        when(idempotencyService.claim(eq("idem-1"), eq(IdempotencyRequestType.PAYMENT_INITIATE), any()))
                .thenReturn(IdempotencyClaim.fresh(7L));

        PaymentResponse expected = PaymentResponse.builder()
                .paymentId("PAY-XYZ").orderId("ORD-ABC123").amount(200_000L)
                .paymentMethod(PaymentMethod.UPI).status(PaymentStatus.PROCESSING).build();
        when(paymentInitiationTransaction.execute(request, "idem-1")).thenReturn(expected);

        ApiResult<PaymentResponse> result = paymentService.initiatePayment(request, "idem-1");

        assertThat(result.status()).isEqualTo(202);
        assertThat(result.body().getPaymentId()).isEqualTo("PAY-XYZ");
        verify(idempotencyService).complete(eq(7L), eq(202), eq(expected));
    }

    @Test
    void initiatePayment_duplicateKey_returnsCachedResponseWithoutRunningTransaction() {
        when(idempotencyService.claim(eq("idem-1"), eq(IdempotencyRequestType.PAYMENT_INITIATE), any()))
                .thenReturn(IdempotencyClaim.cached(202, "{\"paymentId\":\"PAY-XYZ\"}"));
        PaymentResponse cached = PaymentResponse.builder().paymentId("PAY-XYZ").build();
        when(idempotencyService.readCached("{\"paymentId\":\"PAY-XYZ\"}", PaymentResponse.class)).thenReturn(cached);

        ApiResult<PaymentResponse> result = paymentService.initiatePayment(request, "idem-1");

        assertThat(result.status()).isEqualTo(202);
        assertThat(result.body().getPaymentId()).isEqualTo("PAY-XYZ");
        verifyNoInteractions(paymentInitiationTransaction);
    }

    @Test
    void getPayment_returnsMappedResponse() {
        Payment payment = Payment.builder()
                .id("PAY-XYZ").orderId("ORD-ABC123").amount(200_000L)
                .paymentMethod(PaymentMethod.UPI).status(PaymentStatus.SUCCESS).build();
        when(paymentRepository.findById("PAY-XYZ")).thenReturn(java.util.Optional.of(payment));

        PaymentResponse response = paymentService.getPayment("PAY-XYZ");

        assertThat(response.getPaymentId()).isEqualTo("PAY-XYZ");
        assertThat(response.getStatus()).isEqualTo(PaymentStatus.SUCCESS);
    }
}
