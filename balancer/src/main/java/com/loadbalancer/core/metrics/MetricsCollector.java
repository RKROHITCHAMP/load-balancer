package com.loadbalancer.core.metrics;

import com.loadbalancer.core.config.ServerPool;
import com.loadbalancer.core.model.BackendServer;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.LinkedList;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Aggregates two flavours of metrics consumed by {@code /api/stats} and
 * by the WebSocket broadcaster:
 *
 * <ul>
 *   <li><b>Global counters</b> — {@code totalRequests}, {@code totalErrors},
 *       {@code totalRateLimited}, {@code totalCircuitBroken}. Bumped from
 *       request threads with {@link AtomicLong}.
 *   <li><b>Recent-request ring buffer</b> — last {@code MAX_RECENT} requests
 *       in a {@link ConcurrentLinkedDeque}. Lock-free
 *       {@code addFirst}/{@code pollLast} keeps newest at the head.
 * </ul>
 *
 * <p>{@link #getSnapshot()} composes everything into a single map for
 * serialisation; reading it does no allocations on the hot path.
 */
@Component
public class MetricsCollector {

    private final ServerPool serverPool;
    private final AtomicLong totalRequests = new AtomicLong(0);
    private final AtomicLong totalErrors = new AtomicLong(0);
    private final AtomicLong totalRateLimited = new AtomicLong(0);
    private final AtomicLong totalCircuitBroken = new AtomicLong(0);
    private final ConcurrentLinkedDeque<RequestLog> recentRequests = new ConcurrentLinkedDeque<>();
    private static final int MAX_RECENT = 100;

    public MetricsCollector(ServerPool serverPool) {
        this.serverPool = serverPool;
    }

    public void recordRequest(String serverName, long latencyMs, int statusCode, String clientIp) {
        totalRequests.incrementAndGet();
        if (statusCode >= 500) totalErrors.incrementAndGet();

        // Ring-buffer behaviour built from a deque: newest at the head,
        // oldest evicted from the tail. `while` (not `if`) because under
        // burst load multiple producers may have pushed past the cap.
        recentRequests.addFirst(new RequestLog(serverName, latencyMs, statusCode, clientIp, System.currentTimeMillis()));
        while (recentRequests.size() > MAX_RECENT) {
            recentRequests.pollLast();
        }
    }

    public void recordRateLimited() {
        totalRateLimited.incrementAndGet();
    }

    public void recordCircuitBroken() {
        totalCircuitBroken.incrementAndGet();
    }

    /**
     * Zero out global counters and clear the recent-request ring buffer.
     * Also resets the per-server counters via the injected ServerPool.
     * Intended for use by the {@code POST /api/metrics/reset} admin endpoint
     * so users can compare algorithm behaviour with a clean slate.
     */
    public void reset() {
        totalRequests.set(0);
        totalErrors.set(0);
        totalRateLimited.set(0);
        totalCircuitBroken.set(0);
        recentRequests.clear();
        serverPool.resetAllMetrics();
    }

    public Map<String, Object> getSnapshot() {
        Map<String, Object> snapshot = new HashMap<>();
        snapshot.put("totalRequests", totalRequests.get());
        snapshot.put("totalErrors", totalErrors.get());
        snapshot.put("totalRateLimited", totalRateLimited.get());
        snapshot.put("totalCircuitBroken", totalCircuitBroken.get());
        snapshot.put("totalServers", serverPool.size());
        snapshot.put("healthyServers", serverPool.healthyCount());

        var serverStats = new LinkedList<Map<String, Object>>();
        for (BackendServer server : serverPool.getAllServers()) {
            Map<String, Object> stat = new HashMap<>();
            stat.put("name", server.getName());
            stat.put("url", server.getUrl());
            stat.put("healthy", server.isHealthy());
            stat.put("activeConnections", server.getActiveConnections());
            stat.put("totalRequests", server.getTotalRequests());
            stat.put("totalErrors", server.getTotalErrors());
            stat.put("avgLatencyMs", Math.round(server.getAverageLatency() * 100.0) / 100.0);
            stat.put("weight", server.getWeight());
            serverStats.add(stat);
        }
        snapshot.put("servers", serverStats);

        var recent = new LinkedList<Map<String, Object>>();
        int count = 0;
        for (RequestLog log : recentRequests) {
            if (count++ >= 20) break;
            Map<String, Object> entry = new HashMap<>();
            entry.put("server", log.serverName);
            entry.put("latencyMs", log.latencyMs);
            entry.put("statusCode", log.statusCode);
            entry.put("clientIp", log.clientIp);
            entry.put("timestamp", log.timestamp);
            recent.add(entry);
        }
        snapshot.put("recentRequests", recent);

        return snapshot;
    }

    private record RequestLog(String serverName, long latencyMs, int statusCode, String clientIp, long timestamp) {}
}
