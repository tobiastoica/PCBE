package com.fleet.station;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fleet.station.controller.RideController;
import com.fleet.station.controller.StationDockController;
import com.fleet.station.domain.ActiveRide;
import com.fleet.station.domain.InventoryStatus;
import com.fleet.station.domain.LocalInventory;
import com.fleet.station.domain.RideStatus;
import com.fleet.station.domain.RoutePoint;
import com.fleet.station.dto.*;
import com.fleet.station.kafka.StationHandoverConsumer;
import com.fleet.station.repository.ActiveRideRepository;
import com.fleet.station.repository.LocalInventoryRepository;
import com.fleet.station.repository.RoutePointRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.ResponseEntity;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
public class Stage8DockerIntegrationTest {

    @Autowired
    private RideController rideController;

    @Autowired
    private StationDockController stationDockController;

    @Autowired
    private StationHandoverConsumer stationHandoverConsumer;

    @Autowired
    private ActiveRideRepository activeRideRepository;

    @Autowired
    private LocalInventoryRepository localInventoryRepository;

    @Autowired
    private RoutePointRepository routePointRepository;

    @Autowired
    private ObjectMapper objectMapper;

    private static final String SCOOTER_E2E_1 = "sc_stage8_dock";
    private static final String SCOOTER_E2E_2 = "sc_stage8_viol";

    @BeforeEach
    void resetState() {
        routePointRepository.deleteAll();
        activeRideRepository.deleteAll();
        localInventoryRepository.deleteAll();

        // Seed initial docked scooters
        LocalInventory inv1 = LocalInventory.builder()
                .scooterId(SCOOTER_E2E_1)
                .model("Ninebot Max G30")
                .batteryLevel(95)
                .status(InventoryStatus.DOCKED)
                .currentLat(45.7538)
                .currentLon(21.2257)
                .lastUpdated(Instant.now())
                .build();
        LocalInventory inv2 = LocalInventory.builder()
                .scooterId(SCOOTER_E2E_2)
                .model("Ninebot Max G30")
                .batteryLevel(90)
                .status(InventoryStatus.DOCKED)
                .currentLat(45.7538)
                .currentLon(21.2257)
                .lastUpdated(Instant.now())
                .build();
        localInventoryRepository.save(inv1);
        localInventoryRepository.save(inv2);
    }

    @Test
    @DisplayName("Stage 8.1: Full E2E Lifecycle - Reserve -> Start -> Telemetry -> Dock Handover -> Final Receipt")
    void testCompleteHandoverLifecycleE2E() throws Exception {
        // 1. Reserve scooter on Station A
        ReserveRideRequest reserveReq = ReserveRideRequest.builder()
                .scooterId(SCOOTER_E2E_1)
                .userId("usr_alice_e2e")
                .build();
        ResponseEntity<ReservationResponse> reserveResp = rideController.reserve(reserveReq);
        assertThat(reserveResp.getStatusCode().is2xxSuccessful()).isTrue();
        String rideId = reserveResp.getBody().getRideId();
        assertThat(reserveResp.getBody().getReservationStatus()).isEqualTo("LOCKED_FOR_USER");

        // 2. Start ride (Unlock)
        RideActionRequest startReq = RideActionRequest.builder().rideId(rideId).build();
        ResponseEntity<RideResponse> startResp = rideController.startRide(startReq);
        assertThat(startResp.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(startResp.getBody().getStatus()).isEqualTo(RideStatus.MOVING);

        // Backdate startedAt by 5 minutes to simulate in-transit duration
        ActiveRide active = activeRideRepository.findById(rideId).orElseThrow();
        active.setStartedAt(Instant.now().minus(5, ChronoUnit.MINUTES));
        activeRideRepository.save(active);

        // 3. Telemetry points ingested along trajectory
        Instant now = Instant.now();
        routePointRepository.save(RoutePoint.builder()
                .rideId(rideId)
                .lat(45.7538)
                .lon(21.2257)
                .speedKmh(15.0)
                .batteryLevel(95)
                .timestamp(now.minus(5, ChronoUnit.MINUTES))
                .build());
        routePointRepository.save(RoutePoint.builder()
                .rideId(rideId)
                .lat(45.7510)
                .lon(21.2290)
                .speedKmh(0.0)
                .batteryLevel(93)
                .timestamp(now)
                .build());

        // 4. Scooter arrives at Station B and docks
        ScooterDockRequest dockReq = ScooterDockRequest.builder()
                .scooterId(SCOOTER_E2E_1)
                .batteryLevel(93)
                .slotNumber(1)
                .build();
        ResponseEntity<ScooterDockResponse> dockResp = stationDockController.dockScooter(dockReq);
        assertThat(dockResp.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(dockResp.getBody().getStatus()).isEqualTo("DOCKED");

        // 5. Handover event consumed on Station A
        Map<String, Object> handoverPayload = Map.of(
                "eventType", "SCOOTER_DOCKED",
                "scooterId", SCOOTER_E2E_1,
                "dockedStationId", "station_b",
                "dockedStationUrl", "http://localhost:8085",
                "batteryLevel", 93
        );
        stationHandoverConsumer.consumeHandoverEvent(objectMapper.writeValueAsString(handoverPayload));

        // 6. Verify ride auto-completion on Station A
        ActiveRide completedRide = activeRideRepository.findById(rideId).orElseThrow();
        assertThat(completedRide.getStatus()).isEqualTo(RideStatus.COMPLETED);
        assertThat(completedRide.getIsCompliantParking()).isTrue();
        assertThat(completedRide.getViolationReason()).isNull();
        assertThat(completedRide.getFareCents()).isGreaterThan(0);
        assertThat(completedRide.getCompletedAt()).isNotNull();

        // 7. Verify origin station local inventory is released
        assertThat(localInventoryRepository.findById(SCOOTER_E2E_1)).isEmpty();
    }

    @Test
    @DisplayName("Stage 8.2: Full E2E Lifecycle - Street Parking with Multimodal AI Violation Penalty")
    void testCompleteStreetParkingViolationE2E() {
        // 1. Reserve & Start
        ReserveRideRequest reserveReq = ReserveRideRequest.builder()
                .scooterId(SCOOTER_E2E_2)
                .userId("usr_bob_e2e")
                .build();
        String rideId = rideController.reserve(reserveReq).getBody().getRideId();
        rideController.startRide(RideActionRequest.builder().rideId(rideId).build());

        // Backdate startedAt by 3 minutes
        ActiveRide active = activeRideRepository.findById(rideId).orElseThrow();
        active.setStartedAt(Instant.now().minus(3, ChronoUnit.MINUTES));
        activeRideRepository.save(active);

        // 2. Stop with ramp obstruction photo
        RideStopRequest stopReq = RideStopRequest.builder()
                .rideId(rideId)
                .lat(45.7525)
                .lon(21.2270)
                .photoFilename("violation_ramp_blocking.jpg")
                .build();
        ResponseEntity<RideStopResponse> stopResp = rideController.stopRideJson(stopReq);

        assertThat(stopResp.getStatusCode().is2xxSuccessful()).isTrue();
        RideStopResponse responseBody = stopResp.getBody();
        assertThat(responseBody).isNotNull();
        assertThat(responseBody.getStatus()).isEqualTo(RideStatus.COMPLETED);
        assertThat(responseBody.getParkingCompliance().isCompliant()).isFalse();
        assertThat(responseBody.getParkingCompliance().getViolationType()).isEqualTo("WHEELCHAIR_RAMP_BLOCKED");

        // Base unlock (100) + active time + 500 penalty >= 600
        assertThat(responseBody.getFareCents()).isGreaterThanOrEqualTo(600);

        ActiveRide persisted = activeRideRepository.findById(rideId).orElseThrow();
        assertThat(persisted.getIsCompliantParking()).isFalse();
        assertThat(persisted.getViolationReason()).isEqualTo("WHEELCHAIR_RAMP_BLOCKED");
    }
}
