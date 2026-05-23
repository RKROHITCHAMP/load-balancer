package com.loadbalancer.core.health;

import com.loadbalancer.core.config.LoadBalancerConfig;
import com.loadbalancer.core.config.ServerPool;
import com.loadbalancer.core.model.BackendServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.net.HttpURLConnection;
import java.net.URI;

/**
 * Periodically pings every backend's {@code /actuator/health} endpoint
 * and flips its {@code healthy} flag based on consecutive-pass /
 * consecutive-fail counters.
 *
 * <pre>
 * ┌─ WHY THRESHOLDS — WHY NOT FLIP THE FLAG IMMEDIATELY? ────────────┐
 * │                                                                  │
 * │  Networks are flaky — a single dropped packet should NOT yank a  │
 * │  healthy server out of rotation. So we require:                  │
 * │                                                                  │
 * │    HEALTHY → UNHEALTHY:  3 consecutive failed pings              │
 * │    UNHEALTHY → HEALTHY:  2 consecutive passing pings             │
 * │                                                                  │
 * │  EXAMPLE TIMELINE (5-second probe interval):                     │
 * │                                                                  │
 * │    t=0s   ✓   status=healthy,   failures=0                       │
 * │    t=5s   ✗   status=healthy,   failures=1                       │
 * │    t=10s  ✓   status=healthy,   failures=0  ← single hiccup,     │
 * │                                               no flip.           │
 * │    t=15s  ✗   status=healthy,   failures=1                       │
 * │    t=20s  ✗   status=healthy,   failures=2                       │
 * │    t=25s  ✗   status=UNHEALTHY ← 3 in a row, flip.               │
 * │                                                                  │
 * │  This technique is called "flap suppression". Without it, even   │
 * │  one bad packet would cause servers to oscillate in and out of   │
 * │  the pool constantly.                                            │
 * │                                                                  │
 * └──────────────────────────────────────────────────────────────────┘
 *
 * @Scheduled is a Spring annotation that makes this method run on a
 *   background thread on a fixed timer (5 seconds by default). It only
 *   works because LoadBalancerApplication has @EnableScheduling.
 * </pre>
 */
@Component
public class HealthChecker {

    private static final Logger log = LoggerFactory.getLogger(HealthChecker.class);
    private final ServerPool serverPool;
    private final LoadBalancerConfig config;

    public HealthChecker(ServerPool serverPool, LoadBalancerConfig config) {
        this.serverPool = serverPool;
        this.config = config;
    }

    @Scheduled(fixedDelayString = "${loadbalancer.health-check.interval-ms:5000}")
    public void performHealthChecks() {
        if (!config.getHealthCheck().isEnabled()) return;

        for (BackendServer server : serverPool.getAllServers()) {
            boolean reachable = checkServer(server);

            if (reachable) {
                server.incrementConsecutiveSuccesses();
                // Flap-suppression: only flip back to healthy after several
                // consecutive passes. One success after an outage is not
                // enough — the backend may still be warming up.
                if (!server.isHealthy()
                        && server.getConsecutiveSuccesses() >= config.getHealthCheck().getHealthyThreshold()) {
                    server.setHealthy(true);
                    log.info("\u001B[32m[HEALTH] {} is now HEALTHY (recovered after {} consecutive successes)\u001B[0m",
                            server.getName(), server.getConsecutiveSuccesses());
                }
            } else {
                server.incrementConsecutiveFailures();
                if (server.isHealthy()
                        && server.getConsecutiveFailures() >= config.getHealthCheck().getUnhealthyThreshold()) {
                    server.setHealthy(false);
                    log.warn("\u001B[31m[HEALTH] {} is now UNHEALTHY (failed {} consecutive checks)\u001B[0m",
                            server.getName(), server.getConsecutiveFailures());
                }
            }
        }
    }

    private boolean checkServer(BackendServer server) {
        try {
            URI uri = URI.create(server.getUrl() + "/actuator/health");
            HttpURLConnection conn = (HttpURLConnection) uri.toURL().openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout((int) config.getHealthCheck().getTimeoutMs());
            conn.setReadTimeout((int) config.getHealthCheck().getTimeoutMs());
            int responseCode = conn.getResponseCode();
            conn.disconnect();
            return responseCode == 200;
        } catch (Exception e) {
            return false;
        }
    }
}
