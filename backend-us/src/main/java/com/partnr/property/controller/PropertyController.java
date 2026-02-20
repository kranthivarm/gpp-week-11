package com.partnr.property.controller;

import com.partnr.property.dto.PropertyResponse;
import com.partnr.property.dto.ReplicationLagResponse;
import com.partnr.property.dto.UpdatePropertyRequest;
import com.partnr.property.service.PropertyService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * REST controller for property operations.
 *
 * Routes (via NGINX prefix stripping):
 *   PUT  /{region}/properties/{id}    — update a property
 *   GET  /{region}/health             — health check
 *   GET  /{region}/replication-lag   — replication lag
 */
@Slf4j
@RestController
@RequiredArgsConstructor
public class PropertyController {

    private final PropertyService propertyService;

    @Value("${app.region}")
    private String region;

    /**
     * PUT /{region}/properties/{id}
     *
     * Updates a property's price using optimistic locking.
     * Requires X-Request-ID header for idempotency.
     *
     * Request body: { "price": 500000.00, "version": 1 }
     * Response 200: { "id": ..., "price": ..., "version": ..., "updated_at": ... }
     * Response 409: version conflict
     * Response 422: duplicate request (same X-Request-ID)
     */
    @PutMapping("/{region}/properties/{id}")
    public ResponseEntity<PropertyResponse> updateProperty(
            @PathVariable("region") String pathRegion,
            @PathVariable("id") Long id,
            @Valid @RequestBody UpdatePropertyRequest request,
            @RequestHeader(value = "X-Request-ID", required = false) String requestId
    ) {
        log.info("PUT /{}/properties/{} | requestId={} | body={}", pathRegion, id, requestId, request);
        PropertyResponse response = propertyService.updateProperty(id, request, requestId);
        return ResponseEntity.ok(response);
    }

    /**
     * GET /{region}/health
     * Health check endpoint used by NGINX and Docker healthcheck.
     */
    @GetMapping("/{region}/health")
    public ResponseEntity<Map<String, String>> health(@PathVariable("region") String pathRegion) {
        return ResponseEntity.ok(Map.of(
                "status", "UP",
                "region", region,
                "requestedRegion", pathRegion
        ));
    }

    /**
     * GET /{region}/replication-lag
     * Returns the time in seconds since the last Kafka message was consumed
     * from the other region (cross-region replication lag).
     */
    @GetMapping("/{region}/replication-lag")
    public ResponseEntity<ReplicationLagResponse> replicationLag(
            @PathVariable("region") String pathRegion
    ) {
        double lagSeconds = propertyService.getReplicationLagSeconds();
        log.info("GET /{}/replication-lag → lag_seconds={}", pathRegion, lagSeconds);
        return ResponseEntity.ok(new ReplicationLagResponse(lagSeconds));
    }
}
