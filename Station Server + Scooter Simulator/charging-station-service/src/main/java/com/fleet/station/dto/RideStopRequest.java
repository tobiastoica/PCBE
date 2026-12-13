package com.fleet.station.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RideStopRequest {

    private String rideId;
    private Double lat;
    private Double lon;
    private String photoBase64;
    private String photoFilename;
}
