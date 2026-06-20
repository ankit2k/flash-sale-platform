package com.flashsale.order.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

/**
 * Product master record. {@code stock} reflects the durable, last-known-good
 * inventory count. During an active sale window, the authoritative, real-time
 * count lives in Redis (see {@link com.flashsale.order.service.InventoryService})
 * because it must support atomic check-and-decrement under heavy concurrency;
 * this column is the source of truth used to (re)seed Redis and for reporting.
 */
@Entity
@Table(name = "products")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Product {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 255)
    private String name;

    /** Price per unit, in minor currency units (e.g. paise), to avoid floating point error. */
    @Column(nullable = false)
    private Long price;

    /** Total inventory made available for the sale. */
    @Column(nullable = false)
    private Integer stock;

    @Column(name = "sale_start_time", nullable = false)
    private LocalDateTime saleStartTime;

    @Column(name = "sale_end_time", nullable = false)
    private LocalDateTime saleEndTime;

    @Version
    private Long version;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    public boolean isSaleActive(LocalDateTime now) {
        return !now.isBefore(saleStartTime) && !now.isAfter(saleEndTime);
    }
}
