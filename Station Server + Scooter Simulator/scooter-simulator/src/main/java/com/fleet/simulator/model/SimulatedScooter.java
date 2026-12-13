package com.fleet.simulator.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SimulatedScooter {

    private String scooterId;
    private String rideId;
    private String originStationId;
    private String originStationUrl;
    private String targetStationId;
    private String targetStationUrl;

    @Builder.Default
    private volatile ScooterState state = ScooterState.AVAILABLE;

    private TripType tripType;

    private GeoPoint startLocation;
    private volatile GeoPoint currentLocation;
    private GeoPoint targetLocation;

    @Builder.Default
    private double speedKmh = 18.0;

    @Builder.Default
    private int batteryLevel = 95;

    @Builder.Default
    private int currentLeg = 1;

    @Builder.Default
    private Instant lastUpdated = Instant.now();
}
