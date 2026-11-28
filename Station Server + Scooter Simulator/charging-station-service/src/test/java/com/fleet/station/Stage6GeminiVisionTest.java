package com.fleet.station;

import com.fleet.station.client.GeminiVisionClient;
import com.fleet.station.client.dto.ParkingComplianceResult;
import com.fleet.station.domain.ActiveRide;
import com.fleet.station.domain.InventoryStatus;
import com.fleet.station.domain.LocalInventory;
import com.fleet.station.domain.RideStatus;
import com.fleet.station.domain.RoutePoint;
import com.fleet.station.dto.RideStopResponse;
import com.fleet.station.repository.ActiveRideRepository;
import com.fleet.station.repository.LocalInventoryRepository;
import com.fleet.station.repository.RoutePointRepository;
import com.fleet.station.service.RideService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
public class Stage6GeminiVisionTest {

    @Autowired
    private RideService rideService;

    @Autowired
    private GeminiVisionClient geminiVisionClient;

    @Autowired
    private ActiveRideRepository activeRideRepository;

    @Autowired
    private LocalInventoryRepository localInventoryRepository;

    @Autowired
    private RoutePointRepository routePointRepository;

    private static final String SCOOTER_ID = "sc_stage6_val";
    private static final String RIDE_ID_COMPLIANT = "rd_stage6_comp";
    private static final String RIDE_ID_VIOLATION = "rd_stage6_viol";

    @BeforeEach
    void initCleanState() {
        routePointRepository.deleteAll();
        activeRideRepository.deleteAll();
        localInventoryRepository.deleteAll();

        LocalInventory inventory = LocalInventory.builder()
                .scooterId(SCOOTER_ID)
                .model("Ninebot-G30")
                .batteryLevel(85)
                .status(InventoryStatus.IN_USE)
                .currentLat(45.7538)
                .currentLon(21.2257)
                .lastUpdated(Instant.now())
                .build();
        localInventoryRepository.save(inventory);
    }

    @Test
    @DisplayName("Stage 6.1: Compliant parking verification applies standard fare and updates state")
    void verifyCompliantParkingFlow() {
        Instant startTime = Instant.now().minus(10, ChronoUnit.MINUTES);
        ActiveRide ride = ActiveRide.builder()
                .rideId(RIDE_ID_COMPLIANT)
                .scooterId(SCOOTER_ID)
                .userId("usr_test_stage6")
                .status(RideStatus.MOVING)
                .reservedAt(startTime.minus(2, ChronoUnit.MINUTES))
                .startedAt(startTime)
                .totalPauseSeconds(0L)
                .build();
        activeRideRepository.save(ride);

        RoutePoint pt1 = RoutePoint.builder()
                .rideId(RIDE_ID_COMPLIANT)
                .lat(45.7538)
                .lon(21.2257)
                .speedKmh(18.0)
                .batteryLevel(85)
                .timestamp(startTime)
                .build();
        RoutePoint pt2 = RoutePoint.builder()
                .rideId(RIDE_ID_COMPLIANT)
                .lat(45.7550)
                .lon(21.2270)
                .speedKmh(16.5)
                .batteryLevel(83)
                .timestamp(Instant.now())
                .build();
        routePointRepository.save(pt1);
        routePointRepository.save(pt2);

        byte[] fakePhoto = new byte[]{1, 2, 3, 4};
        RideStopResponse stopResp = rideService.stopRide(
                RIDE_ID_COMPLIANT,
                45.7550,
                21.2270,
                fakePhoto,
                "image/jpeg",
                "compliant_sidewalk_bay.jpg"
        );

        assertThat(stopResp).isNotNull();
        assertThat(stopResp.getStatus()).isEqualTo(RideStatus.COMPLETED);
        assertThat(stopResp.getParkingCompliance()).isNotNull();
        assertThat(stopResp.getParkingCompliance().isCompliant()).isTrue();
        assertThat(stopResp.getParkingCompliance().getViolationType()).isEqualTo("NONE");
        assertThat(stopResp.getDistanceMeters()).isGreaterThan(50L);

        // 10 minutes active = 100c unlock + 10 * 25c = 350c (no penalty)
        assertThat(stopResp.getFareCents()).isEqualTo(350);

        ActiveRide persisted = activeRideRepository.findById(RIDE_ID_COMPLIANT).orElseThrow();
        assertThat(persisted.getStatus()).isEqualTo(RideStatus.COMPLETED);
        assertThat(persisted.getIsCompliantParking()).isTrue();
        assertThat(persisted.getViolationReason()).isNull();

        LocalInventory inv = localInventoryRepository.findById(SCOOTER_ID).orElseThrow();
        assertThat(inv.getStatus()).isEqualTo(InventoryStatus.DOCKED);
    }

    @Test
    @DisplayName("Stage 6.2: Parking obstruction violation incurs 500c penalty fee")
    void verifyObstructionParkingPenaltyFlow() {
        Instant startTime = Instant.now().minus(5, ChronoUnit.MINUTES);
        ActiveRide ride = ActiveRide.builder()
                .rideId(RIDE_ID_VIOLATION)
                .scooterId(SCOOTER_ID)
                .userId("usr_test_stage6")
                .status(RideStatus.MOVING)
                .reservedAt(startTime.minus(1, ChronoUnit.MINUTES))
                .startedAt(startTime)
                .totalPauseSeconds(0L)
                .build();
        activeRideRepository.save(ride);

        byte[] fakePhoto = new byte[]{1, 2, 3, 4};
        RideStopResponse stopResp = rideService.stopRide(
                RIDE_ID_VIOLATION,
                45.7560,
                21.2280,
                fakePhoto,
                "image/jpeg",
                "violation_ramp_blocking.jpg"
        );

        assertThat(stopResp).isNotNull();
        assertThat(stopResp.getStatus()).isEqualTo(RideStatus.COMPLETED);
        assertThat(stopResp.getParkingCompliance()).isNotNull();
        assertThat(stopResp.getParkingCompliance().isCompliant()).isFalse();
        assertThat(stopResp.getParkingCompliance().getViolationType()).isEqualTo("WHEELCHAIR_RAMP_BLOCKED");

        // 5 minutes active = 100c base + 5 * 25c = 225c standard fare
        // Violation penalty = 500c -> Total = 725c
        assertThat(stopResp.getFareCents()).isEqualTo(725);

        ActiveRide persisted = activeRideRepository.findById(RIDE_ID_VIOLATION).orElseThrow();
        assertThat(persisted.getStatus()).isEqualTo(RideStatus.COMPLETED);
        assertThat(persisted.getIsCompliantParking()).isFalse();
        assertThat(persisted.getViolationReason()).isEqualTo("WHEELCHAIR_RAMP_BLOCKED");
    }

    @Test
    @DisplayName("Stage 6.3: Gemini vision fallback degrades gracefully without throwing errors")
    void verifyGeminiFallbackGracefulDegradation() {
        ParkingComplianceResult result = geminiVisionClient.inspectParking(null, null, "valid_parking.jpg");
        assertThat(result).isNotNull();
        assertThat(result.isCompliant()).isTrue();
    }
}
