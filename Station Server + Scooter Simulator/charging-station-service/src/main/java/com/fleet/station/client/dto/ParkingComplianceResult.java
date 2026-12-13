package com.fleet.station.client.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ParkingComplianceResult {

    @Builder.Default
    private boolean compliant = true;

    @Builder.Default
    private String violationType = "NONE";

    @Builder.Default
    private double confidence = 1.0;

    @Builder.Default
    private String reasoning = "Parking complies with municipal regulations.";
}
