package com.fleet.simulator;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fleet.simulator.engine.GridMovementEngine;
import com.fleet.simulator.engine.TripDecisionEngine;
import com.fleet.simulator.engine.VirtualThreadManager;
import com.fleet.simulator.kafka.RideLifecycleConsumer;
import com.fleet.simulator.model.GeoPoint;
import com.fleet.simulator.model.ScooterState;
import com.fleet.simulator.model.SimulatedScooter;
import com.fleet.simulator.model.TripType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
public class Stage5SimulatorMovementTest {

    @Autowired
    private GridMovementEngine gridMovementEngine;

    @Autowired
    private TripDecisionEngine tripDecisionEngine;

    @Autowired
    private VirtualThreadManager virtualThreadManager;

    @Autowired
    private RideLifecycleConsumer rideLifecycleConsumer;

    @Autowired
    private ObjectMapper objectMapper;

    @AfterEach
    void tearDown() {
        virtualThreadManager.stopAll();
    }

    @Test
    @DisplayName("Stage 5 - 2-Corner Manhattan routing produces two 90-degree turns and reaches destination")
    void testManhattanRoutingCalculation() {
        GeoPoint start = new GeoPoint(45.7538, 21.2257);
        GeoPoint target = new GeoPoint(45.7510, 21.2290);
        double latMid = start.lat() + ((target.lat() - start.lat()) / 2.0);

        SimulatedScooter scooter = SimulatedScooter.builder()
                .scooterId("sc_math_test")
                .startLocation(start)
                .currentLocation(start)
                .targetLocation(target)
                .currentLeg(1)
                .build();

        boolean leg1TurnObserved = false;
        boolean leg2TurnObserved = false;

        boolean arrived = false;
        for (int i = 0; i < 500 && !arrived; i++) {
            int legBefore = scooter.getCurrentLeg();
            arrived = gridMovementEngine.step(scooter, 15.0);

            if (legBefore == 1 && scooter.getCurrentLeg() == 2) {
                // Verified 90-degree turn from Latitude to Longitude
                assertThat(scooter.getCurrentLocation().lat()).isEqualTo(latMid);
                assertThat(scooter.getCurrentLocation().lon()).isEqualTo(start.lon());
                leg1TurnObserved = true;
            } else if (legBefore == 2 && scooter.getCurrentLeg() == 3) {
                // Verified 90-degree turn from Longitude to Latitude
                assertThat(scooter.getCurrentLocation().lat()).isEqualTo(latMid);
                assertThat(scooter.getCurrentLocation().lon()).isEqualTo(target.lon());
                leg2TurnObserved = true;
            }
        }

        assertThat(arrived).isTrue();
        assertThat(leg1TurnObserved).isTrue();
        assertThat(leg2TurnObserved).isTrue();
        assertThat(scooter.getCurrentLocation().distanceToMeters(target)).isLessThanOrEqualTo(1.0);
    }

    @Test
    @DisplayName("Stage 5 - Trip decision produces balanced ~50/50 distribution between Docking and Street")
    void test5050TripDecisionDistribution() {
        GeoPoint start = new GeoPoint(45.7538, 21.2257);
        int dockingTrips = 0;
        int streetTrips = 0;

        for (int i = 0; i < 100; i++) {
            TripDecisionEngine.TripDecision decision = tripDecisionEngine.decideTrip(start);
            if (decision.tripType() == TripType.DOCKING) {
                dockingTrips++;
            } else {
                streetTrips++;
                // Street trip destination should be within 200m - 600m
                double dist = start.distanceToMeters(decision.targetLocation());
                assertThat(dist).isBetween(200.0, 600.0);
            }
        }

        assertThat(dockingTrips).isGreaterThan(25);
        assertThat(streetTrips).isGreaterThan(25);
    }

    @Test
    @DisplayName("Stage 5 - Virtual Threads execute 50 concurrent scooters with active telemetry ticks")
    void testVirtualThreadConcurrency() throws InterruptedException {
        GeoPoint start = new GeoPoint(45.7538, 21.2257);
        GeoPoint target = new GeoPoint(45.7510, 21.2290);

        for (int i = 1; i <= 50; i++) {
            String scooterId = "sc_concurrent_" + i;
            virtualThreadManager.startTrip(scooterId, "rd_conc_" + i, start, target, TripType.DOCKING);
        }

        assertThat(virtualThreadManager.getActiveThreadCount()).isEqualTo(50);

        // Let virtual threads tick a few times
        Thread.sleep(150);

        SimulatedScooter scooter1 = virtualThreadManager.getScooter("sc_concurrent_1").orElseThrow();
        assertThat(scooter1.getState()).isEqualTo(ScooterState.MOVING);
        assertThat(scooter1.getCurrentLocation()).isNotEqualTo(start);

        virtualThreadManager.stopAll();
        assertThat(virtualThreadManager.getActiveThreadCount()).isEqualTo(0);
    }

    @Test
    @DisplayName("Stage 5 - Paused scooter freezes coordinates and resumes upon trigger")
    void testScooterPauseAndResume() throws InterruptedException {
        String scooterId = "sc_pause_test";
        GeoPoint start = new GeoPoint(45.7538, 21.2257);
        GeoPoint target = new GeoPoint(45.7510, 21.2290);

        virtualThreadManager.startTrip(scooterId, "rd_pause_01", start, target, TripType.DOCKING);
        Thread.sleep(80);

        // Pause
        virtualThreadManager.pauseScooter(scooterId);
        SimulatedScooter scooter = virtualThreadManager.getScooter(scooterId).orElseThrow();
        assertThat(scooter.getState()).isEqualTo(ScooterState.PAUSED);

        GeoPoint pausedLoc = scooter.getCurrentLocation();
        Thread.sleep(120);

        // Verify position froze
        assertThat(scooter.getCurrentLocation()).isEqualTo(pausedLoc);

        // Resume
        virtualThreadManager.resumeScooter(scooterId);
        assertThat(scooter.getState()).isEqualTo(ScooterState.MOVING);

        // Wait up to 1 second for coordinates to advance after resuming
        long deadline = System.currentTimeMillis() + 1000;
        while (scooter.getCurrentLocation().equals(pausedLoc) && System.currentTimeMillis() < deadline) {
            Thread.sleep(30);
        }
        assertThat(scooter.getCurrentLocation()).isNotEqualTo(pausedLoc);
    }

    @Test
    @DisplayName("Stage 5 - Kafka lifecycle events trigger automated start, pause, resume, and stop")
    void testLifecycleEventTriggers() throws Exception {
        String scooterId = "sc_lifecycle_01";

        // 1. RIDE_STARTED
        Map<String, Object> startEvent = Map.of(
                "eventType", "RIDE_STARTED",
                "rideId", "rd_lifecycle_99",
                "scooterId", scooterId,
                "startLatitude", 45.7538,
                "startLongitude", 21.2257
        );
        rideLifecycleConsumer.consumeLifecycleEvent(objectMapper.writeValueAsString(startEvent));

        SimulatedScooter scooter = virtualThreadManager.getScooter(scooterId).orElseThrow();
        assertThat(scooter.getState()).isEqualTo(ScooterState.MOVING);
        assertThat(virtualThreadManager.getActiveThreadCount()).isGreaterThanOrEqualTo(1);

        // 2. RIDE_PAUSED
        Map<String, Object> pauseEvent = Map.of(
                "eventType", "RIDE_PAUSED",
                "scooterId", scooterId
        );
        rideLifecycleConsumer.consumeLifecycleEvent(objectMapper.writeValueAsString(pauseEvent));
        assertThat(scooter.getState()).isEqualTo(ScooterState.PAUSED);

        // 3. RIDE_RESUMED
        Map<String, Object> resumeEvent = Map.of(
                "eventType", "RIDE_RESUMED",
                "scooterId", scooterId
        );
        rideLifecycleConsumer.consumeLifecycleEvent(objectMapper.writeValueAsString(resumeEvent));
        assertThat(scooter.getState()).isEqualTo(ScooterState.MOVING);

        // 4. RIDE_ENDED
        Map<String, Object> endEvent = Map.of(
                "eventType", "RIDE_ENDED",
                "scooterId", scooterId
        );
        rideLifecycleConsumer.consumeLifecycleEvent(objectMapper.writeValueAsString(endEvent));
        assertThat(scooter.getState()).isEqualTo(ScooterState.STOPPED);
    }
}
