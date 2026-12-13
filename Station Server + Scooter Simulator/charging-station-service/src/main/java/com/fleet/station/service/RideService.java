package com.fleet.station.service;

import com.fleet.station.client.GeminiVisionClient;
import com.fleet.station.client.dto.ParkingComplianceResult;
import com.fleet.station.domain.ActiveRide;
import com.fleet.station.domain.InventoryStatus;
import com.fleet.station.domain.LocalInventory;
import com.fleet.station.domain.RideStatus;
import com.fleet.station.domain.RoutePoint;
import com.fleet.station.dto.ParkingComplianceDto;
import com.fleet.station.dto.ReservationResponse;
import com.fleet.station.dto.ReserveRideRequest;
import com.fleet.station.dto.RideResponse;
import com.fleet.station.dto.RideStopResponse;
import com.fleet.station.exception.BadRequestException;
import com.fleet.station.exception.ConflictException;
import com.fleet.station.exception.ResourceNotFoundException;
import com.fleet.station.kafka.RideLifecycleProducer;
import com.fleet.station.repository.ActiveRideRepository;
import com.fleet.station.repository.LocalInventoryRepository;
import com.fleet.station.repository.RoutePointRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class RideService {

    private static final Logger log = LoggerFactory.getLogger(RideService.class);

    private final ActiveRideRepository activeRideRepository;
    private final LocalInventoryRepository localInventoryRepository;
    private final FareCalculatorService fareCalculatorService;
    private final RoutePointRepository routePointRepository;
    private final GeminiVisionClient geminiVisionClient;
    private final RideLifecycleProducer rideLifecycleProducer;
    private final SseHubService sseHubService;

    @Value("${station.id:station_a}")
    private String stationId;

    @Value("${station.url:http://localhost:8084}")
    private String stationUrl;

    @Value("${station.lat:45.7538}")
    private double stationLat;

    @Value("${station.lon:21.2257}")
    private double stationLon;

    public RideService(ActiveRideRepository activeRideRepository,
                       LocalInventoryRepository localInventoryRepository,
                       FareCalculatorService fareCalculatorService,
                       RoutePointRepository routePointRepository,
                       GeminiVisionClient geminiVisionClient,
                       RideLifecycleProducer rideLifecycleProducer,
                       SseHubService sseHubService) {
        this.activeRideRepository = activeRideRepository;
        this.localInventoryRepository = localInventoryRepository;
        this.fareCalculatorService = fareCalculatorService;
        this.routePointRepository = routePointRepository;
        this.geminiVisionClient = geminiVisionClient;
        this.rideLifecycleProducer = rideLifecycleProducer;
        this.sseHubService = sseHubService;
    }

    @Transactional
    public ReservationResponse reserveScooter(ReserveRideRequest request) {
        String scooterId = request.getScooterId();
        String userId = (request.getUserId() != null && !request.getUserId().isBlank())
                ? request.getUserId() : "usr_demo";

        // 1. Conflict Check: verify scooter is not already in an active session
        Optional<ActiveRide> existingActive = activeRideRepository.findByScooterIdAndStatusIn(
                scooterId, Set.of(RideStatus.RESERVED, RideStatus.MOVING, RideStatus.PAUSED));

        if (existingActive.isPresent()) {
            throw new ConflictException("Scooter " + scooterId + " is already reserved or in use.");
        }

        // 2. Create ActiveRide entity
        String rideId = "rd_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        Instant now = Instant.now();

        ActiveRide ride = ActiveRide.builder()
                .rideId(rideId)
                .scooterId(scooterId)
                .userId(userId)
                .status(RideStatus.RESERVED)
                .reservedAt(now)
                .totalPauseSeconds(0L)
                .fareCents(0)
                .build();

        activeRideRepository.save(ride);

        // 3. Update local inventory if scooter is docked
        Integer batteryLevel = 90;
        Optional<LocalInventory> invOpt = localInventoryRepository.findById(scooterId);
        if (invOpt.isPresent()) {
            LocalInventory inventory = invOpt.get();
            batteryLevel = inventory.getBatteryLevel();
            inventory.setStatus(InventoryStatus.RESERVED);
            inventory.setLastUpdated(now);
            localInventoryRepository.save(inventory);
        }

        rideLifecycleProducer.emitRideReserved(ride, stationId, batteryLevel);
        log.info("Scooter {} successfully reserved for user {} under ride {}", scooterId, userId, rideId);

        return ReservationResponse.builder()
                .rideId(rideId)
                .scooterId(scooterId)
                .reservationStatus("LOCKED_FOR_USER")
                .reservedForUserId(userId)
                .stationId(stationId)
                .stationUrl(stationUrl)
                .expiresInSeconds(3600)
                .message("Scooter " + scooterId + " reserved successfully. Expires in 60 minutes.")
                .build();
    }

    @Transactional
    public ReservationResponse cancelReservation(ReserveRideRequest request) {
        String scooterId = request.getScooterId();

        Optional<ActiveRide> rideOpt = activeRideRepository.findByScooterIdAndStatusIn(
                scooterId, Set.of(RideStatus.RESERVED));

        if (rideOpt.isEmpty()) {
            throw new BadRequestException("No active reservation found to cancel for scooter " + scooterId);
        }

        ActiveRide ride = rideOpt.get();
        ride.setStatus(RideStatus.CANCELLED);
        ride.setCompletedAt(Instant.now());
        activeRideRepository.save(ride);

        // Free local inventory
        localInventoryRepository.findById(scooterId).ifPresent(inv -> {
            inv.setStatus(InventoryStatus.DOCKED);
            inv.setLastUpdated(Instant.now());
            localInventoryRepository.save(inv);
        });

        rideLifecycleProducer.emitRideCancelled(ride, stationId);

        log.info("Reservation for scooter {} cancelled. Ride {} marked CANCELLED.", scooterId, ride.getRideId());

        return ReservationResponse.builder()
                .rideId(ride.getRideId())
                .scooterId(scooterId)
                .reservationStatus("CANCELLED_AND_UNLOCKED")
                .stationId(stationId)
                .stationUrl(stationUrl)
                .expiresInSeconds(0)
                .message("Reservation for scooter " + scooterId + " has been cancelled.")
                .build();
    }

    @Transactional
    public RideResponse startRide(String rideId) {
        ActiveRide ride = activeRideRepository.findById(rideId)
                .orElseThrow(() -> new ResourceNotFoundException("Ride not found: " + rideId));

        if (ride.getStatus() != RideStatus.RESERVED) {
            throw new BadRequestException("Cannot start ride in status: " + ride.getStatus() + ". Ride must be RESERVED.");
        }

        Instant now = Instant.now();
        ride.setStatus(RideStatus.MOVING);
        ride.setStartedAt(now);
        activeRideRepository.save(ride);

        Double startLat = stationLat;
        Double startLon = stationLon;
        Integer batteryLevel = 95;

        // Mark local inventory as IN_USE
        Optional<LocalInventory> invOpt = localInventoryRepository.findById(ride.getScooterId());
        if (invOpt.isPresent()) {
            LocalInventory inv = invOpt.get();
            inv.setStatus(InventoryStatus.IN_USE);
            inv.setLastUpdated(now);
            if (inv.getCurrentLat() != null) startLat = inv.getCurrentLat();
            if (inv.getCurrentLon() != null) startLon = inv.getCurrentLon();
            if (inv.getBatteryLevel() != null) batteryLevel = inv.getBatteryLevel();
            localInventoryRepository.save(inv);
        }

        rideLifecycleProducer.emitRideStarted(ride, startLat, startLon, stationId, batteryLevel);

        log.info("Ride {} started successfully. Scooter {} marked MOVING at ({}, {}).",
                rideId, ride.getScooterId(), startLat, startLon);
        return mapToResponse(ride, "Ride started successfully. Scooter unlocked.");
    }

    @Transactional
    public RideResponse pauseRide(String rideId) {
        ActiveRide ride = activeRideRepository.findById(rideId)
                .orElseThrow(() -> new ResourceNotFoundException("Ride not found: " + rideId));

        if (ride.getStatus() != RideStatus.MOVING) {
            throw new BadRequestException("Cannot pause ride in status: " + ride.getStatus() + ". Ride must be MOVING.");
        }

        Instant now = Instant.now();
        ride.setStatus(RideStatus.PAUSED);
        ride.setPausedAt(now);
        activeRideRepository.save(ride);

        rideLifecycleProducer.emitRidePaused(ride);

        log.info("Ride {} paused. 60-minute pause timer initiated.", rideId);
        return mapToResponse(ride, "Ride paused. Scooter locked. 60-minute pause timer active.");
    }

    @Transactional
    public RideResponse resumeRide(String rideId) {
        ActiveRide ride = activeRideRepository.findById(rideId)
                .orElseThrow(() -> new ResourceNotFoundException("Ride not found: " + rideId));

        if (ride.getStatus() != RideStatus.PAUSED) {
            throw new BadRequestException("Cannot resume ride in status: " + ride.getStatus() + ". Ride must be PAUSED.");
        }

        Instant now = Instant.now();
        long pausedSeconds = Duration.between(ride.getPausedAt(), now).toSeconds();
        long currentTotalPause = ride.getTotalPauseSeconds() != null ? ride.getTotalPauseSeconds() : 0L;
        ride.setTotalPauseSeconds(currentTotalPause + pausedSeconds);
        ride.setPausedAt(null);
        ride.setStatus(RideStatus.MOVING);
        activeRideRepository.save(ride);

        rideLifecycleProducer.emitRideResumed(ride);

        log.info("Ride {} resumed after {}s in pause. Total pause time: {}s.", rideId, pausedSeconds, ride.getTotalPauseSeconds());
        return mapToResponse(ride, "Ride resumed successfully.");
    }

    @Transactional
    public RideStopResponse stopRide(String rideId, Double endLat, Double endLon, byte[] photoBytes, String contentType, String filename) {
        ActiveRide ride = activeRideRepository.findById(rideId)
                .orElseThrow(() -> new ResourceNotFoundException("Ride not found: " + rideId));

        if (ride.getStatus() != RideStatus.MOVING && ride.getStatus() != RideStatus.PAUSED) {
            throw new BadRequestException("Cannot stop ride in status: " + ride.getStatus() + ". Ride must be MOVING or PAUSED.");
        }

        Instant now = Instant.now();

        // 1. If currently PAUSED, finalize the pause duration
        if (ride.getStatus() == RideStatus.PAUSED && ride.getPausedAt() != null) {
            long pauseDuration = Duration.between(ride.getPausedAt(), now).toSeconds();
            long totalPause = (ride.getTotalPauseSeconds() != null ? ride.getTotalPauseSeconds() : 0L) + pauseDuration;
            ride.setTotalPauseSeconds(totalPause);
            ride.setPausedAt(null);
        }

        // 2. Perform Gemini Flash Vision inspection on parking photo
        ParkingComplianceResult visionResult = geminiVisionClient.inspectParking(photoBytes, contentType, filename);
        boolean isCompliant = visionResult.isCompliant();
        String violationType = visionResult.getViolationType();

        ride.setIsCompliantParking(isCompliant);
        ride.setViolationReason(isCompliant ? null : violationType);

        // 3. Compute duration & active duration
        long totalDurationSeconds = Duration.between(
                ride.getStartedAt() != null ? ride.getStartedAt() : ride.getReservedAt(),
                now
        ).toSeconds();
        long totalPauseSeconds = ride.getTotalPauseSeconds() != null ? ride.getTotalPauseSeconds() : 0L;
        long activeSeconds = Math.max(0, totalDurationSeconds - totalPauseSeconds);

        // 4. Retrieve route points from SQLite and calculate distance
        List<RoutePoint> routePoints = routePointRepository.findByRideIdOrderByTimestampAsc(rideId);
        long distanceMeters = calculateTotalDistanceMeters(routePoints);

        if ((endLat == null || endLon == null) && !routePoints.isEmpty()) {
            RoutePoint lastPoint = routePoints.get(routePoints.size() - 1);
            if (endLat == null) endLat = lastPoint.getLat();
            if (endLon == null) endLon = lastPoint.getLon();
        }
        if (endLat == null) endLat = stationLat;
        if (endLon == null) endLon = stationLon;

        // 5. Calculate total fare with parking violation penalty if applicable
        int finalFare = fareCalculatorService.calculateFare(activeSeconds, totalPauseSeconds, isCompliant);

        // 6. Update ActiveRide
        ride.setStatus(RideStatus.COMPLETED);
        ride.setCompletedAt(now);
        ride.setFareCents(finalFare);
        activeRideRepository.save(ride);

        // 7. Update LocalInventory for scooter: set status to DOCKED
        int finalBattery = resolveBatteryLevel(ride.getScooterId(), routePoints);
        Double finalEndLat = endLat;
        Double finalEndLon = endLon;
        localInventoryRepository.findById(ride.getScooterId()).ifPresent(inv -> {
            inv.setStatus(InventoryStatus.DOCKED);
            inv.setBatteryLevel(finalBattery);
            inv.setCurrentLat(finalEndLat);
            inv.setCurrentLon(finalEndLon);
            inv.setLastUpdated(now);
            localInventoryRepository.save(inv);
        });

        // 8. Build RideStopResponse
        RideStopResponse response = RideStopResponse.builder()
                .rideId(ride.getRideId())
                .status(RideStatus.COMPLETED)
                .durationSeconds(totalDurationSeconds)
                .distanceMeters(distanceMeters)
                .fareCents(finalFare)
                .parkingCompliance(ParkingComplianceDto.builder()
                        .compliant(isCompliant)
                        .violationType(violationType)
                        .confidence(visionResult.getConfidence())
                        .reasoning(visionResult.getReasoning())
                        .build())
                .build();

        // 9. Emit Kafka RIDE_ENDED
        rideLifecycleProducer.emitRideEnded(ride, endLat, endLon, distanceMeters, routePoints, null, finalBattery);

        // 10. Broadcast receipt to SSE client
        sseHubService.broadcastRideCompleted(rideId, response);

        log.info("Ride {} stopped successfully. Compliant: {}, Fare: {}c, Distance: {}m",
                rideId, isCompliant, finalFare, distanceMeters);

        return response;
    }

    @Transactional
    public RideStopResponse completeDockedRide(String rideId, String dockedStationId, Double endLat, Double endLon) {
        ActiveRide ride = activeRideRepository.findById(rideId)
                .orElseThrow(() -> new ResourceNotFoundException("Ride not found: " + rideId));

        if (ride.getStatus() != RideStatus.MOVING && ride.getStatus() != RideStatus.PAUSED) {
            log.warn("Ride {} is in status {}, cannot complete docked ride.", rideId, ride.getStatus());
            return null;
        }

        Instant now = Instant.now();

        // 1. If currently PAUSED, finalize the pause duration
        if (ride.getStatus() == RideStatus.PAUSED && ride.getPausedAt() != null) {
            long pauseDuration = Duration.between(ride.getPausedAt(), now).toSeconds();
            long totalPause = (ride.getTotalPauseSeconds() != null ? ride.getTotalPauseSeconds() : 0L) + pauseDuration;
            ride.setTotalPauseSeconds(totalPause);
            ride.setPausedAt(null);
        }

        // 2. Official dock = 100% compliant, 0 photos required!
        ride.setIsCompliantParking(true);
        ride.setViolationReason(null);

        // 3. Compute duration & active duration
        long totalDurationSeconds = Duration.between(
                ride.getStartedAt() != null ? ride.getStartedAt() : ride.getReservedAt(),
                now
        ).toSeconds();
        long totalPauseSeconds = ride.getTotalPauseSeconds() != null ? ride.getTotalPauseSeconds() : 0L;
        long activeSeconds = Math.max(0, totalDurationSeconds - totalPauseSeconds);

        // 4. Retrieve route points from SQLite and calculate distance
        List<RoutePoint> routePoints = routePointRepository.findByRideIdOrderByTimestampAsc(rideId);
        long distanceMeters = calculateTotalDistanceMeters(routePoints);

        if ((endLat == null || endLon == null) && !routePoints.isEmpty()) {
            RoutePoint lastPoint = routePoints.get(routePoints.size() - 1);
            if (endLat == null) endLat = lastPoint.getLat();
            if (endLon == null) endLon = lastPoint.getLon();
        }
        if (endLat == null) endLat = stationLat;
        if (endLon == null) endLon = stationLon;

        // 5. Calculate total fare (standard compliant rate, 0 penalty)
        int finalFare = fareCalculatorService.calculateFare(activeSeconds, totalPauseSeconds, true);

        // 6. Update ActiveRide
        ride.setStatus(RideStatus.COMPLETED);
        ride.setCompletedAt(now);
        ride.setFareCents(finalFare);
        activeRideRepository.save(ride);

        // 7. Update LocalInventory on this source station
        int finalBattery = resolveBatteryLevel(ride.getScooterId(), routePoints);
        Double finalEndLat = endLat;
        Double finalEndLon = endLon;
        if (dockedStationId != null && !dockedStationId.equalsIgnoreCase(stationId)) {
            // Scooter has docked at another station; remove from this station's local inventory
            localInventoryRepository.deleteById(ride.getScooterId());
        } else {
            localInventoryRepository.findById(ride.getScooterId()).ifPresent(inv -> {
                inv.setStatus(InventoryStatus.DOCKED);
                inv.setBatteryLevel(finalBattery);
                inv.setCurrentLat(finalEndLat);
                inv.setCurrentLon(finalEndLon);
                inv.setLastUpdated(now);
                localInventoryRepository.save(inv);
            });
        }

        // 8. Build RideStopResponse
        RideStopResponse response = RideStopResponse.builder()
                .rideId(ride.getRideId())
                .status(RideStatus.COMPLETED)
                .durationSeconds(totalDurationSeconds)
                .distanceMeters(distanceMeters)
                .fareCents(finalFare)
                .parkingCompliance(ParkingComplianceDto.builder()
                        .compliant(true)
                        .violationType("NONE")
                        .confidence(1.0)
                        .reasoning("Scooter docked at charging station " + dockedStationId)
                        .build())
                .build();

        // 9. Emit Kafka RIDE_ENDED with dockedStationId
        rideLifecycleProducer.emitRideEnded(ride, endLat, endLon, distanceMeters, routePoints, dockedStationId, finalBattery);

        // 10. Broadcast receipt to SSE client
        sseHubService.broadcastRideCompleted(rideId, response);

        log.info("Ride {} auto-completed via docking handover to station {}. Compliant: true, Fare: {}c, Distance: {}m",
                rideId, dockedStationId, finalFare, distanceMeters);

        return response;
    }

    public RideResponse getRide(String rideId) {
        ActiveRide ride = activeRideRepository.findById(rideId)
                .orElseThrow(() -> new ResourceNotFoundException("Ride not found: " + rideId));
        return mapToResponse(ride, null);
    }

    public RideResponse mapToResponse(ActiveRide ride, String message) {
        Long durationSeconds = null;
        if (ride.getStartedAt() != null) {
            Instant end = ride.getCompletedAt() != null ? ride.getCompletedAt() : Instant.now();
            durationSeconds = Duration.between(ride.getStartedAt(), end).toSeconds();
        }

        Integer estimatedFare = ride.getFareCents();
        if (estimatedFare == null || estimatedFare == 0) {
            if (ride.getStartedAt() != null) {
                long totalPause = ride.getTotalPauseSeconds() != null ? ride.getTotalPauseSeconds() : 0L;
                if (ride.getPausedAt() != null) {
                    totalPause += Duration.between(ride.getPausedAt(), Instant.now()).toSeconds();
                }
                long totalDuration = durationSeconds != null ? durationSeconds : 0L;
                long activeSeconds = Math.max(0, totalDuration - totalPause);
                estimatedFare = fareCalculatorService.calculateFare(activeSeconds, totalPause);
            } else {
                estimatedFare = 0;
            }
        }

        return RideResponse.builder()
                .rideId(ride.getRideId())
                .scooterId(ride.getScooterId())
                .userId(ride.getUserId())
                .status(ride.getStatus())
                .reservedAt(ride.getReservedAt())
                .startedAt(ride.getStartedAt())
                .pausedAt(ride.getPausedAt())
                .completedAt(ride.getCompletedAt())
                .totalPauseSeconds(ride.getTotalPauseSeconds())
                .fareCents(estimatedFare)
                .isCompliantParking(ride.getIsCompliantParking())
                .violationReason(ride.getViolationReason())
                .durationSeconds(durationSeconds)
                .message(message)
                .build();
    }

    private int resolveBatteryLevel(String scooterId, List<RoutePoint> routePoints) {
        if (routePoints != null && !routePoints.isEmpty()) {
            Integer lastBattery = routePoints.get(routePoints.size() - 1).getBatteryLevel();
            if (lastBattery != null) {
                return lastBattery;
            }
        }
        return localInventoryRepository.findById(scooterId)
                .map(LocalInventory::getBatteryLevel)
                .orElse(85);
    }

    private long calculateTotalDistanceMeters(List<RoutePoint> points) {
        if (points == null || points.size() < 2) {
            return 0L;
        }
        double total = 0.0;
        for (int i = 0; i < points.size() - 1; i++) {
            RoutePoint p1 = points.get(i);
            RoutePoint p2 = points.get(i + 1);
            total += haversineDistanceMeters(p1.getLat(), p1.getLon(), p2.getLat(), p2.getLon());
        }
        return Math.round(total);
    }

    private double haversineDistanceMeters(double lat1, double lon1, double lat2, double lon2) {
        final double R = 6371000.0; // Earth radius in meters
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return R * c;
    }
}
