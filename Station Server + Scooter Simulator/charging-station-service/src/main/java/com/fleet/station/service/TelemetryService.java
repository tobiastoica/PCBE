package com.fleet.station.service;

import com.fleet.station.domain.ActiveRide;
import com.fleet.station.domain.RideStatus;
import com.fleet.station.domain.RoutePoint;
import com.fleet.station.dto.TelemetryEventDto;
import com.fleet.station.repository.ActiveRideRepository;
import com.fleet.station.repository.LocalInventoryRepository;
import com.fleet.station.repository.RoutePointRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class TelemetryService {

    private final RoutePointRepository routePointRepository;
    private final ActiveRideRepository activeRideRepository;
    private final LocalInventoryRepository localInventoryRepository;
    private final SseHubService sseHubService;

    @Transactional
    public Optional<RoutePoint> processTelemetry(String scooterId, double lat, double lon, double speedKmh, int batteryLevel, Instant timestamp) {
        // 1. Identify if this station manages an active ride for this scooter
        Optional<ActiveRide> activeRideOpt = activeRideRepository.findByScooterIdAndStatusIn(
                scooterId,
                List.of(RideStatus.MOVING, RideStatus.PAUSED, RideStatus.RESERVED)
        );

        if (activeRideOpt.isEmpty()) {
            log.trace("Scooter {} telemetry ignored: no active ride on this station", scooterId);
            return Optional.empty();
        }

        ActiveRide activeRide = activeRideOpt.get();
        String targetRideId = activeRide.getRideId();
        Instant recordTimestamp = timestamp != null ? timestamp : Instant.now();

        // 2. Persist route point in edge SQLite
        RoutePoint point = RoutePoint.builder()
                .rideId(targetRideId)
                .timestamp(recordTimestamp)
                .lat(lat)
                .lon(lon)
                .speedKmh(speedKmh)
                .batteryLevel(batteryLevel)
                .build();

        RoutePoint saved = routePointRepository.save(point);

        // 3. Update local inventory if scooter is tracked locally
        localInventoryRepository.findById(scooterId).ifPresent(inventory -> {
            inventory.setBatteryLevel(batteryLevel);
            inventory.setLastUpdated(recordTimestamp);
            localInventoryRepository.save(inventory);
        });

        // 4. Forward live event to SSE subscribers
        TelemetryEventDto sseDto = TelemetryEventDto.builder()
                .rideId(targetRideId)
                .scooterId(scooterId)
                .lat(lat)
                .lon(lon)
                .speed(speedKmh)
                .batteryLevel(batteryLevel)
                .timestamp(recordTimestamp)
                .build();

        sseHubService.broadcastTelemetry(targetRideId, sseDto);

        return Optional.of(saved);
    }
}
