package com.fleet.station.controller;

import com.fleet.station.domain.InventoryStatus;
import com.fleet.station.domain.LocalInventory;
import com.fleet.station.dto.ScooterDockRequest;
import com.fleet.station.dto.ScooterDockResponse;
import com.fleet.station.kafka.StationHandoverProducer;
import com.fleet.station.repository.LocalInventoryRepository;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/api/v1/stations")
public class StationDockController {

    private final LocalInventoryRepository localInventoryRepository;
    private final StationHandoverProducer stationHandoverProducer;

    @Value("${station.id:station_a}")
    private String stationId;

    @Value("${station.url:http://localhost:8084}")
    private String stationUrl;

    @Value("${station.lat:45.7538}")
    private double stationLat;

    @Value("${station.lon:21.2257}")
    private double stationLon;

    public StationDockController(LocalInventoryRepository localInventoryRepository,
                                 StationHandoverProducer stationHandoverProducer) {
        this.localInventoryRepository = localInventoryRepository;
        this.stationHandoverProducer = stationHandoverProducer;
    }

    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        return ResponseEntity.ok(Map.of(
                "status", "UP",
                "stationId", stationId,
                "dockedCount", localInventoryRepository.count()
        ));
    }

    @GetMapping("/inventory")
    public ResponseEntity<List<LocalInventory>> getInventory() {
        return ResponseEntity.ok(localInventoryRepository.findAll());
    }

    @PostMapping("/dock")
    public ResponseEntity<ScooterDockResponse> dockScooter(@Valid @RequestBody ScooterDockRequest request) {
        String scooterId = request.getScooterId();
        log.info("Docking request received at station {} for scooter {}", stationId, scooterId);

        LocalInventory inventory = localInventoryRepository.findById(scooterId)
                .orElseGet(() -> LocalInventory.builder()
                        .scooterId(scooterId)
                        .model("Ninebot Max")
                        .build());

        inventory.setStatus(InventoryStatus.DOCKED);
        inventory.setCurrentLat(stationLat);
        inventory.setCurrentLon(stationLon);
        if (request.getBatteryLevel() != null) {
            inventory.setBatteryLevel(request.getBatteryLevel());
        } else if (inventory.getBatteryLevel() == null) {
            inventory.setBatteryLevel(85);
        }
        inventory.setLastUpdated(Instant.now());
        localInventoryRepository.save(inventory);

        stationHandoverProducer.emitScooterDocked(
                scooterId,
                stationId,
                stationUrl,
                inventory.getBatteryLevel(),
                request.getSlotNumber(),
                stationLat,
                stationLon
        );

        return ResponseEntity.ok(ScooterDockResponse.builder()
                .scooterId(scooterId)
                .dockedStationId(stationId)
                .status("DOCKED")
                .message("Scooter " + scooterId + " docked successfully at " + stationId)
                .build());
    }
}
