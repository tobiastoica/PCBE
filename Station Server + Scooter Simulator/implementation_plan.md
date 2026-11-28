# Implementation Plan: Distributed Electric Scooter Fleet System
## Components: Charging Station Edge Server & Scooter Fleet Simulator

This document serves as the master implementation plan and living reference for the **Charging Station Edge Server** and the **Scooter Fleet Simulator**. Any architectural or functional modifications must be reflected here.

---

## 1. Development & Testing Methodology

To maintain system integrity and prevent regressions across distributed components, implementation follows a strict **Staged Test-Driven Strategy**:
1. **Incremental Stages:** Work is divided into 8 distinct, self-contained stages moving from foundational layers to end-to-end distributed integration.
2. **Dedicated Test Suite per Stage:** Each stage defines an explicit automated test suite (Unit, MockMvc Slice, Concurrency, or Embedded Kafka tests).
3. **Strict Regression Policy:** Before marking any stage complete, **all previous test suites must be re-run** to verify zero regressions.
4. **No Premature Implementation:** Modules must be implemented strictly within their assigned stage.

---

## 2. Component Project Structure

```
Station Server + Scooter Simulator/
├── charging-station-service/      # Edge Station Node (Spring Boot 3.x, Java 21)
│   ├── src/main/java/             # SQLite DB, REST Controllers, SSE Hub, Gemini Client, Kafka
│   ├── src/test/java/             # Unit, Integration, and MockMvc test suites
│   ├── Dockerfile
│   └── pom.xml
├── scooter-simulator/             # Fleet Simulator (Java 21, Virtual Threads)
│   ├── src/main/java/             # Virtual Threads Engine, 2-Corner Grid Routing, Telemetry Client
│   ├── src/test/java/             # Movement Math & Concurrency test suites
│   ├── Dockerfile
│   └── pom.xml
├── docker-compose.yml             # Orchestration for Station A, Station B, Simulator, Kafka
├── implementation_plan.md         # Master Architecture & Implementation Roadmap
├── specificatii_detaliate_proiect.md
└── pom.xml                        # Multi-module Root Parent POM
```

---

## 3. Staged Implementation Roadmap

```
+-----------------------------------------------------------------------------------------+
| STAGE 1: Project Scaffolding & Build Setup                                              |
| -> Maven POMs, Java 21 toolchains, Dockerfiles, basic Spring Boot applications         |
+-----------------------------------------------------------------------------------------+
                                           |
                                           v
+-----------------------------------------------------------------------------------------+
| STAGE 2: Station Edge - Database Layer & Local Persistence (SQLite WAL)                 |
| -> Entities: ActiveRide, RoutePoint, LocalInventory; Spring Data JPA; WAL Mode           |
+-----------------------------------------------------------------------------------------+
                                           |
                                           v
+-----------------------------------------------------------------------------------------+
| STAGE 3: Station Edge - Ride Lifecycle REST API & Local Timers                          |
| -> Reserve (1h), Cancel, Start, Pause (1h), Resume, Fare Calculation Service             |
+-----------------------------------------------------------------------------------------+
                                           |
                                           v
+-----------------------------------------------------------------------------------------+
| STAGE 4: Station Edge - Kafka Telemetry Ingestion & Real-Time SSE Hub                   |
| -> Kafka scooter-telemetry-topic Consumer, SQLite route points, SseEmitter dispatch     |
+-----------------------------------------------------------------------------------------+
                                           |
                                           v
+-----------------------------------------------------------------------------------------+
| STAGE 5: Scooter Simulator - Virtual Threads & 2-Corner Grid Routing                    |
| -> 1 Thread per Scooter, 50/50 Trip Decision, Manhattan Grid Math, Kafka Producer       |
+-----------------------------------------------------------------------------------------+
                                           |
                                           v
+-----------------------------------------------------------------------------------------+
| STAGE 6: Station Edge - Multimodal AI Parking Compliance (Gemini Vision)               |
| -> POST /rides/stop (Multipart Photo), Gemini Flash Vision Client, Mock Mode Fallback   |
+-----------------------------------------------------------------------------------------+
                                           |
                                           v
+-----------------------------------------------------------------------------------------+
| STAGE 7: Station Edge - Kafka Messaging & Inter-Station Handover Choreography           |
| -> ride-lifecycle-events, station-handover-events (Docking at Station B ends ride on A)  |
+-----------------------------------------------------------------------------------------+
                                           |
                                           v
+-----------------------------------------------------------------------------------------+
| STAGE 8: Multi-Container Orchestration & End-to-End System Verification                 |
| -> Docker Compose, Multi-node integration, Full automated regression runs               |
+-----------------------------------------------------------------------------------------+
```

---

### Stage 1: Project Scaffolding & Build Setup

#### Goal
Establish build configurations, dependency trees, and executable base skeletons for both standalone services.

#### Deliverables
* `charging-station-service/pom.xml`: Spring Boot 3.3+, Java 21, Spring Web, Spring Data JPA, SQLite JDBC, Spring Kafka, Validation, Lombok.
* `scooter-simulator/pom.xml`: Spring Boot 3.3+, Java 21, Spring Web (lightweight control API), WebClient/HttpClient, Lombok.
* Application entry points: `ChargingStationApplication.java` and `ScooterSimulatorApplication.java`.
* Baseline `application.yml` configs for both services.

#### Test Suite 1 (`Stage1ScaffoldingTest`)
* `contextLoads()`: Verifies Spring context initializes cleanly for both apps.
* `healthEndpointTest()`: Verifies HTTP 200 on Actuator/Health endpoints.
* **Exit Criteria:** Clean build via `mvn clean install` for both modules.

---

### Stage 2: Station Edge - Database Layer & Local Persistence (SQLite WAL)

#### Goal
Configure embedded SQLite database with Write-Ahead Logging (WAL) and implement JPA entity persistence for local station operations.

#### Deliverables
* SQLite DataSource configuration with `PRAGMA journal_mode=WAL;` and `busy_timeout=5000`.
* JPA Entities:
  * `ActiveRide`: `rideId` (UUID PK), `scooterId`, `userId`, `status` (`RESERVED`, `MOVING`, `PAUSED`, `COMPLETED`, `CANCELLED`), `reservedAt`, `startedAt`, `pausedAt`, `completedAt`, `fareCents`, `isCompliantParking`, `violationReason`.
  * `RoutePoint`: `id` (Auto PK), `rideId` (Indexed FK), `timestamp`, `lat`, `lon`, `speedKmh`, `batteryLevel`.
  * `LocalInventory`: `scooterId` (PK), `model`, `batteryLevel`, `status` (`DOCKED`, `RESERVED`, `IN_USE`).
* Spring Data Repositories: `ActiveRideRepository`, `RoutePointRepository`, `LocalInventoryRepository`.

#### Test Suite 2 (`Stage2DatabaseTest`)
* `testSaveAndFindActiveRide()`: Verifies ride lifecycle state persistence.
* `testConcurrentRoutePointsInsert()`: Spawns 10 concurrent threads inserting `RoutePoint` records to verify SQLite WAL mode handles concurrent writes without `SQLITE_BUSY` or table lock errors.
* `testInventoryStatusLookup()`: Verifies localized scooter assignment and query performance.
* **Regression Check:** Rerun `Stage1ScaffoldingTest`.

---

### Stage 3: Station Edge - Ride Lifecycle REST API & Local Timers

#### Goal
Implement the user-facing REST control API, fare calculation engine, and background expiration timers.

#### Deliverables
* `RideService`: Business logic for reservation, starting, pausing, resuming, and fare estimation.
* `FareCalculator`: Computes fare (base unlock fee + per-minute active rate + per-minute pause rate).
* `TimerManagerService`:
  * `@Scheduled` background worker checking for expired reservations (`> 60 minutes`). Automatically cancels and frees the scooter.
  * Sweep for pause durations exceeding 60 minutes.
* `RideController` Endpoints:
  * `POST /api/v1/rides/reserve`
  * `POST /api/v1/rides/reserve/cancel`
  * `POST /api/v1/rides/start`
  * `POST /api/v1/rides/pause`
  * `POST /api/v1/rides/resume`

#### Test Suite 3 (`Stage3RideLifecycleTest`)
* `testReserveSuccessAndConflict()`: Reserving scooter succeeds; attempting to reserve the same scooter twice returns HTTP 409 Conflict.
* `testStartRideStateTransition()`: Validates `RESERVED -> MOVING`.
* `testPauseAndResumeTimers()`: Validates state toggles and pause timestamp tracking.
* `testReservationTimeoutAutoCancel()`: Mocks clock advance; verifies reservation cancels and scooter is freed after 60 minutes.
* `testFareCalculation()`: Asserts correct cents calculation for combinations of active and paused durations.
* **Regression Check:** Rerun `Stage1ScaffoldingTest` and `Stage2DatabaseTest`.

---

### Stage 4: Station Edge - Kafka Telemetry Ingestion & Real-Time SSE Hub

#### Goal
Implement high-frequency GPS telemetry ingestion from Kafka topic `scooter-telemetry-topic` and live client streaming over Server-Sent Events (SSE).

#### Deliverables
* `ScooterTelemetryConsumer`:
  * Listens to Kafka topic `scooter-telemetry-topic` (consumer group `${station.id}-telemetry-group`).
  * Ingests `{scooterId, latitude, longitude, speedKmh, batteryLevel, status, timestamp}`.
  * If the scooter has an active ride on this station (`MOVING` or `PAUSED`), writes to SQLite `RoutePointRepository`, updates `LocalInventory`, and forwards to SSE Hub.
  * If unmanaged by this station, ignores the record.
* `SseHubService`:
  * Manages active `SseEmitter` instances mapped by `rideId`.
  * Handles client reconnects, heartbeats, and timeouts.
* `GET /api/v1/rides/{rideId}/stream`: Produces `text/event-stream`. Streams live coordinates to the user.

#### Test Suite 4 (`Stage4TelemetryAndSseTest`)
* `testKafkaTelemetryIngestionAndPersistence()`: Ingests 10 telemetry Kafka records; asserts they are saved in SQLite `route_points`.
* `testKafkaTelemetryForUnmanagedScooterIgnored()`: Asserts records for scooters not managed locally are safely ignored.
* `testSseEmitterDispatchesCoordinatesFromKafka()`: Connects a mock SSE client to `/rides/{id}/stream`; ingests Kafka telemetry; asserts client receives formatted `event: telemetry` payload.
* `testSseClientDisconnectGracefulCleanup()`: Asserts dead emitter memory is cleaned up when a client disconnects.
* **Regression Check:** Rerun Stages 1, 2, and 3 test suites.

---

### Stage 5: Scooter Simulator - Virtual Threads & 2-Corner Grid Routing

#### Goal
Implement the autonomous fleet simulator using Java 21 Virtual Threads, realistic urban grid navigation, and Kafka telemetry publishing.

#### Deliverables
* `VirtualThreadManager`: Manages one virtual thread per scooter (`Thread.ofVirtual().start(...)`).
* `GridMovementEngine`:
  * 2-Corner Manhattan routing algorithm (splits trip into 3 legs: Lat $\to$ Lon $\to$ Lat).
  * 3-second tick step displacement ($\approx 15\text{ m}$ per step).
  * Battery drainage math ($\approx 0.05\%$ per tick).
* `TripDecisionEngine`:
  * 50% coin flip on start:
    * **50% Docking Trip:** Targets Station B coordinates.
    * **50% Street Trip:** Targets random coordinate $\approx 500\text{m}$ away.
* `ScooterTelemetryProducer`: Publishes 3-second GPS telemetry JSON to Kafka topic `scooter-telemetry-topic` with key = `scooterId`.
* `SimulatorController` Endpoints:
  * `POST /api/v1/scooter/{id}/unlock`: Initiates 3s thread loop for that scooter.
  * `POST /api/v1/scooter/{id}/pause`: Freezes movement.
  * `POST /api/v1/scooter/{id}/reassign`: Updates target destination or assigned station metadata.
  * `GET /api/v1/scooter/{id}/status`: Returns current coordinates, battery, and state.

#### Test Suite 5 (`Stage5SimulatorMovementTest`)
* `testManhattanRoutingCalculation()`: Asserts that generated waypoints produce two $90^\circ$ turns and arrive accurately at target coordinates.
* `test5050TripDecisionDistribution()`: Runs 100 simulated trip initiations; verifies statistically balanced distribution between Docking and Street trips.
* `testVirtualThreadConcurrency()`: Spawns 50 virtual thread scooters running simultaneously; verifies memory footprint is $< 50\text{ MB}$ RAM.
* `testScooterPauseAndResume()`: Asserts coordinate advancement freezes when paused.
* **Regression Check:** Rerun Stages 1, 2, 3, and 4 test suites.

---

### Stage 6: Station Edge - Multimodal AI Parking Compliance (Gemini Vision) [COMPLETED]

#### Goal
Integrate Google Gemini Flash Vision API to inspect parking compliance photos on street ride termination.

#### Deliverables
* `GeminiVisionClient`:
  * Production Gemini 1.5 Flash Vision API integration via REST calls.
  * Deterministic mock mode for local offline execution (`gemini.mock-enabled: true`).
  * Enforces JSON Schema output: `{compliant: bool, violationType: str, confidence: float, reasoning: str}`.
  * Graceful degradation fallback if vision model is unreachable.
* `POST /api/v1/rides/stop`:
  * Supports `multipart/form-data` (`rideId`, `lat`, `lon`, `photoFile` / `photo`) and `application/json` (`RideStopRequest`).
  * Calls `GeminiVisionClient` to inspect parking photograph.
  * Assesses 500 cents (5.00 EUR) penalty fee on non-compliant parking (`PARKING_VIOLATION_PENALTY_CENTS = 500`).
  * Computes total distance traversed in meters from SQLite `route_points` via Haversine formula.
  * Marks ride `COMPLETED` in SQLite `active_rides`, recording `fareCents`, `completedAt`, `isCompliantParking`, and `violationReason`.
  * Updates `local_inventory` for the scooter to `DOCKED` with final coordinates.
  * Emits `RIDE_ENDED` event with route trace array to Kafka topic `ride-lifecycle-events`.
  * Broadcasts final receipt over SSE to active rider subscribers (`ride_completed`).
  * Returns `RideStopResponse`.

#### Test Suite 6 (`Stage6GeminiVisionTest`)
* `verifyCompliantParkingFlow()`: Validates compliant parking photo, asserts `isCompliantParking = true`, base/active fare calculation with no penalty, SQLite state `COMPLETED`, inventory `DOCKED`, and Haversine distance $> 50\text{ m}$.
* `verifyObstructionParkingPenaltyFlow()`: Validates wheelchair ramp obstruction photo, asserts `isCompliantParking = false`, `violationReason = "WHEELCHAIR_RAMP_BLOCKED"`, and 500 cents penalty added to fare.
* `verifyGeminiFallbackGracefulDegradation()`: Asserts inspection service gracefully handles offline/fallback scenarios without throwing exceptions.
* **Regression Check:** All 22 tests across `charging-station-service` (16 tests) and `scooter-simulator` (6 tests) pass with `BUILD SUCCESS`.

---

### Stage 7: Station Edge - Kafka Messaging & Inter-Station Handover Choreography [COMPLETED]

#### Goal
Integrate Apache Kafka for lifecycle domain events and inter-station handover choreography when a scooter docks at another station.

#### Deliverables
* `ScooterDockRequest` & `ScooterDockResponse` DTOs:
  * Encapsulates docking payload (`scooterId`, `batteryLevel`, `slotNumber`).
* `StationDockController` (`POST /api/v1/stations/dock`):
  * Adopts arriving scooter into `LocalInventory` with status `DOCKED` and station coordinates.
  * Dispatches `SCOOTER_DOCKED` event via `StationHandoverProducer`.
* `StationHandoverProducer`:
  * Publishes `SCOOTER_DOCKED` events to Kafka topic `station-handover-events`.
* `StationHandoverConsumer`:
  * Listens to `station-handover-events` with per-station consumer group `${station.id}-handover-group`.
  * Filters out self-initiated events (`dockedStationId == this.stationId`).
  * Interrogates SQLite `active_rides` for active rides (`MOVING` or `PAUSED`) tied to the scooter.
  * Triggers `rideService.completeDockedRide(...)`.
* `RideService.completeDockedRide(...)`:
  * Auto-completes ride with 100% compliance (`isCompliantParking = true`, 0 penalty).
  * Computes total route distance in meters from SQLite `route_points`.
  * Computes standard duration fare.
  * Updates SQLite `ActiveRide` to `COMPLETED`.
  * Emits `RIDE_ENDED` with `dockedStationId` to `ride-lifecycle-events`.
  * Broadcasts final receipt over SSE to rider's phone via `sseHubService.broadcastRideCompleted(...)`.
  * Updates origin station's `LocalInventory` (removes scooter since it is now docked at another station).

#### Test Suite 7 (`Stage7KafkaHandoverTest`)
* `testStationDockRegistersInventory()`: Verifies `POST /api/v1/stations/dock` registers the scooter as `DOCKED` in local inventory.
* `testInterStationDockingHandoverAutoCompletesRide()`: Verifies Station A consumes `SCOOTER_DOCKED` from Station B, auto-completes ride with 100% compliance, computes distance and standard fare, updates SQLite, and clears origin local inventory.
* `testIgnoreHandoverEventFromSameStation()`: Verifies station ignores handover events when `dockedStationId == this.stationId`.
* `testIgnoreHandoverForUnmanagedScooter()`: Verifies station safely ignores handover events for scooters it does not manage.
* **Regression Check:** All 26 tests across `charging-station-service` (20 tests) and `scooter-simulator` (6 tests) pass with `BUILD SUCCESS`.

---

### Stage 8: Multi-Container Orchestration & End-to-End System Verification [COMPLETED]

#### Goal
Package services into production Docker containers, orchestrate with Docker Compose, and verify complete system flows end-to-end.

#### Deliverables
* Production `Dockerfile`s:
  * `charging-station-service/Dockerfile`: Lightweight Eclipse Temurin 21 Alpine container with persistent SQLite volume `/data` and healthcheck.
  * `scooter-simulator/Dockerfile`: Lightweight Eclipse Temurin 21 Alpine container for virtual thread fleet generation.
* Dual Docker Compose Orchestration:
  * Standalone Edge Compose (`Station Server + Scooter Simulator/docker-compose.yml`): `kafka-broker`, `station-a` (:8084), `station-b` (:8085), and `scooter-simulator`.
  * Full Municipal Platform Compose (`docker-compose.yml` in root): Integrates `postgres-db`, `redis-cache`, `kafka-broker`, `central-server`, `admin-frontend`, `station-a`, `station-b`, and `scooter-simulator` on `fleet-net`.
* Automated End-to-End Demo Scripts:
  * `run-e2e-demo.ps1` (PowerShell) & `run-e2e-demo.sh` (Bash).
  * Exercises:
    1. Inter-station handover trip: Station A unlock $\to$ Kafka `RIDE_STARTED` $\to$ Simulator movement $\to$ Station B dock $\to$ Station A auto-complete & SSE receipt $\to$ Kafka `RIDE_ENDED` with full trace.
    2. Street parking with Gemini Vision compliance (upright, unobstructed).
    3. Street parking with Gemini Vision violation penalty (500c fee for wheelchair ramp obstruction).
* Test Assets:
  * `test-assets/parking_compliant.jpg`
  * `test-assets/parking_violation_ramp.jpg`

#### Test Suite 8 (`Stage8DockerIntegrationTest`)
* `testCompleteHandoverLifecycleE2E()`: Verifies full multi-station lifecycle with reservation, start, intermediate telemetry, Station B docking, Station A auto-completion, and local inventory cleanup.
* `testCompleteStreetParkingViolationE2E()`: Verifies street parking stop with wheelchair ramp obstruction photo flags `WHEELCHAIR_RAMP_BLOCKED` and assesses 500c penalty fee.
* **Regression Check:** All 28 tests across `charging-station-service` (22 tests) and `scooter-simulator` (6 tests) pass with `BUILD SUCCESS`.

---

## 4. Test Suite Summary & Regression Tracking

| Stage | Focus Area | Test Class / Suite | Regression Suites to Run | Status |
| :---: | :--- | :--- | :--- | :---: |
| **1** | Build & Skeletons | `Stage1ScaffoldingTest` | None | COMPLETED |
| **2** | SQLite Persistence & WAL | `Stage2DatabaseTest` | Stage 1 | COMPLETED |
| **3** | Ride Lifecycle & Timers | `Stage3RideLifecycleTest` | Stages 1, 2 | COMPLETED |
| **4** | Kafka Telemetry & SSE Streaming | `Stage4TelemetryAndSseTest` | Stages 1, 2, 3 | COMPLETED |
| **5** | Virtual Threads & Grid Movement| `Stage5SimulatorMovementTest`| Stages 1, 2, 3, 4 | COMPLETED |
| **6** | Gemini Vision AI Inspection | `Stage6GeminiVisionTest` | Stages 1, 2, 3, 4, 5 | COMPLETED |
| **7** | Kafka Handover Choreography | `Stage7KafkaHandoverTest` | Stages 1, 2, 3, 4, 5, 6 | COMPLETED |
| **8** | Docker Compose & E2E Validation| `Stage8DockerIntegrationTest` | Stages 1 through 7 | COMPLETED |

---

## 5. Maintenance & Update Rules
1. Whenever API contracts, payload schemas, or architectural flows are modified during implementation, **update this document first**.
2. Never proceed to Stage $N+1$ until Stage $N$ passes all its tests plus all prior regression suites ($1$ to $N$).
3. Maintain test isolation: tests must not rely on external networks (use `@EmbeddedKafka`, mocked Gemini API responses, and temporary SQLite databases for automated unit/integration runs).
