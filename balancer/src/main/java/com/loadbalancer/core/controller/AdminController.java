package com.loadbalancer.core.controller;

import com.loadbalancer.core.algorithm.AlgorithmFactory;
import com.loadbalancer.core.circuit.CircuitBreakerManager;
import com.loadbalancer.core.config.LoadBalancerConfig;
import com.loadbalancer.core.config.ServerPool;
import com.loadbalancer.core.metrics.MetricsCollector;
import com.loadbalancer.core.model.AlgorithmType;
import com.loadbalancer.core.model.BackendServer;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

/**
 * REST API for inspecting and reconfiguring the load balancer at runtime —
 * algorithm switching, server pool management, feature toggles, and stats.
 *
 * <p>Every endpoint operates on the same singleton beans
 * ({@link AlgorithmFactory}, {@link ServerPool}, {@link LoadBalancerConfig})
 * that {@link com.loadbalancer.core.proxy.ProxyHandler} uses, so changes
 * take effect immediately — no restart, no reload.
 *
 * <p>All endpoints documented in Swagger UI at {@code /swagger-ui.html}.
 */
@RestController
@RequestMapping("/api")
@Tag(name = "Load Balancer Admin", description = "Manage load balancer configuration and view metrics")
public class AdminController {

    private static final Logger log = LoggerFactory.getLogger(AdminController.class);
    private final AlgorithmFactory algorithmFactory;
    private final ServerPool serverPool;
    private final MetricsCollector metricsCollector;
    private final CircuitBreakerManager circuitBreakerManager;
    private final LoadBalancerConfig config;

    public AdminController(AlgorithmFactory algorithmFactory, ServerPool serverPool,
                           MetricsCollector metricsCollector, CircuitBreakerManager circuitBreakerManager,
                           LoadBalancerConfig config) {
        this.algorithmFactory = algorithmFactory;
        this.serverPool = serverPool;
        this.metricsCollector = metricsCollector;
        this.circuitBreakerManager = circuitBreakerManager;
        this.config = config;
    }

    @GetMapping("/stats")
    @Operation(summary = "Get load balancer statistics", description = "Returns real-time metrics and server status")
    public ResponseEntity<Map<String, Object>> getStats() {
        Map<String, Object> stats = metricsCollector.getSnapshot();
        stats.put("algorithm", algorithmFactory.getCurrentType().name());
        stats.put("stickySessionEnabled", config.getStickySession().isEnabled());
        stats.put("rateLimitEnabled", config.getRateLimit().isEnabled());
        stats.put("circuitBreakerEnabled", config.getCircuitBreaker().isEnabled());
        return ResponseEntity.ok(stats);
    }

    @PutMapping("/algorithm/{type}")
    @Operation(summary = "Change load balancing algorithm", description = "Switch between ROUND_ROBIN, WEIGHTED_ROUND_ROBIN, LEAST_CONNECTIONS, IP_HASH, RANDOM")
    public ResponseEntity<Map<String, String>> setAlgorithm(@PathVariable AlgorithmType type) {
        algorithmFactory.setCurrentAlgorithm(type);
        log.info("\u001B[34m[CONFIG] Algorithm changed to: {}\u001B[0m", type);
        return ResponseEntity.ok(Map.of("algorithm", type.name(), "status", "updated"));
    }

    @GetMapping("/algorithm")
    @Operation(summary = "Get current algorithm")
    public ResponseEntity<Map<String, String>> getAlgorithm() {
        return ResponseEntity.ok(Map.of("algorithm", algorithmFactory.getCurrentType().name()));
    }

    @GetMapping("/algorithms")
    @Operation(summary = "List all available algorithms")
    public ResponseEntity<AlgorithmType[]> listAlgorithms() {
        return ResponseEntity.ok(AlgorithmType.values());
    }

    @PostMapping("/servers")
    @Operation(summary = "Add a new backend server")
    public ResponseEntity<Map<String, String>> addServer(@RequestBody Map<String, Object> request) {
        String name = (String) request.get("name");
        String url = (String) request.get("url");
        int weight = request.containsKey("weight") ? (int) request.get("weight") : 1;

        serverPool.addServer(name, url, weight);
        return ResponseEntity.ok(Map.of("status", "added", "server", name));
    }

    @DeleteMapping("/servers/{name}")
    @Operation(summary = "Remove a backend server")
    public ResponseEntity<Map<String, String>> removeServer(@PathVariable String name) {
        boolean removed = serverPool.removeServer(name);
        return removed
                ? ResponseEntity.ok(Map.of("status", "removed", "server", name))
                : ResponseEntity.notFound().build();
    }

    @GetMapping("/servers")
    @Operation(summary = "List all backend servers with their status")
    public ResponseEntity<Map<String, Object>> listServers() {
        var serverList = serverPool.getAllServers().stream().map(s -> {
            Map<String, Object> m = new HashMap<>();
            m.put("name", s.getName());
            m.put("url", s.getUrl());
            m.put("healthy", s.isHealthy());
            m.put("weight", s.getWeight());
            m.put("activeConnections", s.getActiveConnections());
            m.put("totalRequests", s.getTotalRequests());
            m.put("avgLatencyMs", Math.round(s.getAverageLatency() * 100.0) / 100.0);
            m.put("circuitBreakerState", circuitBreakerManager.getState(s.getName()));
            return m;
        }).toList();

        return ResponseEntity.ok(Map.of("servers", serverList, "total", serverList.size(),
                "healthy", serverPool.healthyCount()));
    }

    @PutMapping("/servers/{name}/weight/{weight}")
    @Operation(summary = "Update server weight for weighted algorithms")
    public ResponseEntity<Map<String, Object>> updateWeight(@PathVariable String name, @PathVariable int weight) {
        BackendServer server = serverPool.getServerByName(name);
        if (server == null) return ResponseEntity.notFound().build();
        server.setWeight(weight);
        return ResponseEntity.ok(Map.of("server", name, "weight", weight));
    }

    @PutMapping("/config/sticky-session/{enabled}")
    @Operation(summary = "Enable or disable sticky sessions")
    public ResponseEntity<Map<String, Object>> toggleStickySession(@PathVariable boolean enabled) {
        config.getStickySession().setEnabled(enabled);
        return ResponseEntity.ok(Map.of("stickySession", enabled));
    }

    @PostMapping("/metrics/reset")
    @Operation(summary = "Reset all metrics counters",
            description = "Zeroes out the global request/error/rate-limited/circuit-broken counters, "
                    + "clears the recent-request log, and resets each backend's per-server "
                    + "request/error/latency counters. Use this to compare algorithm behaviour "
                    + "with a clean slate after switching algorithms.")
    public ResponseEntity<Map<String, Object>> resetMetrics() {
        metricsCollector.reset();
        log.info("\u001B[34m[CONFIG] Metrics reset by admin\u001B[0m");
        return ResponseEntity.ok(Map.of("status", "reset", "timestamp", System.currentTimeMillis()));
    }
}
