package com.fleet.station.config;

import com.fleet.station.domain.InventoryStatus;
import com.fleet.station.domain.LocalInventory;
import com.fleet.station.domain.RideStatus;
import com.fleet.station.repository.ActiveRideRepository;
import com.fleet.station.repository.LocalInventoryRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Synchronizes initial local SQLite scooter inventory from Central Server at startup when CENTRAL_SERVER_URL is configured.
 * Gracefully degrades to standalone Edge-Only mode if Central Server is not configured or unreachable.
 */
@Slf4j
@Component
public class StationBootstrapSync implements ApplicationRunner {

    private final LocalInventoryRepository localInventoryRepository;
    private final ActiveRideRepository activeRideRepository;
    private final String stationId;
    private final String centralUrl;
    private final String apiKey;
    private final RestClient restClient;

    public StationBootstrapSync(
            LocalInventoryRepository localInventoryRepository,
            ActiveRideRepository activeRideRepository,
            @Value("${station.id:station_a}") String stationId,
            @Value("${fleet.central.url:}") String centralUrl,
            @Value("${fleet.central.api-key:fleet-secret-key-2026}") String apiKey) {
        this.localInventoryRepository = localInventoryRepository;
        this.activeRideRepository = activeRideRepository;
        this.stationId = stationId;
        this.centralUrl = centralUrl != null ? centralUrl.trim() : "";
        this.apiKey = apiKey;

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2000);
        factory.setReadTimeout(3000);
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    @Override
    public void run(ApplicationArguments args) {
        if (centralUrl.isBlank()) {
            log.info("Central Server URL not configured; station {} running in Edge-Only mode.", stationId);
            return;
        }

        String url = centralUrl + "/api/v1/admin/stations/" + stationId + "/scooters";
        for (int attempt = 1; attempt <= 5; attempt++) {
            try {
                List<Map<String, Object>> scooters = restClient.get()
                        .uri(url)
                        .header("X-API-KEY", apiKey)
                        .retrieve()
                        .body(new ParameterizedTypeReference<>() {});

                if (scooters != null) {
                    int synced = syncInventory(scooters);
                    log.info("Synced {} assigned scooters from Central Server into {} SQLite inventory.", synced, stationId);
                }
                return;
            } catch (Exception e) {
                log.debug("Attempt {}/5 to sync inventory from {} failed: {}", attempt, url, e.getMessage());
                if (attempt < 5) {
                    try {
                        Thread.sleep(1500);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
            }
        }
        log.warn("Could not sync initial inventory from Central Server at {}; continuing with local SQLite state.", url);
    }

    private int syncInventory(List<Map<String, Object>> scooters) {
        int count = 0;
        Instant now = Instant.now();
        for (Map<String, Object> item : scooters) {
            String scooterId = String.valueOf(item.get("scooterId"));
            if (scooterId == null || scooterId.isBlank() || "null".equals(scooterId)) {
                continue;
            }
            if (activeRideRepository.findByScooterIdAndStatusIn(
                    scooterId, Set.of(RideStatus.RESERVED, RideStatus.MOVING, RideStatus.PAUSED)).isPresent()) {
                continue;
            }

            String model = String.valueOf(item.getOrDefault("model", "Ninebot Max G2"));
            int battery = item.get("batteryLevel") instanceof Number n ? n.intValue() : 90;
            double lat = item.get("lat") instanceof Number n ? n.doubleValue() : 45.7538;
            double lon = item.get("lon") instanceof Number n ? n.doubleValue() : 21.2257;
            String remoteStatus = String.valueOf(item.getOrDefault("status", "AVAILABLE"));
            InventoryStatus invStatus = "RESERVED".equalsIgnoreCase(remoteStatus)
                    ? InventoryStatus.RESERVED
                    : ("MOVING".equalsIgnoreCase(remoteStatus) ? InventoryStatus.IN_USE : InventoryStatus.DOCKED);

            LocalInventory inv = localInventoryRepository.findById(scooterId)
                    .orElseGet(() -> LocalInventory.builder().scooterId(scooterId).build());
            inv.setModel(model);
            inv.setBatteryLevel(battery);
            inv.setStatus(invStatus);
            inv.setCurrentLat(lat);
            inv.setCurrentLon(lon);
            inv.setLastUpdated(now);
            localInventoryRepository.save(inv);
            count++;
        }
        return count;
    }
}
