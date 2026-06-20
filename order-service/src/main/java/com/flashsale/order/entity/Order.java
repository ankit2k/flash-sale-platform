package com.flashsale.order.entity;

import com.flashsale.order.enums.OrderStatus;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

@Entity
@Table(
        name = "orders",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_orders_idempotency_key", columnNames = "idempotency_key"),
                // A user may hold at most one non-terminal-failed order per product at a time.
                // Combined with the Redis "purchased" flag, this enforces "one successful
                // purchase per user per product" while still allowing a retry after
                // PAYMENT_FAILED / EXPIRED (the flag + this row are released on failure).
                @UniqueConstraint(name = "uk_orders_user_product_active", columnNames = {"user_id", "product_id", "active_guard"})
        }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Order {

    @Id
    @Column(length = 40)
    private String id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "product_id", nullable = false)
    private Long productId;

    @Column(nullable = false)
    private Integer quantity;

    /** quantity * product.price, captured at creation time (minor currency units). */
    @Column(nullable = false)
    private Long amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private OrderStatus status;

    @Column(name = "idempotency_key", nullable = false, length = 100)
    private String idempotencyKey;

    /**
     * Synthetic column used only to scope the partial-unique constraint above.
     * Always 1 while the order is PENDING/PAYMENT_PENDING/PAYMENT_SUCCESS/CONFIRMED
     * (i.e. "active / successful"), set to NULL once FAILED/EXPIRED so the row no
     * longer occupies the (user, product) uniqueness slot and a retry can succeed.
     * NULL is not compared by the unique index in MySQL/InnoDB, which is exactly the
     * "release on failure" behaviour we want.
     */
    @Column(name = "active_guard")
    private Integer activeGuard;

    @Column(name = "reservation_expires_at")
    private LocalDateTime reservationExpiresAt;

    @Version
    private Long version;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    public void markActive() {
        this.activeGuard = 1;
    }

    public void releaseActiveGuard() {
        this.activeGuard = null;
    }
}
