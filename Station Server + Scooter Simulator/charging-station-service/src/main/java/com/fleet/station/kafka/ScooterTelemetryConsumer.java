package com.fleet.station.kafka;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fleet.station.service.TelemetryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Slf4j
@Component
@RequiredArgsConstructor
public class ScooterTelemetryConsumer {

    private final TelemetryService telemetryService;
    private final ObjectMapper objectMapper;

    @KafkaListener(
            topics = "${fleet.kafka.topics.scooter-telemetry:scooter-telemetry-topic}",
            groupId = "${station.id:station_a}-telemetry-group"
    )
    public void consumeTelemetry(String message) {
        try {
            JsonNode root = objectMapper.readTree(message);
            JsonNode payload = root.has("payload") && !root.path("payload").isNull() ? root.path("payload") : root;

            String scooterId = payload.path("scooterId").asText();
            if (scooterId == null || scooterId.isBlank()) {
                return;
            }

            double lat = payload.path("latitude").asDouble(payload.path("lat").asDouble(0.0));
            double lon = payload.path("longitude").asDouble(payload.path("lon").asDouble(0.0));
            double speedKmh = payload.path("speedKmh").asDouble(payload.path("speed").asDouble(0.0));
            int batteryLevel = payload.path("batteryLevel").asInt(100);

            Instant timestamp = Instant.now();
            if (payload.has("timestamp") && !payload.path("timestamp").asText().isBlank()) {
                try {
                    timestamp = Instant.parse(payload.path("timestamp").asText());
                } catch (Exception ignored) {
                }
            }

            telemetryService.processTelemetry(scooterId, lat, lon, speedKmh, batteryLevel, timestamp);
        } catch (Exception e) {
            log.error("Failed to parse scooter telemetry event: {}", e.getMessage(), e);
        }
    }
}
