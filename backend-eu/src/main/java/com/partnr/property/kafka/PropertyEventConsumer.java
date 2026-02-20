package com.partnr.property.kafka;

import com.partnr.property.dto.PropertyEvent;
import com.partnr.property.repository.PropertyRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

@Slf4j
@Service
@RequiredArgsConstructor
public class PropertyEventConsumer {

    private final PropertyRepository propertyRepository;

    @Value("${app.region}")
    private String region;

    /**
     * Tracks the timestamp of the last consumed message for replication lag calculation.
     */
    private final AtomicReference<Instant> lastConsumedAt = new AtomicReference<>(null);

    @KafkaListener(topics = "${app.kafka.topic}", groupId = "${spring.kafka.consumer.group-id}")
    @Transactional
    public void consumePropertyUpdate(
            @Payload PropertyEvent event,
            @Header(KafkaHeaders.RECEIVED_TOPIC) String topic,
            @Header(KafkaHeaders.RECEIVED_PARTITION) int partition,
            @Header(KafkaHeaders.OFFSET) long offset) {

        log.debug("Received event on topic={}, partition={}, offset={}: id={}, region={}",
                topic, partition, offset, event.getId(), event.getRegionOrigin());

        // Only process messages originating from the OTHER region
        if (region.equals(event.getRegionOrigin())) {
            log.debug("Skipping own-region event: id={}, originRegion={}, myRegion={}",
                    event.getId(), event.getRegionOrigin(), region);
            return;
        }

        // Record consumed time for lag calculation
        lastConsumedAt.set(Instant.now());

        // Apply replication update (only if incoming version is newer)
        int rowsUpdated = propertyRepository.replicateUpdate(
                event.getId(),
                event.getPrice(),
                event.getVersion(),
                event.getUpdatedAt()
        );

        if (rowsUpdated > 0) {
            log.info("Replicated property update: id={}, from region={}, version={}",
                    event.getId(), event.getRegionOrigin(), event.getVersion());
        } else {
            log.debug("Replication no-op (version not newer or record not found): id={}, version={}",
                    event.getId(), event.getVersion());
        }
    }

    /**
     * Returns the timestamp of the last consumed Kafka message.
     */
    public Instant getLastConsumedAt() {
        return lastConsumedAt.get();
    }
}
