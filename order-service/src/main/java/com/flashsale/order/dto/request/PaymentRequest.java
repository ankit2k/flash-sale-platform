package com.flashsale.order.dto.request;

import com.flashsale.order.enums.ForceStatus;
import com.flashsale.order.enums.PaymentMethod;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PaymentRequest {

    @NotBlank(message = "orderId is required")
    @Schema(example = "ORD-1001")
    private String orderId;

    @NotNull(message = "amount is required")
    @Positive(message = "amount must be positive")
    @Schema(example = "200000")
    private Long amount;

    @NotNull(message = "paymentMethod is required")
    @Schema(example = "UPI")
    private PaymentMethod paymentMethod;

    @Schema(example = "SUCCESS", description = "Testing-only override: SUCCESS or FAILED. Omit for random 80/20 simulation.")
    private ForceStatus forceStatus;
}
