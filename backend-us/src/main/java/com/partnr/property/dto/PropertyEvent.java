package com.partnr.property.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Kafka message schema for the property-updates topic.
 * Must match the specification:
 * {
 *   "id": 123,
 *   "price": 500000.00,
 *   "bedrooms": 3,
 *   "bathrooms": 2,
 *   "region_origin": "us",
 *   "version": 2,
 *   "updated_at": "YYYY-MM-DDTHH:MM:SS.sssZ"
 * }
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PropertyEvent {

    private Long id;
    private BigDecimal price;
    private Integer bedrooms;
    private Integer bathrooms;

    @JsonProperty("region_origin")
    private String regionOrigin;

    private Integer version;

    @JsonProperty("updated_at")
    private Instant updatedAt;
}
