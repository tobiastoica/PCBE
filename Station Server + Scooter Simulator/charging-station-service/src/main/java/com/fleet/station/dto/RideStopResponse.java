package com.fleet.station.dto;

import com.fleet.station.domain.RideStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RideStopResponse {

    private String rideId;
    private RideStatus status;
    private long durationSeconds;
    private long distanceMeters;
    private int fareCents;
    private ParkingComplianceDto parkingCompliance;
}
