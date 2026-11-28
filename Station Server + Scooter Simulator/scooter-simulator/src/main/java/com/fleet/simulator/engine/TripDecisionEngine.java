package com.fleet.simulator.engine;

import com.fleet.simulator.model.GeoPoint;
import com.fleet.simulator.model.TripType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.Random;

@Component
public class TripDecisionEngine {

    public record TripDecision(TripType tripType, GeoPoint targetLocation) {}

    public record ResolvedTripDecision(TripType tripType, GeoPoint targetLocation,
                                       String targetStationId, String targetStationUrl) {}

    private final GeoPoint stationBLocation;
    private final StationRegistryService stationRegistryService;
    private final Random random;

    @Autowired
    public TripDecisionEngine(
            @Value("${simulator.station-b.lat:45.7508}") double stationBLat,
            @Value("${simulator.station-b.lon:21.2211}") double stationBLon,
            @Autowired(required = false) StationRegistryService stationRegistryService
    ) {
        this.stationBLocation = new GeoPoint(stationBLat, stationBLon);
        this.stationRegistryService = stationRegistryService;
        this.random = new Random();
    }

    public TripDecision decideTrip(GeoPoint startLocation) {
        ResolvedTripDecision resolved = decideTripWithTarget(startLocation, null);
        return new TripDecision(resolved.tripType(), resolved.targetLocation());
    }

    public ResolvedTripDecision decideTripWithTarget(GeoPoint startLocation, String originStationId) {
        // 50% chance of Docking Trip vs Street Trip
        boolean isDocking = random.nextBoolean();

        if (isDocking) {
            if (stationRegistryService != null) {
                Optional<StationRegistryService.StationInfo> target =
                        stationRegistryService.pickDestinationStation(originStationId, startLocation);
                if (target.isPresent()) {
                    StationRegistryService.StationInfo st = target.get();
                    return new ResolvedTripDecision(TripType.DOCKING, st.location(), st.stationId(), st.internalUrl());
                }
            }
            return new ResolvedTripDecision(TripType.DOCKING, stationBLocation, "station_b", "http://station-b:8085");
        } else {
            // Generate a random urban point ~250m to ~500m away
            double angle = random.nextDouble() * 2.0 * Math.PI;
            double distanceMeters = 250.0 + (random.nextDouble() * 250.0);

            double deltaLat = (distanceMeters * Math.cos(angle)) / GridMovementEngine.METERS_PER_DEG_LAT;
            double metersPerDegLon = GridMovementEngine.METERS_PER_DEG_LAT * Math.cos(Math.toRadians(startLocation.lat()));
            double deltaLon = (distanceMeters * Math.sin(angle)) / Math.max(10_000.0, metersPerDegLon);

            GeoPoint streetTarget = new GeoPoint(startLocation.lat() + deltaLat, startLocation.lon() + deltaLon);
            return new ResolvedTripDecision(TripType.STREET, streetTarget, null, null);
        }
    }
}
