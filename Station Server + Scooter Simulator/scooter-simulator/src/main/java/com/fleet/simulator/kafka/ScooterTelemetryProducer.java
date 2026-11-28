package com.fleet.simulator.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fleet.simulator.model.GeoPoint;
import com.fleet.simulator.model.ScooterState;
import com.fleet.simulator.model.SimulatedScooter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
@Component
public class ScooterTelemetryProducer {

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;
    private final String telemetryTopic;

    public ScooterTelemetryProducer(
            @org.springframework.beans.factory.annotation.Autowired(required = false) KafkaTemplate<String, String> kafkaTemplate,
            ObjectMapper objectMapper,
            @Value("${fleet.kafka.topics.scooter-telemetry:scooter-telemetry-topic}") String telemetryTopic
    ) {
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;
        this.telemetryTopic = telemetryTopic;
    }

    public void emitTelemetry(SimulatedScooter scooter) {
        try {
            GeoPoint loc = scooter.getCurrentLocation();
            if (loc == null) return;

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("scooterId", scooter.getScooterId());
            payload.put("timestamp", Instant.now().toString());
            payload.put("latitude", loc.lat());
            payload.put("longitude", loc.lon());
            payload.put("speedKmh", scooter.getState() == ScooterState.PAUSED ? 0.0 : scooter.getSpeedKmh());
            payload.put("batteryLevel", scooter.getBatteryLevel());
            payload.put("status", scooter.getState().name());

            String json = objectMapper.writeValueAsString(payload);
            if (kafkaTemplate != null) {
                kafkaTemplate.send(telemetryTopic, scooter.getScooterId(), json);
            }
            log.trace("Emitted telemetry for {}: {}", scooter.getScooterId(), json);
        } catch (Throwable t) {
            log.trace("Failed to emit telemetry for scooter {}: {}", scooter.getScooterId(), t.getMessage());
        }
    }
}
