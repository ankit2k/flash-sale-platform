package com.flashsale.paymentprocessor.entity;

import com.flashsale.paymentprocessor.event.PaymentStatus;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

/**
 * Records that a given orderId's payment.requested has already been processed and
 * what the outcome was. This is what makes the gateway emulation idempotent: a
 * duplicate payment.requested delivery (Scenario 4) is detected here and the
 * previously-computed result is republished rather than re-simulating a fresh
 * (potentially different) random outcome.
 */
@Entity
@Table(name = "processed_payment_events",
       uniqueConstraints = @UniqueConstraint(name = "uk_processed_order_id", columnNames = "order_id"))
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProcessedPaymentEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_id", nullable = false, length = 40)
    private String orderId;

    @Column(name = "payment_id", nullable = false, length = 40)
    private String paymentId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PaymentStatus result;

    @Column(name = "gateway_reference", length = 100)
    private String gatewayReference;

    @CreationTimestamp
    @Column(name = "processed_at", updatable = false)
    private LocalDateTime processedAt;
}
