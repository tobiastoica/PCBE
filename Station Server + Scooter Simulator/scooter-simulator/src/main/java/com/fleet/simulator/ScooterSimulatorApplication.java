package com.fleet.simulator;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class ScooterSimulatorApplication {

    public static void main(String[] args) {
        SpringApplication.run(ScooterSimulatorApplication.class, args);
    }
}
