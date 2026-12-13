package com.fleet.simulator.engine;

import com.fleet.simulator.model.GeoPoint;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Maintains the active directory of charging stations for multi-station routing and auto-docking.
 * Discovers all stations from Central Server when configured; falls back to static station-a/b properties otherwise.
 */
@Slf4j
@Service
public class StationRegistryService {

    public record StationInfo(String stationId, double lat, double lon, int port, String internalUrl) {
        public GeoPoint location() {
            return new GeoPoint(lat, lon);
        }
    }

    private final String centralUrl;
    private final String apiKey;
    private final RestClient restClient;
    private final Random random = new Random();
    private final Map<String, StationInfo> stations = new ConcurrentHashMap<>();

    public StationRegistryService(
            @Value("${fleet.central.url:}") String centralUrl,
            @Value("${fleet.central.api-key:fleet-secret-key-2026}") String apiKey,
            @Value("${simulator.station-a.id:station_a}") String stationAId,
            @Value("${simulator.station-a.lat:45.7538}") double stationALat,
            @Value("${simulator.station-a.lon:21.2257}") double stationALon,
            @Value("${simulator.station-a.url:http://station-a:8084}") String stationAUrl,
            @Value("${simulator.station-b.id:station_b}") String stationBId,
            @Value("${simulator.station-b.lat:45.7508}") double stationBLat,
            @Value("${simulator.station-b.lon:21.2211}") double stationBLon,
            @Value("${simulator.station-b.url:http://station-b:8085}") String stationBUrl) {
        this.centralUrl = centralUrl != null ? centralUrl.trim() : "";
        this.apiKey = apiKey;

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(1500);
        factory.setReadTimeout(2500);
        this.restClient = RestClient.builder().requestFactory(factory).build();

        // Seed baseline fallback stations for Edge-Only mode
        stations.put(stationAId, new StationInfo(stationAId, stationALat, stationALon, 8084, stationAUrl));
        stations.put(stationBId, new StationInfo(stationBId, stationBLat, stationBLon, 8085, stationBUrl));
    }

    @PostConstruct
    @Scheduled(fixedDelay = 30000)
    public void refreshStations() {
        if (centralUrl.isBlank()) {
            return;
        }
        try {
            Map<String, Object> overview = restClient.get()
                    .uri(centralUrl + "/api/v1/admin/fleet-overview")
                    .header("X-API-KEY", apiKey)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});

            if (overview != null && overview.get("stations") instanceof List<?> rawStations) {
                for (Object item : rawStations) {
                    if (item instanceof Map<?, ?> map) {
                        String id = String.valueOf(map.get("stationId"));
                        String status = String.valueOf(map.get("status"));
                        if (!"ACTIVE".equalsIgnoreCase(status) || id == null || id.isBlank() || "null".equals(id)) {
                            continue;
                        }
                        double lat = map.get("lat") instanceof Number n ? n.doubleValue() : 45.7538;
                        double lon = map.get("lon") instanceof Number n ? n.doubleValue() : 21.2257;
                        int port = map.get("port") instanceof Number n ? n.intValue() : 8084;
                        String host = id.toLowerCase().replaceAll("[^a-z0-9.-]", "-");
                        String url = "http://" + host + ":" + port;
                        stations.put(id, new StationInfo(id, lat, lon, port, url));
                    }
                }
                log.debug("Simulator station registry refreshed ({} active stations).", stations.size());
            }
        } catch (Exception e) {
            log.debug("Station registry refresh skipped (Central Server not ready yet at {}): {}", centralUrl, e.getMessage());
        }
    }

    public Optional<StationInfo> pickDestinationStation(String originStationId, GeoPoint startLocation) {
        List<StationInfo> candidates = new ArrayList<>();
        for (StationInfo st : stations.values()) {
            if (originStationId != null && originStationId.equalsIgnoreCase(st.stationId())) {
                continue;
            }
            if (startLocation != null && startLocation.distanceToMeters(st.location()) < 40.0) {
                continue;
            }
            candidates.add(st);
        }
        if (candidates.isEmpty()) {
            candidates.addAll(stations.values());
        }
        if (candidates.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(candidates.get(random.nextInt(candidates.size())));
    }

    public Optional<String> resolveStationUrl(String stationId) {
        if (stationId == null || stationId.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(stations.get(stationId)).map(StationInfo::internalUrl);
    }
}
