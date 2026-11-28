package com.fleet.simulator.engine;

import com.fleet.simulator.model.GeoPoint;
import com.fleet.simulator.model.SimulatedScooter;
import org.springframework.stereotype.Component;

@Component
public class GridMovementEngine {

    public static final double METERS_PER_DEG_LAT = 111_139.0;
    public static final double DEFAULT_SPEED_KMH = 18.0;
    public static final double DEFAULT_STEP_METERS = 15.0; // ~18 km/h over 3s = 5 m/s * 3s = 15m

    /**
     * Advances the scooter along the 2-Corner Manhattan route for one tick.
     * Route structure:
     * - Leg 1: Move along Latitude from startLat to latMid
     * - Leg 2: Turn 90 deg, move along Longitude from startLon to targetLon
     * - Leg 3: Turn 90 deg, move along Latitude from latMid to targetLat
     *
     * @param scooter the simulated scooter to advance
     * @param stepMeters displacement in meters for this tick
     * @return true if destination has been reached, false otherwise
     */
    public boolean step(SimulatedScooter scooter, double stepMeters) {
        GeoPoint start = scooter.getStartLocation();
        GeoPoint target = scooter.getTargetLocation();
        GeoPoint current = scooter.getCurrentLocation();

        if (start == null || target == null || current == null) {
            return true;
        }

        if (scooter.getCurrentLeg() >= 4) {
            scooter.setCurrentLocation(target);
            return true;
        }

        double latMid = start.lat() + ((target.lat() - start.lat()) / 2.0);

        if (scooter.getCurrentLeg() == 1) {
            double dir = Math.signum(latMid - current.lat());
            double stepLat = stepMeters / METERS_PER_DEG_LAT;
            if (dir == 0 || Math.abs(latMid - current.lat()) <= stepLat) {
                scooter.setCurrentLocation(new GeoPoint(latMid, start.lon()));
                scooter.setCurrentLeg(2);
            } else {
                scooter.setCurrentLocation(new GeoPoint(current.lat() + (dir * stepLat), start.lon()));
            }
            return false;
        }

        if (scooter.getCurrentLeg() == 2) {
            double dir = Math.signum(target.lon() - current.lon());
            double metersPerDegLon = METERS_PER_DEG_LAT * Math.cos(Math.toRadians(latMid));
            double stepLon = stepMeters / Math.max(10_000.0, metersPerDegLon);
            if (dir == 0 || Math.abs(target.lon() - current.lon()) <= stepLon) {
                scooter.setCurrentLocation(new GeoPoint(latMid, target.lon()));
                scooter.setCurrentLeg(3);
            } else {
                scooter.setCurrentLocation(new GeoPoint(latMid, current.lon() + (dir * stepLon)));
            }
            return false;
        }

        if (scooter.getCurrentLeg() == 3) {
            double dir = Math.signum(target.lat() - current.lat());
            double stepLat = stepMeters / METERS_PER_DEG_LAT;
            if (dir == 0 || Math.abs(target.lat() - current.lat()) <= stepLat) {
                scooter.setCurrentLocation(target);
                scooter.setCurrentLeg(4);
                return true;
            } else {
                scooter.setCurrentLocation(new GeoPoint(current.lat() + (dir * stepLat), target.lon()));
            }
            return false;
        }

        return true;
    }
}
