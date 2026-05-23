package com.loadbalancer.backend;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Spring Boot entry point for the dummy backend used to test the load
 * balancer. Three independent instances run on ports 8081/8082/8083,
 * each tagged with a distinct {@code backend.name} so responses indicate
 * which server served them.
 *
 * <p>Spring Boot Actuator's {@code /actuator/health} is exposed
 * automatically — that's the endpoint {@code HealthChecker} probes.
 */
@SpringBootApplication
public class BackendServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(BackendServerApplication.class, args);
    }
}
