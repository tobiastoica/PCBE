package com.fleet.simulator.kafka;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fleet.simulator.engine.StationRegistryService;
import com.fleet.simulator.engine.TripDecisionEngine;
import com.fleet.simulator.engine.VirtualThreadManager;
import com.fleet.simulator.model.GeoPoint;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class RideLifecycleConsumer {

    private final VirtualThreadManager virtualThreadManager;
    private final TripDecisionEngine tripDecisionEngine;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private StationRegistryService stationRegistryService;

    @Value("${simulator.station-a.lat:45.7538}")
    private double defaultStartLat;

    @Value("${simulator.station-a.lon:21.2257}")
    private double defaultStartLon;

    @KafkaListener(
            topics = "${fleet.kafka.topics.ride-lifecycle:ride-lifecycle-events}",
            groupId = "${spring.kafka.consumer.group-id:scooter-simulator-lifecycle-group}"
    )
    public void consumeLifecycleEvent(String message) {
        try {
            JsonNode root = objectMapper.readTree(message);
            JsonNode payload = root.has("payload") && !root.path("payload").isNull() ? root.path("payload") : root;

            String eventType = root.path("eventType").asText(payload.path("eventType").asText(""));
            String scooterId = payload.path("scooterId").asText();
            String rideId = payload.path("rideId").asText();

            if (scooterId == null || scooterId.isBlank()) {
                return;
            }

            if ("RIDE_STARTED".equalsIgnoreCase(eventType) || "fleet.ride-started".equalsIgnoreCase(eventType)) {
                double startLat = payload.path("startLatitude").asDouble(payload.path("lat").asDouble(defaultStartLat));
                double startLon = payload.path("startLongitude").asDouble(payload.path("lon").asDouble(defaultStartLon));
                String originStationId = payload.path("stationId").asText(null);
                Integer batteryLevel = payload.has("batteryLevel") ? payload.path("batteryLevel").asInt(95) : null;
                GeoPoint startLocation = new GeoPoint(startLat, startLon);

                String originStationUrl = null;
                if (originStationId != null && stationRegistryService != null) {
                    originStationUrl = stationRegistryService.resolveStationUrl(originStationId).orElse(null);
                }

                TripDecisionEngine.ResolvedTripDecision decision =
                        tripDecisionEngine.decideTripWithTarget(startLocation, originStationId);

                virtualThreadManager.startTrip(
                        scooterId,
                        rideId,
                        startLocation,
                        decision.targetLocation(),
                        decision.tripType(),
                        originStationId,
                        originStationUrl,
                        decision.targetStationId(),
                        decision.targetStationUrl(),
                        batteryLevel
                );
            } else if ("RIDE_PAUSED".equalsIgnoreCase(eventType)) {
                virtualThreadManager.pauseScooter(scooterId);
            } else if ("RIDE_RESUMED".equalsIgnoreCase(eventType)) {
                virtualThreadManager.resumeScooter(scooterId);
            } else if ("RIDE_ENDED".equalsIgnoreCase(eventType) || "fleet.ride-ended".equalsIgnoreCase(eventType) || "RIDE_CANCELLED".equalsIgnoreCase(eventType)) {
                virtualThreadManager.stopScooter(scooterId);
            }
        } catch (Exception e) {
            log.error("Failed to process ride lifecycle event: {}", e.getMessage(), e);
        }
    }
}
