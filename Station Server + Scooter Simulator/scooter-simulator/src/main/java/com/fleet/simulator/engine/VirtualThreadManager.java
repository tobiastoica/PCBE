package com.fleet.simulator.engine;

import com.fleet.simulator.kafka.ScooterTelemetryProducer;
import com.fleet.simulator.model.GeoPoint;
import com.fleet.simulator.model.ScooterState;
import com.fleet.simulator.model.SimulatedScooter;
import com.fleet.simulator.model.TripType;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Service
public class VirtualThreadManager {

    private final GridMovementEngine gridMovementEngine;
    private final ScooterTelemetryProducer telemetryProducer;
    private final long tickIntervalMs;
    private final boolean autoComplete;
    private final RestClient restClient;

    private final Map<String, SimulatedScooter> fleet = new ConcurrentHashMap<>();
    private final Map<String, Thread> activeThreads = new ConcurrentHashMap<>();

    @Autowired
    public VirtualThreadManager(
            GridMovementEngine gridMovementEngine,
            ScooterTelemetryProducer telemetryProducer,
            @Value("${simulator.tick-interval-ms:3000}") long tickIntervalMs,
            @Value("${simulator.auto-complete:true}") boolean autoComplete
    ) {
        this.gridMovementEngine = gridMovementEngine;
        this.telemetryProducer = telemetryProducer;
        this.tickIntervalMs = tickIntervalMs;
        this.autoComplete = autoComplete;

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(1500);
        factory.setReadTimeout(3000);
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    public synchronized void startTrip(
            String scooterId,
            String rideId,
            GeoPoint startLocation,
            GeoPoint targetLocation,
            TripType tripType
    ) {
        startTrip(scooterId, rideId, startLocation, targetLocation, tripType, null, null, null, null, null);
    }

    public synchronized void startTrip(
            String scooterId,
            String rideId,
            GeoPoint startLocation,
            GeoPoint targetLocation,
            TripType tripType,
            String originStationId,
            String originStationUrl,
            String targetStationId,
            String targetStationUrl,
            Integer initialBatteryLevel
    ) {
        // Stop any running thread for this scooter
        stopScooter(scooterId);

        SimulatedScooter scooter = fleet.computeIfAbsent(scooterId, id -> SimulatedScooter.builder()
                .scooterId(id)
                .build());

        scooter.setRideId(rideId);
        scooter.setState(ScooterState.MOVING);
        scooter.setTripType(tripType);
        scooter.setStartLocation(startLocation);
        scooter.setCurrentLocation(startLocation);
        scooter.setTargetLocation(targetLocation);
        scooter.setOriginStationId(originStationId);
        scooter.setOriginStationUrl(originStationUrl);
        scooter.setTargetStationId(targetStationId);
        scooter.setTargetStationUrl(targetStationUrl);
        if (initialBatteryLevel != null) {
            scooter.setBatteryLevel(initialBatteryLevel);
        }
        scooter.setCurrentLeg(1);
        scooter.setSpeedKmh(GridMovementEngine.DEFAULT_SPEED_KMH);

        Thread virtualThread = Thread.ofVirtual()
                .name("scooter-sim-" + scooterId)
                .start(() -> runMovementLoop(scooter));

        activeThreads.put(scooterId, virtualThread);
        log.info("Started virtual thread simulation for scooter {} (Trip: {}, TargetStation: {})",
                scooterId, tripType, targetStationId != null ? targetStationId : "STREET");
    }

    public void pauseScooter(String scooterId) {
        SimulatedScooter scooter = fleet.get(scooterId);
        if (scooter != null && scooter.getState() == ScooterState.MOVING) {
            scooter.setState(ScooterState.PAUSED);
            log.info("Scooter {} paused", scooterId);
        }
    }

    public void resumeScooter(String scooterId) {
        SimulatedScooter scooter = fleet.get(scooterId);
        if (scooter != null && scooter.getState() == ScooterState.PAUSED) {
            scooter.setState(ScooterState.MOVING);
            log.info("Scooter {} resumed", scooterId);
        }
    }

    public synchronized void stopScooter(String scooterId) {
        SimulatedScooter scooter = fleet.get(scooterId);
        if (scooter != null) {
            scooter.setState(ScooterState.STOPPED);
        }
        Thread thread = activeThreads.remove(scooterId);
        if (thread != null && thread.isAlive()) {
            thread.interrupt();
        }
    }

    public Optional<SimulatedScooter> getScooter(String scooterId) {
        return Optional.ofNullable(fleet.get(scooterId));
    }

    public int getActiveThreadCount() {
        return activeThreads.size();
    }

    public void stopAll() {
        activeThreads.keySet().forEach(this::stopScooter);
        activeThreads.clear();
    }

    private void runMovementLoop(SimulatedScooter scooter) {
        int tickCount = 0;
        try {
            while (scooter.getState() == ScooterState.MOVING || scooter.getState() == ScooterState.PAUSED) {
                if (Thread.currentThread().isInterrupted()) {
                    break;
                }

                try {
                    if (scooter.getState() == ScooterState.MOVING) {
                        boolean arrived = gridMovementEngine.step(scooter, GridMovementEngine.DEFAULT_STEP_METERS);
                        tickCount++;

                        // Drain ~0.05% battery per tick (1% every 20 ticks)
                        if (tickCount % 20 == 0 && scooter.getBatteryLevel() > 1) {
                            scooter.setBatteryLevel(scooter.getBatteryLevel() - 1);
                        }

                        telemetryProducer.emitTelemetry(scooter);

                        if (arrived) {
                            log.info("Scooter {} arrived at destination {}", scooter.getScooterId(), scooter.getTargetLocation());
                            scooter.setState(scooter.getTripType() == TripType.DOCKING ? ScooterState.DOCKED : ScooterState.STOPPED);
                            notifyStationOnArrival(scooter);
                            break;
                        }
                    } else if (scooter.getState() == ScooterState.PAUSED) {
                        telemetryProducer.emitTelemetry(scooter);
                    }
                } catch (Exception tickEx) {
                    log.debug("Tick calculation error for {}: {}", scooter.getScooterId(), tickEx.getMessage());
                }

                Thread.sleep(tickIntervalMs);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.debug("Virtual thread for scooter {} interrupted", scooter.getScooterId());
        } finally {
            activeThreads.remove(scooter.getScooterId());
        }
    }

    private void notifyStationOnArrival(SimulatedScooter scooter) {
        if (!autoComplete) {
            return;
        }
        try {
            if (scooter.getTripType() == TripType.DOCKING && scooter.getTargetStationUrl() != null) {
                restClient.post()
                        .uri(scooter.getTargetStationUrl() + "/api/v1/stations/dock")
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(Map.of(
                                "scooterId", scooter.getScooterId(),
                                "batteryLevel", scooter.getBatteryLevel(),
                                "slotNumber", 1
                        ))
                        .retrieve()
                        .toBodilessEntity();
                log.info("Simulator auto-docked scooter {} at {} ({})",
                        scooter.getScooterId(), scooter.getTargetStationId(), scooter.getTargetStationUrl());
            } else if (scooter.getTripType() == TripType.STREET && scooter.getOriginStationUrl() != null && scooter.getRideId() != null) {
                GeoPoint loc = scooter.getCurrentLocation() != null ? scooter.getCurrentLocation() : scooter.getTargetLocation();
                restClient.post()
                        .uri(scooter.getOriginStationUrl() + "/api/v1/rides/stop")
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(Map.of(
                                "rideId", scooter.getRideId(),
                                "lat", loc.lat(),
                                "lon", loc.lon(),
                                "photoFilename", "compliant_sidewalk_bay.jpg"
                        ))
                        .retrieve()
                        .toBodilessEntity();
                log.info("Simulator auto-stopped street ride {} for scooter {} at {}",
                        scooter.getRideId(), scooter.getScooterId(), scooter.getOriginStationUrl());
            }
        } catch (Exception e) {
            log.debug("Auto-complete arrival callback skipped for {} (ride may already be stopped): {}",
                    scooter.getScooterId(), e.getMessage());
        }
    }
}
