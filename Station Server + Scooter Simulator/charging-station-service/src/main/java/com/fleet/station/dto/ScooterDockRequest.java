package com.fleet.station.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ScooterDockRequest {

    @NotBlank(message = "scooterId is required")
    private String scooterId;

    private Integer batteryLevel;

    private Integer slotNumber;
}
