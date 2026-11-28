FROM eclipse-temurin:21-jre-alpine

WORKDIR /app

# Copy packaged application JAR
COPY target/scooter-simulator-*.jar app.jar

ENV SPRING_KAFKA_BOOTSTRAP_SERVERS=localhost:9092 \
    SIMULATOR_STATION_A_LAT=45.7538 \
    SIMULATOR_STATION_A_LON=21.2257 \
    SIMULATOR_STATION_B_LAT=45.7508 \
    SIMULATOR_STATION_B_LON=21.2211 \
    SIMULATOR_TICK_INTERVAL_MS=3000

ENTRYPOINT ["java", "-Djava.security.egd=file:/dev/./urandom", "-jar", "app.jar"]
