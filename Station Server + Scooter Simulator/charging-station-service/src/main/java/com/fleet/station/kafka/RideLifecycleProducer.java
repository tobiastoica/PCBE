package com.fleet.station.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fleet.station.domain.ActiveRide;
import com.fleet.station.domain.RoutePoint;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

@Slf4j
@Component
public class RideLifecycleProducer {

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;
    private final String lifecycleTopic;

    public RideLifecycleProducer(
            @Autowired(required = false) KafkaTemplate<String, String> kafkaTemplate,
            ObjectMapper objectMapper,
            @Value("${fleet.kafka.topics.ride-lifecycle:ride-lifecycle-events}") String lifecycleTopic
    ) {
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;
        this.lifecycleTopic = lifecycleTopic;
    }

    public void emitRideReserved(ActiveRide ride, String stationId, Integer batteryLevel) {
        Map<String, Object> payload = baseRidePayload("RIDE_RESERVED", ride);
        if (stationId != null) payload.put("stationId", stationId);
        if (batteryLevel != null) payload.put("batteryLevel", batteryLevel);
        sendEvent("RIDE_RESERVED", ride, payload);
    }

    public void emitRideStarted(ActiveRide ride, Double startLat, Double startLon) {
        emitRideStarted(ride, startLat, startLon, null, null);
    }

    public void emitRideStarted(ActiveRide ride, Double startLat, Double startLon, String stationId, Integer batteryLevel) {
        Map<String, Object> payload = baseRidePayload("RIDE_STARTED", ride);
        payload.put("startLatitude", startLat);
        payload.put("startLongitude", startLon);
        if (stationId != null) payload.put("stationId", stationId);
        if (batteryLevel != null) payload.put("batteryLevel", batteryLevel);
        sendEvent("RIDE_STARTED", ride, payload);
    }

    public void emitRidePaused(ActiveRide ride) {
        sendEvent("RIDE_PAUSED", ride, baseRidePayload("RIDE_PAUSED", ride));
    }

    public void emitRideResumed(ActiveRide ride) {
        sendEvent("RIDE_RESUMED", ride, baseRidePayload("RIDE_RESUMED", ride));
    }

    public void emitRideCancelled(ActiveRide ride) {
        emitRideCancelled(ride, null);
    }

    public void emitRideCancelled(ActiveRide ride, String stationId) {
        Map<String, Object> payload = baseRidePayload("RIDE_CANCELLED", ride);
        if (stationId != null) payload.put("stationId", stationId);
        sendEvent("RIDE_CANCELLED", ride, payload);
    }

    public void emitRideEnded(ActiveRide ride, Double endLat, Double endLon, long distanceMeters, List<RoutePoint> routePoints) {
        emitRideEnded(ride, endLat, endLon, distanceMeters, routePoints, null, null);
    }

    public void emitRideEnded(ActiveRide ride, Double endLat, Double endLon, long distanceMeters, List<RoutePoint> routePoints, String dockedStationId) {
        emitRideEnded(ride, endLat, endLon, distanceMeters, routePoints, dockedStationId, null);
    }

    public void emitRideEnded(ActiveRide ride, Double endLat, Double endLon, long distanceMeters,
                              List<RoutePoint> routePoints, String dockedStationId, Integer batteryLevel) {
        List<Map<String, Object>> traceList = new ArrayList<>();
        if (routePoints != null) {
            for (RoutePoint pt : routePoints) {
                traceList.add(Map.of(
                        "lat", pt.getLat(),
                        "lon", pt.getLon(),
                        "timestamp", pt.getTimestamp().toEpochMilli(),
                        "speedKmh", pt.getSpeedKmh() != null ? pt.getSpeedKmh() : 0.0,
                        "batteryLevel", pt.getBatteryLevel() != null ? pt.getBatteryLevel() : 100
                ));
            }
        }

        long duration = 0L;
        if (ride.getStartedAt() != null) {
            Instant end = ride.getCompletedAt() != null ? ride.getCompletedAt() : Instant.now();
            duration = Duration.between(ride.getStartedAt(), end).toSeconds();
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("rideId", ride.getRideId());
        data.put("scooterId", ride.getScooterId());
        data.put("userId", ride.getUserId());
        data.put("endLatitude", endLat);
        data.put("endLongitude", endLon);
        data.put("fareCents", ride.getFareCents());
        data.put("durationSeconds", duration);
        data.put("distanceMeters", distanceMeters);
        data.put("isCompliantParking", Boolean.TRUE.equals(ride.getIsCompliantParking()));
        data.put("parkingViolationReason", ride.getViolationReason());
        if (batteryLevel != null) {
            data.put("batteryLevel", batteryLevel);
        }
        if (dockedStationId != null && !dockedStationId.isBlank()) {
            data.put("dockedStationId", dockedStationId);
        }
        data.put("routeTrace", traceList);
        data.put("routePoints", traceList);

        Map<String, Object> payload = new LinkedHashMap<>(data);
        payload.put("eventId", UUID.randomUUID().toString());
        payload.put("eventType", "RIDE_ENDED");
        payload.put("timestamp", Instant.now().toString());
        payload.put("payload", data);

        sendEvent("RIDE_ENDED", ride, payload);
    }

    private Map<String, Object> baseRidePayload(String eventType, ActiveRide ride) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventId", UUID.randomUUID().toString());
        payload.put("eventType", eventType);
        payload.put("timestamp", Instant.now().toString());
        payload.put("rideId", ride.getRideId());
        payload.put("scooterId", ride.getScooterId());
        payload.put("userId", ride.getUserId());
        return payload;
    }

    private void sendEvent(String eventType, ActiveRide ride, Map<String, Object> payload) {
        try {
            if (kafkaTemplate == null) return;
            String json = objectMapper.writeValueAsString(payload);
            kafkaTemplate.send(lifecycleTopic, ride.getScooterId(), json);
            log.info("Emitted {} on Kafka topic {}: {}", eventType, lifecycleTopic, json);
        } catch (Throwable t) {
            log.warn("Failed to emit {} for ride {}: {}", eventType, ride.getRideId(), t.getMessage());
        }
    }
}
