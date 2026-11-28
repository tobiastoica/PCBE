package com.fleet.station.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ParkingComplianceDto {

    private boolean compliant;
    private String violationType;
    private double confidence;
    private String reasoning;
}
