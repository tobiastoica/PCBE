package com.fleet.station.kafka;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fleet.station.domain.ActiveRide;
import com.fleet.station.domain.RideStatus;
import com.fleet.station.repository.ActiveRideRepository;
import com.fleet.station.service.RideService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.Set;

@Slf4j
@Component
public class StationHandoverConsumer {

    private final RideService rideService;
    private final ActiveRideRepository activeRideRepository;
    private final ObjectMapper objectMapper;
    private final String stationId;

    public StationHandoverConsumer(
            RideService rideService,
            ActiveRideRepository activeRideRepository,
            ObjectMapper objectMapper,
            @Value("${station.id:station_a}") String stationId
    ) {
        this.rideService = rideService;
        this.activeRideRepository = activeRideRepository;
        this.objectMapper = objectMapper;
        this.stationId = stationId;
    }

    @KafkaListener(
            topics = "${fleet.kafka.topics.station-handover:station-handover-events}",
            groupId = "${station.id:station_a}-handover-group"
    )
    public void consumeHandoverEvent(String message) {
        try {
            JsonNode root = objectMapper.readTree(message);
            JsonNode payload = root.has("payload") && !root.path("payload").isNull() ? root.path("payload") : root;

            String eventType = root.path("eventType").asText(payload.path("eventType").asText(""));
            String scooterId = payload.path("scooterId").asText();
            String dockedStationId = payload.path("dockedStationId").asText();

            if (scooterId == null || scooterId.isBlank()) {
                return;
            }

            if (!"SCOOTER_DOCKED".equalsIgnoreCase(eventType) && !"fleet.scooter-docked".equalsIgnoreCase(eventType)) {
                return;
            }

            // Ignore events initiated by this station
            if (stationId != null && stationId.equalsIgnoreCase(dockedStationId)) {
                log.debug("Ignoring SCOOTER_DOCKED initiated by this station ({})", stationId);
                return;
            }

            // Check if this station holds an active ride for the docked scooter
            Optional<ActiveRide> activeRideOpt = activeRideRepository.findByScooterIdAndStatusIn(
                    scooterId, Set.of(RideStatus.MOVING, RideStatus.PAUSED)
            );

            if (activeRideOpt.isPresent()) {
                ActiveRide activeRide = activeRideOpt.get();
                Double lat = payload.has("lat") ? payload.path("lat").asDouble() : null;
                Double lon = payload.has("lon") ? payload.path("lon").asDouble() : null;

                log.info("Station {} detected scooter {} docked at {}. Auto-completing ride {}",
                        stationId, scooterId, dockedStationId, activeRide.getRideId());

                rideService.completeDockedRide(activeRide.getRideId(), dockedStationId, lat, lon);
            } else {
                log.debug("Station {} received SCOOTER_DOCKED for scooter {} not actively managed here.",
                        stationId, scooterId);
            }

        } catch (Exception e) {
            log.error("Failed to process station handover event: {}", e.getMessage(), e);
        }
    }
}
