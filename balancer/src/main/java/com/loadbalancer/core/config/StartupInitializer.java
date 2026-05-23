package com.loadbalancer.core.config;

import com.loadbalancer.core.algorithm.AlgorithmFactory;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Prints the startup banner and applies the YAML-configured algorithm
 * to {@link AlgorithmFactory}.
 *
 * <p>The factory's constructor defaults to {@code ROUND_ROBIN}; this
 * {@code @PostConstruct} hook overwrites that with whatever
 * {@code loadbalancer.algorithm} says, so YAML config always wins.
 */
@Component
public class StartupInitializer {

    private static final Logger log = LoggerFactory.getLogger(StartupInitializer.class);
    private final LoadBalancerConfig config;
    private final AlgorithmFactory algorithmFactory;
    private final ServerPool serverPool;

    public StartupInitializer(LoadBalancerConfig config, AlgorithmFactory algorithmFactory, ServerPool serverPool) {
        this.config = config;
        this.algorithmFactory = algorithmFactory;
        this.serverPool = serverPool;
    }

    @PostConstruct
    public void init() {
        algorithmFactory.setCurrentAlgorithm(config.getAlgorithm());

        log.info("");
        log.info("╔══════════════════════════════════════════════════╗");
        log.info("║           LOAD BALANCER STARTED                  ║");
        log.info("╠══════════════════════════════════════════════════╣");
        log.info("║  Algorithm   : {}", pad(config.getAlgorithm().name()));
        log.info("║  Servers     : {}", pad(serverPool.size() + " registered"));
        log.info("║  Health Check: {}", pad(config.getHealthCheck().isEnabled() ? "ON (every " + config.getHealthCheck().getIntervalMs() + "ms)" : "OFF"));
        log.info("║  Rate Limit  : {}", pad(config.getRateLimit().isEnabled() ? "ON (" + config.getRateLimit().getRequestsPerSecond() + " req/s)" : "OFF"));
        log.info("║  Circuit Bkr : {}", pad(config.getCircuitBreaker().isEnabled() ? "ON (threshold " + config.getCircuitBreaker().getFailureRateThreshold() + "%)" : "OFF"));
        log.info("║  Sticky Sess : {}", pad(config.getStickySession().isEnabled() ? "ON (cookie: " + config.getStickySession().getCookieName() + ")" : "OFF"));
        log.info("╠══════════════════════════════════════════════════╣");
        log.info("║  Dashboard   : http://localhost:8080             ║");
        log.info("║  Swagger UI  : http://localhost:8080/swagger-ui  ║");
        log.info("║  API Stats   : http://localhost:8080/api/stats   ║");
        log.info("╚══════════════════════════════════════════════════╝");
        log.info("");
    }

    private String pad(String text) {
        return String.format("%-35s║", text);
    }
}
