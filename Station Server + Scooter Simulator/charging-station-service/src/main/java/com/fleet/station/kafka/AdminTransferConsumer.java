package com.fleet.station.kafka;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fleet.station.domain.InventoryStatus;
import com.fleet.station.domain.LocalInventory;
import com.fleet.station.domain.RideStatus;
import com.fleet.station.repository.ActiveRideRepository;
import com.fleet.station.repository.LocalInventoryRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Set;

/**
 * Listens for administrative scooter relocation / rebalancing commands from Central Server
 * and keeps local SQLite station inventory synchronized.
 */
@Slf4j
@Component
public class AdminTransferConsumer {

    private final LocalInventoryRepository localInventoryRepository;
    private final ActiveRideRepository activeRideRepository;
    private final ObjectMapper objectMapper;
    private final String stationId;
    private final double stationLat;
    private final double stationLon;

    public AdminTransferConsumer(
            LocalInventoryRepository localInventoryRepository,
            ActiveRideRepository activeRideRepository,
            ObjectMapper objectMapper,
            @Value("${station.id:station_a}") String stationId,
            @Value("${station.lat:45.7538}") double stationLat,
            @Value("${station.lon:21.2257}") double stationLon) {
        this.localInventoryRepository = localInventoryRepository;
        this.activeRideRepository = activeRideRepository;
        this.objectMapper = objectMapper;
        this.stationId = stationId;
        this.stationLat = stationLat;
        this.stationLon = stationLon;
    }

    @KafkaListener(
            topics = "${fleet.kafka.topics.admin-transfer:admin-transfer-commands}",
            groupId = "${station.id:station_a}-admin-transfer-group"
    )
    @Transactional
    public void consumeAdminTransfer(String message) {
        try {
            JsonNode root = objectMapper.readTree(message);
            JsonNode payload = root.has("payload") && !root.path("payload").isNull() ? root.path("payload") : root;

            String sourceStationId = payload.path("sourceStationId").asText("");
            String targetStationId = payload.path("targetStationId").asText("");
            JsonNode scooterIdsNode = payload.path("scooterIds");
            if (!scooterIdsNode.isArray()) {
                return;
            }

            boolean isSource = stationId.equalsIgnoreCase(sourceStationId);
            boolean isTarget = stationId.equalsIgnoreCase(targetStationId);
            if (!isSource && !isTarget) {
                return;
            }

            Instant now = Instant.now();
            for (JsonNode idNode : scooterIdsNode) {
                String scooterId = idNode.asText("");
                if (scooterId.isBlank()) {
                    continue;
                }

                if (isSource && activeRideRepository.findByScooterIdAndStatusIn(
                        scooterId, Set.of(RideStatus.RESERVED, RideStatus.MOVING, RideStatus.PAUSED)).isEmpty()) {
                    localInventoryRepository.deleteById(scooterId);
                    log.info("Admin transfer removed scooter {} from {} local inventory.", scooterId, stationId);
                }

                if (isTarget) {
                    LocalInventory inv = localInventoryRepository.findById(scooterId)
                            .orElseGet(() -> LocalInventory.builder()
                                    .scooterId(scooterId)
                                    .model("Ninebot Max G2")
                                    .batteryLevel(85)
                                    .build());
                    inv.setStatus(InventoryStatus.DOCKED);
                    inv.setCurrentLat(stationLat);
                    inv.setCurrentLon(stationLon);
                    inv.setLastUpdated(now);
                    localInventoryRepository.save(inv);
                    log.info("Admin transfer added scooter {} into {} local inventory.", scooterId, stationId);
                }
            }
        } catch (Exception e) {
            log.error("Failed to process admin transfer command: {}", e.getMessage(), e);
        }
    }
}
