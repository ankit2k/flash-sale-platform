package com.flashsale.paymentprocessor.repository;

import com.flashsale.paymentprocessor.entity.ProcessedPaymentEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ProcessedPaymentEventRepository extends JpaRepository<ProcessedPaymentEvent, Long> {

    Optional<ProcessedPaymentEvent> findByOrderId(String orderId);
}
