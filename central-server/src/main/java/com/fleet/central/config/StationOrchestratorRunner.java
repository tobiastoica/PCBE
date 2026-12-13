package com.fleet.central.config;

import com.fleet.central.domain.ChargingStation;
import com.fleet.central.domain.StationStatus;
import com.fleet.central.repository.ChargingStationRepository;
import com.fleet.central.service.DockerStationManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Reconciles Docker containers for every active charging station stored in PostgreSQL at startup.
 */
@Component
@Order(2)
public class StationOrchestratorRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(StationOrchestratorRunner.class);

    private final ChargingStationRepository stationRepository;
    private final DockerStationManager dockerStationManager;
    private final boolean autoReconcile;

    public StationOrchestratorRunner(
            ChargingStationRepository stationRepository,
            DockerStationManager dockerStationManager,
            @Value("${fleet.docker.auto-reconcile:true}") boolean autoReconcile) {
        this.stationRepository = stationRepository;
        this.dockerStationManager = dockerStationManager;
        this.autoReconcile = autoReconcile;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!autoReconcile) {
            log.info("Station auto-reconciliation disabled (fleet.docker.auto-reconcile=false).");
            return;
        }

        List<ChargingStation> activeStations = stationRepository.findByStatus(StationStatus.ACTIVE);
        log.info("Reconciling Docker containers for {} active stations in PostgreSQL...", activeStations.size());

        for (ChargingStation station : activeStations) {
            String containerId = dockerStationManager.reconcileStation(station);
            if (containerId != null && !containerId.equals(station.getDockerContainerId())) {
                station.setDockerContainerId(containerId);
                stationRepository.save(station);
            }
        }
    }
}
