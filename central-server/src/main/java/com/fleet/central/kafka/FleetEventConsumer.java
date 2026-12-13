package com.fleet.central.kafka;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fleet.central.domain.*;
import com.fleet.central.repository.ChargingStationRepository;
import com.fleet.central.repository.RideRepository;
import com.fleet.central.repository.ScooterRepository;
import com.fleet.central.service.GeoSpatialService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;

@Service
public class FleetEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(FleetEventConsumer.class);

    private final ScooterRepository scooterRepository;
    private final ChargingStationRepository stationRepository;
    private final RideRepository rideRepository;
    private final GeoSpatialService geoSpatialService;
    private final ObjectMapper objectMapper;

    public FleetEventConsumer(ScooterRepository scooterRepository,
                              ChargingStationRepository stationRepository,
                              RideRepository rideRepository,
                              GeoSpatialService geoSpatialService,
                              ObjectMapper objectMapper) {
        this.scooterRepository = scooterRepository;
        this.stationRepository = stationRepository;
        this.rideRepository = rideRepository;
        this.geoSpatialService = geoSpatialService;
        this.objectMapper = objectMapper;
    }

    @KafkaListener(topics = KafkaTopicConfig.TOPIC_RIDE_LIFECYCLE, groupId = "central-server-fleet-group")
    @Transactional
    public void handleRideLifecycleEvent(String message) {
        try {
            log.info("Received ride lifecycle event from Kafka: {}", message);
            JsonNode root = objectMapper.readTree(message);

            String eventType = root.path("eventType").asText(root.path("type").asText(""));
            JsonNode payload = root.has("payload") && !root.path("payload").isNull() ? root.path("payload") : root;

            if ("RIDE_RESERVED".equalsIgnoreCase(eventType)) {
                handleRideReserved(payload);
            } else if ("RIDE_CANCELLED".equalsIgnoreCase(eventType)) {
                handleRideCancelled(payload);
            } else if ("RIDE_STARTED".equalsIgnoreCase(eventType) || "fleet.ride-started".equalsIgnoreCase(eventType)) {
                handleRideStarted(payload);
            } else if ("RIDE_ENDED".equalsIgnoreCase(eventType) || "fleet.ride-ended".equalsIgnoreCase(eventType)) {
                handleRideEnded(payload);
            } else {
                log.debug("Ignored ride lifecycle eventType: {}", eventType);
            }
        } catch (Exception e) {
            log.error("Error processing ride lifecycle event: {}", e.getMessage(), e);
        }
    }

    @KafkaListener(topics = KafkaTopicConfig.TOPIC_STATION_HANDOVER, groupId = "central-server-handover-group")
    @Transactional
    public void handleStationHandoverEvent(String message) {
        try {
            log.info("Received station handover event from Kafka: {}", message);
            JsonNode root = objectMapper.readTree(message);
            JsonNode payload = root.has("payload") && !root.path("payload").isNull() ? root.path("payload") : root;

            String scooterId = payload.path("scooterId").asText();
            String targetStationId = firstNonBlank(
                    payload.path("dockedStationId").asText(null),
                    payload.path("toStationId").asText(null),
                    payload.path("targetStationId").asText(null),
                    payload.path("destinationStationId").asText(null)
            );

            if (scooterId != null && !scooterId.isBlank() && targetStationId != null) {
                ChargingStation targetStation = stationRepository.findById(targetStationId).orElse(null);
                if (targetStation != null) {
                    Scooter scooter = scooterRepository.findById(scooterId)
                            .orElseGet(() -> createDynamicScooter(scooterId, targetStation, payload.path("batteryLevel").asInt(85)));
                    scooter.setAssignedStation(targetStation);
                    if (payload.has("batteryLevel")) {
                        scooter.setBatteryLevel(payload.path("batteryLevel").asInt(scooter.getBatteryLevel()));
                    }
                    scooter.setCurrentLat(targetStation.getLat());
                    scooter.setCurrentLon(targetStation.getLon());
                    scooterRepository.save(scooter);
                    geoSpatialService.indexScooter(scooter);
                    log.info("Handover applied: Scooter {} reassigned to Station {}", scooterId, targetStationId);
                }
            }
        } catch (Exception e) {
            log.error("Error processing station handover event: {}", e.getMessage(), e);
        }
    }

    @KafkaListener(topics = KafkaTopicConfig.TOPIC_SCOOTER_TELEMETRY, groupId = "central-server-telemetry-group")
    public void handleScooterTelemetryEvent(String message) {
        try {
            JsonNode root = objectMapper.readTree(message);
            JsonNode payload = root.has("payload") && !root.path("payload").isNull() ? root.path("payload") : root;

            String scooterId = payload.path("scooterId").asText();
            if (scooterId == null || scooterId.isBlank()) return;

            double lat = payload.path("latitude").asDouble(payload.path("lat").asDouble(0.0));
            double lon = payload.path("longitude").asDouble(payload.path("lon").asDouble(0.0));
            double speed = payload.path("speedKmh").asDouble(payload.path("speed").asDouble(0.0));
            int battery = payload.path("batteryLevel").asInt(100);
            String status = payload.path("status").asText("MOVING");

            geoSpatialService.saveLiveTelemetry(scooterId, lat, lon, speed, battery, status);
        } catch (Exception e) {
            log.debug("Telemetry event parse ignored: {}", e.getMessage());
        }
    }

    private void handleRideReserved(JsonNode payload) {
        String scooterId = payload.path("scooterId").asText();
        if (scooterId == null || scooterId.isBlank()) return;

        String stationId = payload.path("stationId").asText(null);
        ChargingStation station = stationId != null ? stationRepository.findById(stationId).orElse(null) : null;
        Scooter scooter = scooterRepository.findById(scooterId)
                .orElseGet(() -> createDynamicScooter(scooterId, station, payload.path("batteryLevel").asInt(90)));

        scooter.setCurrentStatus(ScooterStatus.RESERVED);
        if (station != null && scooter.getAssignedStation() == null) {
            scooter.setAssignedStation(station);
        }
        scooterRepository.save(scooter);
        geoSpatialService.removeScooter(scooterId);
        log.info("Reservation synced from station: Scooter {} marked RESERVED and removed from Redis GEO.", scooterId);
    }

    private void handleRideCancelled(JsonNode payload) {
        String scooterId = payload.path("scooterId").asText();
        if (scooterId == null || scooterId.isBlank()) return;

        scooterRepository.findById(scooterId).ifPresent(scooter -> {
            scooter.setCurrentStatus(ScooterStatus.AVAILABLE);
            scooterRepository.save(scooter);
            geoSpatialService.indexScooter(scooter);
            log.info("Cancellation synced: Scooter {} returned to AVAILABLE and re-indexed into Redis GEO.", scooterId);
        });
    }

    private void handleRideStarted(JsonNode payload) {
        String rideId = payload.path("rideId").asText();
        String scooterId = payload.path("scooterId").asText();
        String userId = payload.path("userId").asText("usr_rider");
        String stationId = payload.path("stationId").asText(null);
        double startLat = payload.path("startLatitude").asDouble(45.7538);
        double startLon = payload.path("startLongitude").asDouble(21.2257);

        ChargingStation station = stationId != null ? stationRepository.findById(stationId).orElse(null) : null;
        Scooter scooter = scooterRepository.findById(scooterId)
                .orElseGet(() -> createDynamicScooter(scooterId, station, payload.path("batteryLevel").asInt(95)));

        int batteryLevel = payload.has("batteryLevel")
                ? payload.path("batteryLevel").asInt(scooter.getBatteryLevel())
                : scooter.getBatteryLevel();

        scooter.setCurrentStatus(ScooterStatus.MOVING);
        scooter.setBatteryLevel(batteryLevel);
        scooter.setCurrentLat(startLat);
        scooter.setCurrentLon(startLon);
        if (station != null) {
            scooter.setAssignedStation(station);
        }
        scooterRepository.save(scooter);

        // Remove from Redis stationary geospatial index
        geoSpatialService.removeScooter(scooterId);

        // Create or update initial active ride record in PostgreSQL
        if (!rideRepository.existsById(rideId)) {
            Ride ride = new Ride(rideId, scooterId, userId, Instant.now(), startLat, startLon);
            rideRepository.save(ride);
        }

        log.info("Ride {} started for scooter {}. Scooter marked MOVING and removed from Redis GEO.", rideId, scooterId);
    }

    private void handleRideEnded(JsonNode payload) {
        String rideId = payload.path("rideId").asText();
        String scooterId = payload.path("scooterId").asText();
        String userId = payload.path("userId").asText("unknown");
        double endLat = payload.path("endLatitude").asDouble(45.7538);
        double endLon = payload.path("endLongitude").asDouble(21.2257);
        int batteryLevel = payload.path("batteryLevel").asInt(80);
        int fareCents = payload.path("fareCents").asInt(0);
        String dockedStationId = firstNonBlank(
                payload.path("destinationStationId").asText(null),
                payload.path("dockedStationId").asText(null),
                payload.path("stationId").asText(null)
        );
        String photoUrl = payload.path("photoUrl").asText(null);
        boolean isCompliant = payload.has("parkingCompliance") ?
                payload.path("parkingCompliance").path("compliant").asBoolean(true) :
                payload.path("isCompliantParking").asBoolean(true);
        String violationReason = payload.path("parkingViolationReason").asText(null);
        String routeTrace = payload.has("routePoints") ? payload.path("routePoints").toString() :
                (payload.has("routeTrace") ? payload.path("routeTrace").toString() : null);

        // 1. Update Ride in PostgreSQL
        Optional<Ride> rideOpt = rideRepository.findById(rideId);
        Ride ride = rideOpt.orElseGet(() -> new Ride(rideId, scooterId, userId, Instant.now(), endLat, endLon));
        if (!"unknown".equals(userId) && "unknown".equals(ride.getUserId())) {
            ride.setUserId(userId);
        }
        ride.setEndTime(Instant.now());
        ride.setEndLat(endLat);
        ride.setEndLon(endLon);
        ride.setFareCents(fareCents);
        ride.setPhotoUrl(photoUrl);
        ride.setIsCompliantParking(isCompliant);
        ride.setParkingViolationReason(violationReason);
        ride.setRouteTrace(routeTrace);
        rideRepository.save(ride);

        // 2. Update Scooter in PostgreSQL & Redis
        ChargingStation dockedStation = dockedStationId != null ? stationRepository.findById(dockedStationId).orElse(null) : null;
        Scooter scooter = scooterRepository.findById(scooterId)
                .orElseGet(() -> createDynamicScooter(scooterId, dockedStation, batteryLevel));

        scooter.setCurrentStatus(ScooterStatus.AVAILABLE);
        if (payload.has("batteryLevel")) {
            scooter.setBatteryLevel(batteryLevel);
        }
        scooter.setCurrentLat(endLat);
        scooter.setCurrentLon(endLon);
        if (dockedStation != null) {
            scooter.setAssignedStation(dockedStation);
        }
        scooterRepository.save(scooter);

        // Re-index into Redis stationary geospatial index
        geoSpatialService.indexScooter(scooter);

        log.info("Ride {} ended for scooter {}. Scooter marked AVAILABLE and re-indexed into Redis GEO at ({}, {}).",
                rideId, scooterId, endLat, endLon);
    }

    private Scooter createDynamicScooter(String scooterId, ChargingStation station, int batteryLevel) {
        ChargingStation resolvedStation = station != null ? station : stationRepository.findById("station_a").orElse(null);
        double lat = resolvedStation != null ? resolvedStation.getLat() : 45.7538;
        double lon = resolvedStation != null ? resolvedStation.getLon() : 21.2257;
        log.info("Auto-registering dynamic scooter {} under station {}",
                scooterId, resolvedStation != null ? resolvedStation.getStationId() : "none");
        return scooterRepository.save(new Scooter(
                scooterId, "Ninebot Max G2", batteryLevel, ScooterStatus.AVAILABLE, lat, lon, resolvedStation, null
        ));
    }

    private String firstNonBlank(String... candidates) {
        for (String c : candidates) {
            if (c != null && !c.isBlank()) {
                return c;
            }
        }
        return null;
    }
}
