package com.partnr.property.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PropertyResponse {
    private Long id;
    private BigDecimal price;
    private Integer bedrooms;
    private Integer bathrooms;
    private String regionOrigin;
    private Integer version;
    private Instant updatedAt;
}
