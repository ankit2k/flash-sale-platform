package com.flashsale.order.service;

import com.flashsale.order.dto.request.PaymentRequest;
import com.flashsale.order.dto.response.ApiResult;
import com.flashsale.order.dto.response.PaymentResponse;
import com.flashsale.order.entity.Payment;
import com.flashsale.order.enums.IdempotencyRequestType;
import com.flashsale.order.exception.ResourceNotFoundException;
import com.flashsale.order.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentService {

    private final PaymentRepository paymentRepository;
    private final IdempotencyService idempotencyService;
    private final PaymentInitiationTransaction paymentInitiationTransaction;

    public ApiResult<PaymentResponse> initiatePayment(PaymentRequest request, String idempotencyKey) {
        IdempotencyClaim claim = idempotencyService.claim(idempotencyKey, IdempotencyRequestType.PAYMENT_INITIATE, request);
        if (!claim.fresh()) {
            return new ApiResult<>(idempotencyService.readCached(claim.cachedBody(), PaymentResponse.class), claim.cachedStatus());
        }

        try {
            PaymentResponse response = paymentInitiationTransaction.execute(request, idempotencyKey);
            idempotencyService.complete(claim.recordId(), 202, response);
            return new ApiResult<>(response, 202);
        } catch (RuntimeException ex) {
            idempotencyService.releaseOnFailure(claim.recordId());
            throw ex;
        }
    }

    @Transactional(readOnly = true)
    public PaymentResponse getPayment(String paymentId) {
        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found: " + paymentId));
        return PaymentResponse.from(payment);
    }
}
