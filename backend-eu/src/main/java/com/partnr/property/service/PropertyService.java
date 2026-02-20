package com.partnr.property.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.partnr.property.dto.PropertyEvent;
import com.partnr.property.dto.PropertyResponse;
import com.partnr.property.dto.UpdatePropertyRequest;
import com.partnr.property.entity.IdempotencyKey;
import com.partnr.property.entity.Property;
import com.partnr.property.exception.ConflictException;
import com.partnr.property.exception.DuplicateRequestException;
import com.partnr.property.exception.PropertyNotFoundException;
import com.partnr.property.kafka.PropertyEventConsumer;
import com.partnr.property.kafka.PropertyEventProducer;
import com.partnr.property.repository.IdempotencyKeyRepository;
import com.partnr.property.repository.PropertyRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Slf4j
@Service
@RequiredArgsConstructor
public class PropertyService {

    private final PropertyRepository propertyRepository;
    private final IdempotencyKeyRepository idempotencyKeyRepository;
    private final PropertyEventProducer eventProducer;
    private final PropertyEventConsumer eventConsumer;
    private final ObjectMapper objectMapper;

    @Value("${app.region}")
    private String region;

    /**
     * Updates a property with optimistic locking and idempotency.
     *
     * @param id          property id
     * @param request     new price and expected version
     * @param requestId   X-Request-ID header for idempotency
     * @return updated property response
     * @throws DuplicateRequestException if requestId already processed (422)
     * @throws PropertyNotFoundException if property not found (404)
     * @throws ConflictException         if version mismatch (409)
     */
    @Transactional
    public PropertyResponse updateProperty(Long id, UpdatePropertyRequest request, String requestId) {

        // ── 1. Idempotency check ─────────────────────────────────────────────
        if (requestId != null && !requestId.isBlank()) {
            var existing = idempotencyKeyRepository.findById(requestId);
            if (existing.isPresent()) {
                log.info("Duplicate request detected: requestId={}", requestId);
                try {
                    PropertyResponse cachedResponse = objectMapper.readValue(
                            existing.get().getResponseBody(), PropertyResponse.class);
                    throw new DuplicateRequestException(
                            "Duplicate request: X-Request-ID=" + requestId + " already processed.",
                            cachedResponse
                    );
                } catch (JsonProcessingException e) {
                    throw new DuplicateRequestException(
                            "Duplicate request: X-Request-ID=" + requestId, null);
                }
            }
        }

        // ── 2. Fetch property ────────────────────────────────────────────────
        Property property = propertyRepository.findById(id)
                .orElseThrow(() -> new PropertyNotFoundException("Property not found: id=" + id));

        // ── 3. Optimistic locking update ─────────────────────────────────────
        int expectedVersion = request.getVersion();
        int newVersion = expectedVersion + 1;
        Instant now = Instant.now();

        int rowsUpdated = propertyRepository.updateWithOptimisticLock(
                id, request.getPrice(), expectedVersion, newVersion, now);

        if (rowsUpdated == 0) {
            throw new ConflictException(
                    "Version conflict: expected version=" + expectedVersion
                    + " but current version=" + property.getVersion()
                    + ". Re-fetch the record and retry with the latest version."
            );
        }

        // ── 4. Reload updated property ───────────────────────────────────────
        Property updated = propertyRepository.findById(id)
                .orElseThrow(() -> new PropertyNotFoundException("Property not found after update: id=" + id));

        PropertyResponse response = toResponse(updated);

        // ── 5. Store idempotency key ─────────────────────────────────────────
        if (requestId != null && !requestId.isBlank()) {
            try {
                IdempotencyKey idempotencyKey = IdempotencyKey.builder()
                        .requestId(requestId)
                        .responseBody(objectMapper.writeValueAsString(response))
                        .responseStatus(200)
                        .build();
                idempotencyKeyRepository.save(idempotencyKey);
            } catch (JsonProcessingException e) {
                log.error("Failed to serialize response for idempotency store", e);
            }
        }

        // ── 6. Publish Kafka event ────────────────────────────────────────────
        PropertyEvent event = PropertyEvent.builder()
                .id(updated.getId())
                .price(updated.getPrice())
                .bedrooms(updated.getBedrooms())
                .bathrooms(updated.getBathrooms())
                .regionOrigin(region)
                .version(updated.getVersion())
                .updatedAt(updated.getUpdatedAt())
                .build();
        eventProducer.publishPropertyUpdate(event);

        log.info("Property updated: id={}, region={}, newVersion={}", id, region, newVersion);
        return response;
    }

    /**
     * Returns current replication lag: difference between now and the
     * timestamp of the last Kafka message consumed from the other region.
     */
    public double getReplicationLagSeconds() {
        Instant lastConsumed = eventConsumer.getLastConsumedAt();
        if (lastConsumed == null) {
            return 0.0;
        }
        long millis = Instant.now().toEpochMilli() - lastConsumed.toEpochMilli();
        return millis / 1000.0;
    }

    private PropertyResponse toResponse(Property property) {
        return PropertyResponse.builder()
                .id(property.getId())
                .price(property.getPrice())
                .bedrooms(property.getBedrooms())
                .bathrooms(property.getBathrooms())
                .regionOrigin(property.getRegionOrigin())
                .version(property.getVersion())
                .updatedAt(property.getUpdatedAt())
                .build();
    }
}
