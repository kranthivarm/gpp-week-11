package com.partnr.property.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class UpdatePropertyRequest {

    @NotNull(message = "price is required")
    @DecimalMin(value = "0.01", message = "price must be positive")
    private BigDecimal price;

    @NotNull(message = "version is required")
    private Integer version;
}
