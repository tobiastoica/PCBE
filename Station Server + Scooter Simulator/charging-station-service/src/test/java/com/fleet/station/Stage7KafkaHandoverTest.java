package com.fleet.station;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fleet.station.controller.StationDockController;
import com.fleet.station.domain.ActiveRide;
import com.fleet.station.domain.InventoryStatus;
import com.fleet.station.domain.LocalInventory;
import com.fleet.station.domain.RideStatus;
import com.fleet.station.domain.RoutePoint;
import com.fleet.station.dto.ScooterDockRequest;
import com.fleet.station.dto.ScooterDockResponse;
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
public class Stage7KafkaHandoverTest {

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

    private static final String SCOOTER_ID = "sc_handover_01";
    private static final String RIDE_ID = "rd_handover_01";

    @BeforeEach
    void resetData() {
        routePointRepository.deleteAll();
        activeRideRepository.deleteAll();
        localInventoryRepository.deleteAll();
    }

    @Test
    @DisplayName("Stage 7.1: Docking at station updates local inventory and returns DOCKED response")
    void testStationDockRegistersInventory() {
        ScooterDockRequest request = ScooterDockRequest.builder()
                .scooterId(SCOOTER_ID)
                .batteryLevel(88)
                .slotNumber(3)
                .build();

        ResponseEntity<ScooterDockResponse> response = stationDockController.dockScooter(request);

        assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getScooterId()).isEqualTo(SCOOTER_ID);
        assertThat(response.getBody().getStatus()).isEqualTo("DOCKED");

        LocalInventory persisted = localInventoryRepository.findById(SCOOTER_ID).orElseThrow();
        assertThat(persisted.getStatus()).isEqualTo(InventoryStatus.DOCKED);
        assertThat(persisted.getBatteryLevel()).isEqualTo(88);
    }

    @Test
    @DisplayName("Stage 7.2: Handover SCOOTER_DOCKED event auto-completes active ride with 100% compliance")
    void testInterStationDockingHandoverAutoCompletesRide() throws Exception {
        Instant startTime = Instant.now().minus(8, ChronoUnit.MINUTES);
        ActiveRide ride = ActiveRide.builder()
                .rideId(RIDE_ID)
                .scooterId(SCOOTER_ID)
                .userId("usr_handover_demo")
                .status(RideStatus.MOVING)
                .reservedAt(startTime.minus(1, ChronoUnit.MINUTES))
                .startedAt(startTime)
                .totalPauseSeconds(0L)
                .build();
        activeRideRepository.save(ride);

        RoutePoint pt1 = RoutePoint.builder()
                .rideId(RIDE_ID)
                .lat(45.7538)
                .lon(21.2257)
                .speedKmh(15.0)
                .batteryLevel(90)
                .timestamp(startTime)
                .build();
        RoutePoint pt2 = RoutePoint.builder()
                .rideId(RIDE_ID)
                .lat(45.7510)
                .lon(21.2290)
                .speedKmh(0.0)
                .batteryLevel(87)
                .timestamp(Instant.now())
                .build();
        routePointRepository.save(pt1);
        routePointRepository.save(pt2);

        LocalInventory localInv = LocalInventory.builder()
                .scooterId(SCOOTER_ID)
                .model("Ninebot-G30")
                .batteryLevel(90)
                .status(InventoryStatus.IN_USE)
                .lastUpdated(startTime)
                .build();
        localInventoryRepository.save(localInv);

        // Handover event: Scooter arrived at Station B
        Map<String, Object> handoverPayload = Map.of(
                "eventType", "SCOOTER_DOCKED",
                "scooterId", SCOOTER_ID,
                "dockedStationId", "station_b",
                "dockedStationUrl", "http://localhost:8085",
                "batteryLevel", 87
        );
        String json = objectMapper.writeValueAsString(handoverPayload);

        stationHandoverConsumer.consumeHandoverEvent(json);

        ActiveRide updatedRide = activeRideRepository.findById(RIDE_ID).orElseThrow();
        assertThat(updatedRide.getStatus()).isEqualTo(RideStatus.COMPLETED);
        assertThat(updatedRide.getIsCompliantParking()).isTrue();
        assertThat(updatedRide.getViolationReason()).isNull();
        assertThat(updatedRide.getCompletedAt()).isNotNull();

        // 8 minutes: 100c unlock + 8 * 25c = 300c (no violation penalty)
        assertThat(updatedRide.getFareCents()).isEqualTo(300);

        // Scooter should be removed from this station's local inventory since it is now at station_b
        assertThat(localInventoryRepository.findById(SCOOTER_ID)).isEmpty();
    }

    @Test
    @DisplayName("Stage 7.3: Handover event from the same station is ignored to prevent redundant processing")
    void testIgnoreHandoverEventFromSameStation() throws Exception {
        Map<String, Object> selfDockPayload = Map.of(
                "eventType", "SCOOTER_DOCKED",
                "scooterId", SCOOTER_ID,
                "dockedStationId", "test_station" // test_station is configured in test application.yml
        );
        String json = objectMapper.writeValueAsString(selfDockPayload);

        // Should not throw or fail
        stationHandoverConsumer.consumeHandoverEvent(json);
        assertThat(activeRideRepository.count()).isEqualTo(0);
    }

    @Test
    @DisplayName("Stage 7.4: Handover event for unmanaged scooter is safely ignored")
    void testIgnoreHandoverForUnmanagedScooter() throws Exception {
        Map<String, Object> unmanagedPayload = Map.of(
                "eventType", "SCOOTER_DOCKED",
                "scooterId", "sc_unknown_999",
                "dockedStationId", "station_b"
        );
        String json = objectMapper.writeValueAsString(unmanagedPayload);

        stationHandoverConsumer.consumeHandoverEvent(json);
        assertThat(activeRideRepository.count()).isEqualTo(0);
    }
}
