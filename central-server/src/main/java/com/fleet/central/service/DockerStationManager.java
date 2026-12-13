package com.fleet.central.service;

import com.fleet.central.domain.ChargingStation;
import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.command.CreateContainerResponse;
import com.github.dockerjava.api.command.InspectImageResponse;
import com.github.dockerjava.api.model.Bind;
import com.github.dockerjava.api.model.Container;
import com.github.dockerjava.api.model.ExposedPort;
import com.github.dockerjava.api.model.HostConfig;
import com.github.dockerjava.api.model.Ports;
import com.github.dockerjava.api.model.Volume;
import com.github.dockerjava.core.DefaultDockerClientConfig;
import com.github.dockerjava.core.DockerClientImpl;
import com.github.dockerjava.httpclient5.ApacheDockerHttpClient;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

@Service
public class DockerStationManager {

    private static final Logger log = LoggerFactory.getLogger(DockerStationManager.class);
    private static final String LABEL_MANAGED = "com.fleet.managed";
    private static final String LABEL_STATION_ID = "com.fleet.station-id";

    private final String dockerHost;
    private final String stationImage;
    private final String dockerNetwork;
    private final String centralUrl;
    private final String fleetApiKey;
    private final String geminiApiKey;
    private final boolean geminiMockEnabled;
    private final boolean cleanupOnShutdown;
    private DockerClient dockerClient;

    public DockerStationManager(
            @Value("${fleet.docker.host:unix:///var/run/docker.sock}") String dockerHost,
            @Value("${fleet.docker.station-image:fleet-charging-station:latest}") String stationImage,
            @Value("${fleet.docker.network:fleet-net}") String dockerNetwork,
            @Value("${fleet.docker.central-url:http://central-server:8081}") String centralUrl,
            @Value("${fleet.security.api-key:fleet-secret-key-2026}") String fleetApiKey,
            @Value("${fleet.gemini.api-key:}") String geminiApiKey,
            @Value("${fleet.gemini.mock-enabled:true}") boolean geminiMockEnabled,
            @Value("${fleet.docker.cleanup-on-shutdown:true}") boolean cleanupOnShutdown) {
        this.dockerHost = dockerHost;
        this.stationImage = stationImage;
        this.dockerNetwork = dockerNetwork;
        this.centralUrl = centralUrl;
        this.fleetApiKey = fleetApiKey;
        this.geminiApiKey = geminiApiKey != null ? geminiApiKey : "";
        this.geminiMockEnabled = geminiMockEnabled;
        this.cleanupOnShutdown = cleanupOnShutdown;
        initDockerClient();
    }

    private void initDockerClient() {
        try {
            DefaultDockerClientConfig config = DefaultDockerClientConfig.createDefaultConfigBuilder()
                    .withDockerHost(dockerHost)
                    .build();

            ApacheDockerHttpClient httpClient = new ApacheDockerHttpClient.Builder()
                    .dockerHost(URI.create(dockerHost))
                    .sslConfig(config.getSSLConfig())
                    .maxConnections(50)
                    .connectionTimeout(Duration.ofSeconds(5))
                    .responseTimeout(Duration.ofSeconds(20))
                    .build();

            this.dockerClient = DockerClientImpl.getInstance(config, httpClient);
        } catch (Exception e) {
            log.warn("Docker daemon connection initialization skipped: {}", e.getMessage());
            this.dockerClient = null;
        }
    }

    /**
     * Ensures a container for the given station exists, matches the current image, and is running.
     */
    public String reconcileStation(ChargingStation station) {
        return spawnStationContainer(
                station.getStationId(),
                station.getName(),
                station.getLat(),
                station.getLon(),
                station.getPort()
        );
    }

    /**
     * Spawns (or reconciles) a charging station container on the fleet network with persistent volume and port mapping.
     */
    public String spawnStationContainer(String stationId, String stationName, double lat, double lon, int port) {
        if (dockerClient != null) {
            try {
                String targetImageId = inspectImageId();
                Optional<Container> existingOpt = findExistingContainer(stationId);

                if (existingOpt.isPresent()) {
                    Container existing = existingOpt.get();
                    boolean sameImage = targetImageId == null || Objects.equals(existing.getImageId(), targetImageId);
                    if (sameImage) {
                        if (!"running".equalsIgnoreCase(existing.getState())) {
                            dockerClient.startContainerCmd(existing.getId()).exec();
                            log.info("Started existing Docker container {} for station {} on port {}", existing.getId(), stationId, port);
                        } else {
                            log.info("Reusing running Docker container {} for station {} on port {}", existing.getId(), stationId, port);
                        }
                        return truncateId(existing.getId());
                    }

                    log.info("Recreating stale container {} for station {} due to updated image", existing.getId(), stationId);
                    removeContainerSafely(existing.getId());
                }

                return createAndStartContainer(stationId, stationName, lat, lon, port);
            } catch (Exception e) {
                log.error("Failed to spawn/reconcile Docker container for station {}: {}", stationId, e.getMessage());
            }
        }

        // Fallback simulated container ID when Docker daemon is not mounted or in dev environment
        String simulatedId = "sim_dock_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        log.info("Simulated station container registered for {} with ID: {}", stationId, simulatedId);
        return simulatedId;
    }

    private String createAndStartContainer(String stationId, String stationName, double lat, double lon, int port) {
        String containerName = normalizeName(stationId);
        String volumeName = "station_data_" + containerName;
        ensureVolume(volumeName);

        ExposedPort tcpPort = ExposedPort.tcp(port);
        Ports portBindings = new Ports(tcpPort, Ports.Binding.bindPort(port));
        HostConfig hostConfig = HostConfig.newHostConfig()
                .withNetworkMode(dockerNetwork)
                .withPortBindings(portBindings)
                .withBinds(new Bind(volumeName, new Volume("/data")));

        CreateContainerResponse container = dockerClient.createContainerCmd(stationImage)
                .withName(containerName)
                .withAliases(containerName, stationId)
                .withLabels(Map.of(
                        LABEL_MANAGED, "true",
                        LABEL_STATION_ID, stationId
                ))
                .withExposedPorts(tcpPort)
                .withHostConfig(hostConfig)
                .withEnv(buildEnvironment(stationId, containerName, stationName, lat, lon, port))
                .exec();

        dockerClient.startContainerCmd(container.getId()).exec();
        log.info("Spawned Docker container {} ({}) for station {} on port {} (network={})",
                container.getId(), containerName, stationId, port, dockerNetwork);
        return truncateId(container.getId());
    }

    private List<String> buildEnvironment(String stationId, String containerName, String stationName, double lat, double lon, int port) {
        return List.of(
                "SERVER_PORT=" + port,
                "STATION_ID=" + stationId,
                "STATION_NAME=" + stationName,
                "STATION_LAT=" + lat,
                "STATION_LON=" + lon,
                "STATION_URL=http://" + containerName + ":" + port,
                "SQLITE_DB_PATH=/data/" + stationId + ".db",
                "SPRING_KAFKA_BOOTSTRAP_SERVERS=kafka-broker:29092",
                "CENTRAL_SERVER_URL=" + centralUrl,
                "FLEET_API_KEY=" + fleetApiKey,
                "GEMINI_MOCK_ENABLED=" + geminiMockEnabled,
                "GEMINI_API_KEY=" + geminiApiKey
        );
    }

    private String inspectImageId() {
        try {
            InspectImageResponse img = dockerClient.inspectImageCmd(stationImage).exec();
            return img.getId();
        } catch (Exception e) {
            log.debug("Could not inspect station image '{}': {}", stationImage, e.getMessage());
            return null;
        }
    }

    private Optional<Container> findExistingContainer(String stationId) {
        String normalized = normalizeName(stationId);
        List<Container> containers = dockerClient.listContainersCmd().withShowAll(true).exec();
        return containers.stream().filter(c -> {
            Map<String, String> labels = c.getLabels();
            if (labels != null && stationId.equals(labels.get(LABEL_STATION_ID))) {
                return true;
            }
            if (c.getNames() != null) {
                return Arrays.stream(c.getNames()).anyMatch(name ->
                        name.equals("/" + normalized) || name.equals("/charging-station-" + normalized));
            }
            return false;
        }).findFirst();
    }

    private void ensureVolume(String volumeName) {
        try {
            dockerClient.createVolumeCmd().withName(volumeName).exec();
        } catch (Exception e) {
            log.debug("Volume {} ensure note: {}", volumeName, e.getMessage());
        }
    }

    private void removeContainerSafely(String containerId) {
        try {
            dockerClient.stopContainerCmd(containerId).withTimeout(5).exec();
        } catch (Exception ignored) {
            // Container may already be stopped
        }
        try {
            dockerClient.removeContainerCmd(containerId).withForce(true).exec();
        } catch (Exception e) {
            log.warn("Could not remove container {}: {}", containerId, e.getMessage());
        }
    }

    /**
     * Stops and removes all Central-managed station containers cleanly when Central Server shuts down.
     */
    @PreDestroy
    public void shutdownManagedContainers() {
        if (!cleanupOnShutdown || dockerClient == null) {
            return;
        }
        try {
            List<Container> managed = dockerClient.listContainersCmd()
                    .withShowAll(true)
                    .withLabelFilter(Map.of(LABEL_MANAGED, "true"))
                    .exec();

            if (managed.isEmpty()) {
                return;
            }

            log.info("Shutting down {} Central-managed station containers...", managed.size());
            List<CompletableFuture<Void>> futures = managed.stream()
                    .map(c -> CompletableFuture.runAsync(() -> removeContainerSafely(c.getId())))
                    .toList();
            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();
            log.info("All Central-managed station containers stopped and removed.");
        } catch (Exception e) {
            log.warn("Cleanup of managed station containers encountered an error: {}", e.getMessage());
        }
    }

    private String normalizeName(String stationId) {
        return stationId.toLowerCase().replaceAll("[^a-z0-9.-]", "-");
    }

    private String truncateId(String id) {
        return id != null && id.length() > 64 ? id.substring(0, 64) : id;
    }
}
