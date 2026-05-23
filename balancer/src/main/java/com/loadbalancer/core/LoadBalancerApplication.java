package com.loadbalancer.core;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * The "main" entry point. When you run {@code mvn spring-boot:run} or
 * execute the built JAR, the JVM calls {@link #main(String[])} below,
 * which boots up the Spring Boot framework.
 *
 * <pre>
 * ┌─ WHAT IS SPRING BOOT DOING FOR US? ──────────────────────────────┐
 * │                                                                  │
 * │  Spring Boot is a Java framework that:                           │
 * │                                                                  │
 * │   1. SCANS the packages under com.loadbalancer.core for classes  │
 * │      annotated with @Component, @RestController, @Configuration  │
 * │      (and friends).                                              │
 * │                                                                  │
 * │   2. CREATES one instance of each ("beans") and stores them      │
 * │      in an "application context" — basically a Map of            │
 * │      Class → instance.                                           │
 * │                                                                  │
 * │   3. WIRES them together via constructor injection. If class X   │
 * │      has a constructor that takes a Y, Spring looks up the Y     │
 * │      bean from its context and passes it in. We never write      │
 * │      `new X(new Y())` anywhere.                                  │
 * │                                                                  │
 * │   4. Starts an embedded TOMCAT web server on port 8080 and       │
 * │      registers every @RestController method as an HTTP endpoint. │
 * │                                                                  │
 * │  This is why ProxyHandler "magically" receives a fully-built     │
 * │  ServerPool, RateLimiter, etc. — Spring constructed and          │
 * │  injected them.                                                  │
 * │                                                                  │
 * │  ANNOTATIONS ON THIS CLASS:                                      │
 * │   • @SpringBootApplication = shortcut combining @Configuration,  │
 * │     @ComponentScan, and @EnableAutoConfiguration.                │
 * │   • @EnableScheduling = lets @Scheduled methods (in              │
 * │     HealthChecker and MetricsBroadcaster) run on a background    │
 * │     thread on a timer.                                           │
 * │                                                                  │
 * └──────────────────────────────────────────────────────────────────┘
 * </pre>
 */
@SpringBootApplication
@EnableScheduling
public class LoadBalancerApplication {

    public static void main(String[] args) {
        SpringApplication.run(LoadBalancerApplication.class, args);
    }
}
