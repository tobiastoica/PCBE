package com.fleet.station.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ScooterDockResponse {

    private String scooterId;
    private String dockedStationId;
    private String status;
    private String message;
}
