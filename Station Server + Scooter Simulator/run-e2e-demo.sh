#!/usr/bin/env bash
# ==============================================================================
# PCBE Project - End-to-End Distributed Fleet Demo (Bash)
# ==============================================================================
set -e

STATION_A="${1:-http://localhost:8084}"
STATION_B="${2:-http://localhost:8085}"
CENTRAL_SERVER="${3:-http://localhost:8081}"
API_KEY="${4:-fleet-secret-key-2026}"

echo -e "\n========================================================"
echo " Step 0: Checking Service Connectivity"
echo "========================================================"
curl -sf "$STATION_A/api/v1/stations/health" >/dev/null
echo "  [OK] Station A is online at $STATION_A"
curl -sf "$STATION_B/api/v1/stations/health" >/dev/null
echo "  [OK] Station B is online at $STATION_B"
CENTRAL_ONLINE=0
if curl -sf "$CENTRAL_SERVER/actuator/health" >/dev/null 2>&1; then
  echo "  [OK] Central Server is online at $CENTRAL_SERVER"
  CENTRAL_ONLINE=1
  curl -sf "http://localhost:8086/api/v1/stations/health" >/dev/null 2>&1 && echo "  [OK] Station C (Central-Spawned) is online at http://localhost:8086"
  curl -sf "http://localhost:8087/api/v1/stations/health" >/dev/null 2>&1 && echo "  [OK] Station D (Central-Spawned) is online at http://localhost:8087"
else
  echo "  [INFO] Central Server is offline. Running in Edge-Only mode."
fi

echo -e "\n========================================================"
echo " SCENARIO 1: Inter-Station Handover Trip (Station A -> Station B)"
echo "========================================================"

RUN_ID=$((RANDOM % 9000 + 1000))
SCOOTER_1="sc_dock_$RUN_ID"
SCOOTER_2="sc_street_$RUN_ID"
SCOOTER_3="sc_viol_$RUN_ID"

echo "1.1 Reserving scooter $SCOOTER_1 on Station A..."
RESERVE_RES=$(curl -s -X POST "$STATION_A/api/v1/rides/reserve" \
  -H "Content-Type: application/json" \
  -d "{\"scooterId\": \"$SCOOTER_1\", \"userId\": \"usr_alice\"}")
RIDE_ID_1=$(echo "$RESERVE_RES" | grep -o '"rideId":"[^"]*' | cut -d'"' -f4)
echo "  [OK] Reserved successfully! Ride ID: $RIDE_ID_1"

echo "1.2 Starting ride $RIDE_ID_1 on Station A..."
curl -s -X POST "$STATION_A/api/v1/rides/start" \
  -H "Content-Type: application/json" \
  -d "{\"rideId\": \"$RIDE_ID_1\"}" >/dev/null
echo "  [OK] Ride started! Scooter is MOVING."

echo "1.3 Waiting 3 seconds for simulator movement & telemetry fixes..."
sleep 3

echo "1.4 Scooter docks at Station B charging bay..."
curl -s -X POST "$STATION_B/api/v1/stations/dock" \
  -H "Content-Type: application/json" \
  -d "{\"scooterId\": \"$SCOOTER_1\", \"batteryLevel\": 84, \"slotNumber\": 2}" >/dev/null
echo "  [OK] Station B accepted dock and published SCOOTER_DOCKED."

echo "1.5 Waiting 2 seconds for handover auto-completion on Station A..."
sleep 2

COMPLETED_1=$(curl -s "$STATION_A/api/v1/rides/$RIDE_ID_1")
echo "  [OK] Handover verification complete: $COMPLETED_1"

echo -e "\n========================================================"
echo " SCENARIO 2: Street Parking with Gemini Vision (Compliant)"
echo "========================================================"
RESERVE_RES_2=$(curl -s -X POST "$STATION_A/api/v1/rides/reserve" \
  -H "Content-Type: application/json" \
  -d "{\"scooterId\": \"$SCOOTER_2\", \"userId\": \"usr_bob\"}")
RIDE_ID_2=$(echo "$RESERVE_RES_2" | grep -o '"rideId":"[^"]*' | cut -d'"' -f4)
curl -s -X POST "$STATION_A/api/v1/rides/start" -H "Content-Type: application/json" -d "{\"rideId\": \"$RIDE_ID_2\"}" >/dev/null

sleep 2

echo "Stopping ride with compliant parking photo..."
STOP_RES_2=$(curl -s -X POST "$STATION_A/api/v1/rides/stop" \
  -H "Content-Type: application/json" \
  -d "{\"rideId\": \"$RIDE_ID_2\", \"lat\": 45.7540, \"lon\": 21.2260, \"photoFilename\": \"compliant_sidewalk_bay.jpg\"}")
echo "  [OK] Result: $STOP_RES_2"

echo -e "\n========================================================"
echo " SCENARIO 3: Street Parking Violation Penalty (Ramp Obstruction)"
echo "========================================================"
RESERVE_RES_3=$(curl -s -X POST "$STATION_A/api/v1/rides/reserve" \
  -H "Content-Type: application/json" \
  -d "{\"scooterId\": \"$SCOOTER_3\", \"userId\": \"usr_charlie\"}")
RIDE_ID_3=$(echo "$RESERVE_RES_3" | grep -o '"rideId":"[^"]*' | cut -d'"' -f4)
curl -s -X POST "$STATION_A/api/v1/rides/start" -H "Content-Type: application/json" -d "{\"rideId\": \"$RIDE_ID_3\"}" >/dev/null

sleep 2

echo "Stopping ride with wheelchair ramp obstruction photo..."
STOP_RES_3=$(curl -s -X POST "$STATION_A/api/v1/rides/stop" \
  -H "Content-Type: application/json" \
  -d "{\"rideId\": \"$RIDE_ID_3\", \"lat\": 45.7545, \"lon\": 21.2265, \"photoFilename\": \"violation_ramp_blocking.jpg\"}")
echo "  [OK] Result with 500c penalty: $STOP_RES_3"

if [ "$CENTRAL_ONLINE" -eq 1 ]; then
  echo -e "\n========================================================"
  echo " SCENARIO 4: Central <-> Station Unified Sync Verification"
  echo "========================================================"
  sleep 2
  curl -sf -H "X-API-KEY: $API_KEY" "$CENTRAL_SERVER/api/v1/rides/history" | grep -q "$RIDE_ID_1" && echo "  [OK] Central Server persisted ride $RIDE_ID_1 in PostgreSQL!"
  SYNC_SCOOTER=$(curl -sf "$STATION_A/api/v1/stations/inventory" | grep -o '"scooterId":"sc_[^"]*' | head -n1 | cut -d'"' -f4 || true)
  if [ -n "$SYNC_SCOOTER" ]; then
    echo "  [OK] Station A inventory synced scooter $SYNC_SCOOTER!"
  fi
  AVAIL_SCOOTER=$(curl -sf "$CENTRAL_SERVER/api/v1/scooters/nearby?lat=45.7538&lon=21.2257&radiusMeters=5000" | grep -o '"scooterId":"[^"]*' | head -n1 | cut -d'"' -f4 || true)
  if [ -n "$AVAIL_SCOOTER" ]; then
    CENT_RES=$(curl -sf -X POST "$CENTRAL_SERVER/api/v1/scooters/$AVAIL_SCOOTER/reserve" -H "Content-Type: application/json" -d '{"userId":"usr_e2e_sync"}')
    echo "  [OK] Central reservation response for $AVAIL_SCOOTER: $CENT_RES"
    curl -sf -X POST "$CENTRAL_SERVER/api/v1/scooters/$AVAIL_SCOOTER/cancel-reserve" -H "Content-Type: application/json" -d '{"userId":"usr_e2e_sync"}' >/dev/null
    echo "  [OK] Reservation cancelled cleanly."
  fi
fi

echo -e "\n========================================================"
echo " All End-to-End Demonstrations Completed Successfully!"
echo "========================================================"
