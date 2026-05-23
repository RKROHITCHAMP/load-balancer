package com.loadbalancer.backend.controller;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Minimal endpoints the dummy backend exposes so the load balancer has
 * something to forward to. Each response embeds {@code server} and
 * {@code port} so callers can tell which backend handled it — exactly
 * what makes algorithm distribution visible in {@code curl} output.
 *
 * <p>{@code simulateProcessing()} sleeps 10–100 ms to imitate real work,
 * which is also what makes the Least-Connections algorithm visibly
 * different from Round-Robin under varied load.
 */
@RestController
public class BackendController {

    private static final Logger log = LoggerFactory.getLogger(BackendController.class);

    @Value("${server.port:8081}")
    private int port;

    @Value("${backend.name:server-unknown}")
    private String serverName;

    @GetMapping("/")
    public ResponseEntity<Map<String, Object>> root() {
        simulateProcessing();
        return ResponseEntity.ok(Map.of(
                "server", serverName,
                "port", port,
                "message", "Hello from " + serverName,
                "timestamp", Instant.now().toString()
        ));
    }

    @GetMapping("/api/data")
    public ResponseEntity<Map<String, Object>> getData() {
        simulateProcessing();
        return ResponseEntity.ok(Map.of(
                "server", serverName,
                "port", port,
                "data", "Sample response from " + serverName,
                "processingTimeMs", ThreadLocalRandom.current().nextInt(5, 50),
                "timestamp", Instant.now().toString()
        ));
    }

    @PostMapping("/api/process")
    public ResponseEntity<Map<String, Object>> processRequest(@RequestBody(required = false) String body) {
        simulateProcessing();
        return ResponseEntity.ok(Map.of(
                "server", serverName,
                "port", port,
                "processed", true,
                "inputLength", body != null ? body.length() : 0,
                "timestamp", Instant.now().toString()
        ));
    }

    @GetMapping("/proxy/")
    public ResponseEntity<Map<String, Object>> proxyRoot() {
        return root();
    }

    @GetMapping("/proxy/api/data")
    public ResponseEntity<Map<String, Object>> proxyData() {
        return getData();
    }

    @PostMapping("/proxy/api/process")
    public ResponseEntity<Map<String, Object>> proxyProcess(@RequestBody(required = false) String body) {
        return processRequest(body);
    }

    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        return ResponseEntity.ok(Map.of("status", "UP", "server", serverName));
    }

    private void simulateProcessing() {
        try {
            int delay = ThreadLocalRandom.current().nextInt(10, 100);
            Thread.sleep(delay);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
