package com.fleet.station.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Component
public class StationHandoverProducer {

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;
    private final String handoverTopic;

    public StationHandoverProducer(
            @Autowired(required = false) KafkaTemplate<String, String> kafkaTemplate,
            ObjectMapper objectMapper,
            @Value("${fleet.kafka.topics.station-handover:station-handover-events}") String handoverTopic
    ) {
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;
        this.handoverTopic = handoverTopic;
    }

    public void emitScooterDocked(String scooterId, String stationId, String stationUrl, Integer batteryLevel, Integer slotNumber) {
        emitScooterDocked(scooterId, stationId, stationUrl, batteryLevel, slotNumber, null, null);
    }

    public void emitScooterDocked(String scooterId, String stationId, String stationUrl, Integer batteryLevel,
                                  Integer slotNumber, Double lat, Double lon) {
        try {
            if (kafkaTemplate == null) return;

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("eventId", UUID.randomUUID().toString());
            payload.put("eventType", "SCOOTER_DOCKED");
            payload.put("timestamp", Instant.now().toString());
            payload.put("scooterId", scooterId);
            payload.put("dockedStationId", stationId);
            payload.put("targetStationId", stationId);
            payload.put("dockedStationUrl", stationUrl);
            payload.put("batteryLevel", batteryLevel != null ? batteryLevel : 85);
            if (slotNumber != null) {
                payload.put("slotNumber", slotNumber);
            }
            if (lat != null) {
                payload.put("lat", lat);
            }
            if (lon != null) {
                payload.put("lon", lon);
            }

            String json = objectMapper.writeValueAsString(payload);
            kafkaTemplate.send(handoverTopic, scooterId, json);
            log.info("Emitted SCOOTER_DOCKED on Kafka topic {}: {}", handoverTopic, json);
        } catch (Throwable t) {
            log.warn("Failed to emit SCOOTER_DOCKED for scooter {}: {}", scooterId, t.getMessage());
        }
    }
}
