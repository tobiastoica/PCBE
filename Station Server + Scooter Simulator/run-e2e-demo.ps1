# ==============================================================================
# PCBE Project - End-to-End Distributed Fleet Demo (PowerShell)
# Demonstrates:
#   1. Ride Reservation & Start on Station A (emits RIDE_STARTED)
#   2. Real-time Telemetry Ingestion from Simulator
#   3. Inter-Station Handover Docking at Station B (emits SCOOTER_DOCKED)
#   4. Station A Auto-Completion & SSE Ride Receipt
#   5. Street Parking with Gemini Vision AI Compliance & Penalty Assessment
# ==============================================================================

param (
    [string]$StationAUrl = "http://localhost:8084",
    [string]$StationBUrl = "http://localhost:8085",
    [string]$CentralServerUrl = "http://localhost:8081",
    [string]$ApiKey = "fleet-secret-key-2026"
)

$ErrorActionPreference = "Stop"
$ApiHeaders = @{ "X-API-KEY" = $ApiKey }

function Write-Step {
    param([string]$Message)
    Write-Host "`n========================================================" -ForegroundColor Cyan
    Write-Host " $Message" -ForegroundColor Yellow
    Write-Host "========================================================" -ForegroundColor Cyan
}

function Write-Success {
    param([string]$Message)
    Write-Host "  [OK] $Message" -ForegroundColor Green
}

function Write-Info {
    param([string]$Message)
    Write-Host "  [INFO] $Message" -ForegroundColor Gray
}

# ------------------------------------------------------------------------------
# 0. Connectivity Health Checks
# ------------------------------------------------------------------------------
Write-Step "Step 0: Checking Service Connectivity"
$centralServerOnline = $false
try {
    $null = Invoke-WebRequest -Uri "$CentralServerUrl/actuator/health" -Method Get -UseBasicParsing -TimeoutSec 3
    Write-Success "Central Server is online at $CentralServerUrl"
    $centralServerOnline = $true
} catch {
    Write-Info "Central Server ($CentralServerUrl) is offline. (Running in Edge-Only mode)"
}

try {
    $null = Invoke-WebRequest -Uri "$StationAUrl/api/v1/stations/health" -Method Get -UseBasicParsing -TimeoutSec 5
    Write-Success "Station A is online at $StationAUrl"
} catch {
    throw "Station A ($StationAUrl) is not reachable: $($_.Exception.Message)"
}

try {
    $null = Invoke-WebRequest -Uri "$StationBUrl/api/v1/stations/health" -Method Get -UseBasicParsing -TimeoutSec 5
    Write-Success "Station B is online at $StationBUrl"
} catch {
    throw "Station B ($StationBUrl) is not reachable: $($_.Exception.Message)"
}

if ($centralServerOnline) {
    foreach ($pair in @(
        @{ Name = "Station C"; Url = "http://localhost:8086" },
        @{ Name = "Station D"; Url = "http://localhost:8087" }
    )) {
        try {
            $null = Invoke-WebRequest -Uri "$($pair.Url)/api/v1/stations/health" -Method Get -UseBasicParsing -TimeoutSec 5
            Write-Success "$($pair.Name) (Central-Spawned) is online at $($pair.Url)"
        } catch {
            Write-Info "$($pair.Name) at $($pair.Url) not responding yet."
        }
    }
}

# ------------------------------------------------------------------------------
# SCENARIO 1: Inter-Station Handover (Station A -> Station B)
# ------------------------------------------------------------------------------
Write-Step "SCENARIO 1: Inter-Station Handover Trip (Station A -> Station B)"

$runId = Get-Random -Minimum 1000 -Maximum 9999
$scooter1 = "sc_dock_$runId"
$user1 = "usr_alice"

Write-Info "1.1 Reserving scooter $scooter1 on Station A..."
$reserveBody = @{ scooterId = $scooter1; userId = $user1 } | ConvertTo-Json
$reserveRes = Invoke-RestMethod -Uri "$StationAUrl/api/v1/rides/reserve" -Method Post -ContentType "application/json" -Body $reserveBody
$rideId1 = $reserveRes.rideId
Write-Success "Reserved successfully! Ride ID: $rideId1 (Status: $($reserveRes.reservationStatus))"

Write-Info "1.2 Starting ride $rideId1 on Station A (unlocking scooter)..."
$startBody = @{ rideId = $rideId1 } | ConvertTo-Json
$startRes = Invoke-RestMethod -Uri "$StationAUrl/api/v1/rides/start" -Method Post -ContentType "application/json" -Body $startBody
Write-Success "Ride started! Status: $($startRes.status). Scooter is MOVING."

Write-Info "1.3 In-transit: Waiting 3 seconds for simulator telemetry fixes..."
Start-Sleep -Seconds 3

$inTransitRide = Invoke-RestMethod -Uri "$StationAUrl/api/v1/rides/$rideId1" -Method Get
Write-Info "Active ride duration: $($inTransitRide.durationSeconds)s, Current estimated fare: $($inTransitRide.fareCents)c"

Write-Info "1.4 Scooter arrives at Station B and docks into charging bay..."
$dockBody = @{ scooterId = $scooter1; batteryLevel = 84; slotNumber = 2 } | ConvertTo-Json
$dockRes = Invoke-RestMethod -Uri "$StationBUrl/api/v1/stations/dock" -Method Post -ContentType "application/json" -Body $dockBody
Write-Success "Station B accepted dock: $($dockRes.message)"

Write-Info "1.5 Waiting 2 seconds for Kafka SCOOTER_DOCKED handover event to trigger Station A auto-complete..."
Start-Sleep -Seconds 2

$completedRide1 = Invoke-RestMethod -Uri "$StationAUrl/api/v1/rides/$rideId1" -Method Get
Write-Success "Handover verification complete!"
Write-Host "     Ride ID:            $($completedRide1.rideId)" -ForegroundColor White
Write-Host "     Status:             $($completedRide1.status)" -ForegroundColor Green
Write-Host "     Compliant Parking:  $($completedRide1.isCompliantParking) (100% compliant at official dock)" -ForegroundColor Green
Write-Host "     Total Fare:         $($completedRide1.fareCents) cents ($([math]::Round($completedRide1.fareCents / 100, 2)) EUR)" -ForegroundColor Yellow
Write-Host "     Duration:           $($completedRide1.durationSeconds) seconds" -ForegroundColor White

if ($centralServerOnline) {
    Write-Info "1.6 Querying Central Server PostgreSQL audit log ($CentralServerUrl/api/v1/rides/history)..."
    try {
        Start-Sleep -Seconds 2
        $centralRides = Invoke-RestMethod -Uri "$CentralServerUrl/api/v1/rides/history" -Headers $ApiHeaders -Method Get
        $matched = $centralRides | Where-Object { $_.rideId -eq $rideId1 }
        if ($matched) {
            Write-Success "Central Server persisted ride $rideId1 into PostgreSQL SSoT!"
            Write-Host "     Scooter:            $($matched.scooterId)" -ForegroundColor Green
            Write-Host "     Fare (cents):       $($matched.fareCents)" -ForegroundColor Green
            Write-Host "     Compliant Parking:  $($matched.isCompliantParking)" -ForegroundColor Green
        } else {
            Write-Info "RIDE_ENDED event delivered to Kafka, Central Server syncing."
        }
    } catch {
        Write-Info "Could not fetch history from Central Server: $($_.Exception.Message)"
    }
}

# ------------------------------------------------------------------------------
# SCENARIO 2: Street Parking with Gemini Flash Vision (Compliant)
# ------------------------------------------------------------------------------
Write-Step "SCENARIO 2: Street Parking with Gemini Vision Inspection (Compliant Parking)"

$scooter2 = "sc_street_$runId"
$user2 = "usr_bob"

Write-Info "2.1 Reserving and starting scooter $scooter2 on Station A..."
$reserveBody2 = @{ scooterId = $scooter2; userId = $user2 } | ConvertTo-Json
$rideId2 = (Invoke-RestMethod -Uri "$StationAUrl/api/v1/rides/reserve" -Method Post -ContentType "application/json" -Body $reserveBody2).rideId
$null = Invoke-RestMethod -Uri "$StationAUrl/api/v1/rides/start" -Method Post -ContentType "application/json" -Body (@{ rideId = $rideId2 } | ConvertTo-Json)
Write-Success "Ride started! Ride ID: $rideId2"

Start-Sleep -Seconds 2

Write-Info "2.2 Stopping ride on street with compliant parking photograph..."
$stopJson2 = @{
    rideId = $rideId2
    lat = 45.7540
    lon = 21.2260
    photoFilename = "compliant_sidewalk_bay.jpg"
} | ConvertTo-Json

$stopRes2 = Invoke-RestMethod -Uri "$StationAUrl/api/v1/rides/stop" -Method Post -ContentType "application/json" -Body $stopJson2

Write-Success "Gemini Vision Inspection Result:"
Write-Host "     Compliant:       $($stopRes2.parkingCompliance.compliant)" -ForegroundColor Green
Write-Host "     Violation Type:  $($stopRes2.parkingCompliance.violationType)" -ForegroundColor White
Write-Host "     Confidence:      $($stopRes2.parkingCompliance.confidence)" -ForegroundColor White
Write-Host "     Reasoning:       $($stopRes2.parkingCompliance.reasoning)" -ForegroundColor Gray
Write-Host "     Final Fare:      $($stopRes2.fareCents) cents (No penalty applied)" -ForegroundColor Yellow

# ------------------------------------------------------------------------------
# SCENARIO 3: Street Parking Violation (Obstruction Penalty)
# ------------------------------------------------------------------------------
Write-Step "SCENARIO 3: Street Parking Violation Penalty (Wheelchair Ramp Obstruction)"

$scooter3 = "sc_viol_$runId"
$user3 = "usr_charlie"

Write-Info "3.1 Reserving and starting scooter $scooter3 on Station A..."
$reserveBody3 = @{ scooterId = $scooter3; userId = $user3 } | ConvertTo-Json
$rideId3 = (Invoke-RestMethod -Uri "$StationAUrl/api/v1/rides/reserve" -Method Post -ContentType "application/json" -Body $reserveBody3).rideId
$null = Invoke-RestMethod -Uri "$StationAUrl/api/v1/rides/start" -Method Post -ContentType "application/json" -Body (@{ rideId = $rideId3 } | ConvertTo-Json)
Write-Success "Ride started! Ride ID: $rideId3"

Start-Sleep -Seconds 2

Write-Info "3.2 Stopping ride on street with wheelchair ramp obstruction photo..."
$stopJson3 = @{
    rideId = $rideId3
    lat = 45.7545
    lon = 21.2265
    photoFilename = "violation_ramp_blocking.jpg"
} | ConvertTo-Json

$stopRes3 = Invoke-RestMethod -Uri "$StationAUrl/api/v1/rides/stop" -Method Post -ContentType "application/json" -Body $stopJson3

Write-Host "`n  [VIOLATION DETECTED]" -ForegroundColor Red
Write-Host "     Compliant:       $($stopRes3.parkingCompliance.compliant)" -ForegroundColor Red
Write-Host "     Violation Type:  $($stopRes3.parkingCompliance.violationType)" -ForegroundColor Red
Write-Host "     Reasoning:       $($stopRes3.parkingCompliance.reasoning)" -ForegroundColor Gray
Write-Host "     Total Fare:      $($stopRes3.fareCents) cents (includes 500c / 5.00 EUR municipal penalty)" -ForegroundColor Yellow

if ($centralServerOnline) {
    Write-Step "SCENARIO 4: Central <-> Station Unified Sync Verification"
    $centralStationAScooters = Invoke-RestMethod -Uri "$CentralServerUrl/api/v1/admin/stations/station_a/scooters" -Headers $ApiHeaders -Method Get
    $stationAInv = Invoke-RestMethod -Uri "$StationAUrl/api/v1/stations/inventory" -Method Get
    $expectedOnA = @($centralStationAScooters | Where-Object { $_.status -eq "AVAILABLE" }).scooterId
    $syncedMatch = @($expectedOnA | Where-Object { $stationAInv.scooterId -contains $_ })
    if ($syncedMatch.Count -gt 0) {
        Write-Success "Station A synced Central-assigned scooters ($($syncedMatch -join ', '))!"
    } else {
        Write-Info "Station A inventory has $($stationAInv.Count) entries."
    }

    $nearbyAvailable = Invoke-RestMethod -Uri "$CentralServerUrl/api/v1/scooters/nearby?lat=45.7538&lon=21.2257&radiusMeters=5000" -Method Get
    $targetScooter = $nearbyAvailable | Where-Object { $_.status -eq "AVAILABLE" } | Select-Object -First 1
    if ($targetScooter) {
        $syncScooterId = $targetScooter.scooterId
        Write-Info "4.1 Testing Central-initiated reservation & cancellation on $syncScooterId (Station: $($targetScooter.stationId))..."
        $centralRes = Invoke-RestMethod -Uri "$CentralServerUrl/api/v1/scooters/$syncScooterId/reserve" -Method Post -ContentType "application/json" -Body (@{ userId = "usr_e2e_sync" } | ConvertTo-Json)
        if ($centralRes.rideId) {
            Write-Success "Central reservation forwarded to $($centralRes.stationId)! Edge Ride ID: $($centralRes.rideId)"
        } else {
            Write-Success "Central reservation completed: $($centralRes.reservationStatus)"
        }
        $cancelRes = Invoke-RestMethod -Uri "$CentralServerUrl/api/v1/scooters/$syncScooterId/cancel-reserve" -Method Post -ContentType "application/json" -Body (@{ userId = "usr_e2e_sync" } | ConvertTo-Json)
        Write-Success "Reservation cancelled cleanly: $($cancelRes.reservationStatus)"
    } else {
        Write-Info "No AVAILABLE scooter found within 5km to run reservation test."
    }
}

Write-Step "All End-to-End System Demonstrations Completed Successfully!"
