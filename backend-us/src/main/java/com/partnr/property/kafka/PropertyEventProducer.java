package com.partnr.property.kafka;

import com.partnr.property.dto.PropertyEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Service;

import java.util.concurrent.CompletableFuture;

@Slf4j
@Service
@RequiredArgsConstructor
public class PropertyEventProducer {

    private final KafkaTemplate<String, PropertyEvent> kafkaTemplate;

    @Value("${app.kafka.topic}")
    private String topicName;

    /**
     * Publishes a property update event to the Kafka topic.
     * Message key is the property id (ensures ordering per property).
     */
    public void publishPropertyUpdate(PropertyEvent event) {
        String key = String.valueOf(event.getId());
        CompletableFuture<SendResult<String, PropertyEvent>> future =
                kafkaTemplate.send(topicName, key, event);

        future.whenComplete((result, ex) -> {
            if (ex == null) {
                log.info("Published property update: id={}, region={}, version={}, partition={}, offset={}",
                        event.getId(), event.getRegionOrigin(), event.getVersion(),
                        result.getRecordMetadata().partition(),
                        result.getRecordMetadata().offset());
            } else {
                log.error("Failed to publish property update for id={}: {}", event.getId(), ex.getMessage());
            }
        });
    }
}
