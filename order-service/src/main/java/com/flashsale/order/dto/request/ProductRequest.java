package com.flashsale.order.dto.request;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProductRequest {

    @NotBlank(message = "name is required")
    @Schema(example = "iPhone 17")
    private String name;

    @NotNull(message = "price is required")
    @Positive(message = "price must be positive")
    @Schema(example = "100000", description = "Price per unit in minor currency units (e.g. paise)")
    private Long price;

    @NotNull(message = "stock is required")
    @Min(value = 0, message = "stock cannot be negative")
    @Schema(example = "100")
    private Integer stock;

    @NotNull(message = "saleStartTime is required")
    @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")
    @Schema(example = "2026-06-01T10:00:00")
    private LocalDateTime saleStartTime;

    @NotNull(message = "saleEndTime is required")
    @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")
    @Schema(example = "2026-06-01T12:00:00")
    private LocalDateTime saleEndTime;

    @AssertTrue(message = "saleEndTime must be after saleStartTime")
    @Schema(hidden = true)
    public boolean isWindowValid() {
        return saleStartTime == null || saleEndTime == null || saleEndTime.isAfter(saleStartTime);
    }
}
