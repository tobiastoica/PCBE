FROM eclipse-temurin:21-jre-alpine

WORKDIR /app

# Install curl for health checks
RUN apk add --no-cache curl

# Copy packaged application JAR
COPY target/charging-station-service-*.jar app.jar

# Ensure directory exists for persistent SQLite WAL storage
RUN mkdir -p /data && chmod 777 /data
VOLUME /data

ENV SERVER_PORT=8084 \
    STATION_ID=station_a \
    STATION_NAME="Central Station" \
    STATION_LAT=45.7538 \
    STATION_LON=21.2257 \
    SQLITE_DB_PATH=/data/station.db \
    SPRING_KAFKA_BOOTSTRAP_SERVERS=localhost:9092 \
    CENTRAL_SERVER_URL="" \
    GEMINI_MOCK_ENABLED=true

EXPOSE 8084 8085 8086 8087 8088

HEALTHCHECK --interval=10s --timeout=5s --retries=5 --start-period=15s \
  CMD curl -s -f http://localhost:${SERVER_PORT}/api/v1/stations/health || exit 1

ENTRYPOINT ["java", "-Djava.security.egd=file:/dev/./urandom", "-jar", "app.jar"]
