package com.loadbalancer.core.model;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Mutable runtime state of a single backend behind the load balancer.
 *
 * <pre>
 * ┌─ WHY SO MANY AtomicInteger / AtomicLong / volatile FIELDS? ──────┐
 * │                                                                  │
 * │  This object is shared by MANY THREADS at once:                  │
 * │    • Each incoming HTTP request runs on its own thread           │
 * │      (Tomcat can have hundreds running in parallel).             │
 * │    • The HealthChecker runs on yet another thread.               │
 * │    • The dashboard reads these values on yet another thread.     │
 * │                                                                  │
 * │  Plain `int` / `long` / `boolean` are NOT safe under parallel    │
 * │  writes — two threads doing `counter++` at the same time can     │
 * │  LOSE an increment, because `++` is really three steps:          │
 * │     1. read current value                                        │
 * │     2. add 1                                                     │
 * │     3. write back                                                │
 * │  If two threads interleave those steps, one increment is lost.   │
 * │                                                                  │
 * │  The concurrency primitives below fix this:                      │
 * │                                                                  │
 * │  AtomicInteger / AtomicLong:                                     │
 * │     A thread-safe counter. `incrementAndGet()` is a SINGLE       │
 * │     atomic operation (no thread can interrupt it mid-step).      │
 * │     Used here for activeConnections, totalRequests, etc.         │
 * │                                                                  │
 * │  volatile boolean / int:                                         │
 * │     A cheap "all threads see my latest write" guarantee.         │
 * │     Use when there is exactly ONE writer and many readers (so    │
 * │     no race over the write itself, just a visibility problem).   │
 * │     Used here for `healthy` (HealthChecker writes; everyone      │
 * │     reads) and the consecutive* fields.                          │
 * │                                                                  │
 * │  WHY NOT just slap one big lock on the whole class?              │
 * │     Because that would serialise every request: only one thread  │
 * │     at a time could touch this server's state. Each narrow       │
 * │     primitive above costs ~nanoseconds; a lock costs microseconds│
 * │     and kills throughput at scale.                               │
 * │                                                                  │
 * └──────────────────────────────────────────────────────────────────┘
 * </pre>
 */
public class BackendServer {

    private final String name;
    private final String url;
    private int weight;
    private volatile boolean healthy = true;
    private final AtomicInteger activeConnections = new AtomicInteger(0);
    private final AtomicLong totalRequests = new AtomicLong(0);
    private final AtomicLong totalErrors = new AtomicLong(0);
    private final AtomicLong totalLatencyMs = new AtomicLong(0);
    private volatile int consecutiveFailures = 0;
    private volatile int consecutiveSuccesses = 0;

    public BackendServer(String name, String url, int weight) {
        this.name = name;
        this.url = url;
        this.weight = weight;
    }

    public String getName() { return name; }
    public String getUrl() { return url; }
    public int getWeight() { return weight; }
    public void setWeight(int weight) { this.weight = weight; }
    public boolean isHealthy() { return healthy; }
    public void setHealthy(boolean healthy) { this.healthy = healthy; }

    public int getActiveConnections() { return activeConnections.get(); }
    public void incrementConnections() { activeConnections.incrementAndGet(); }
    public void decrementConnections() { activeConnections.decrementAndGet(); }

    public long getTotalRequests() { return totalRequests.get(); }
    public void incrementRequests() { totalRequests.incrementAndGet(); }

    public long getTotalErrors() { return totalErrors.get(); }
    public void incrementErrors() { totalErrors.incrementAndGet(); }

    public long getTotalLatencyMs() { return totalLatencyMs.get(); }
    public void addLatency(long ms) { totalLatencyMs.addAndGet(ms); }

    public double getAverageLatency() {
        // Two separate atomic reads — slightly stale under heavy concurrency,
        // but acceptable here because this value is only displayed on the
        // dashboard, never used for routing decisions.
        long reqs = totalRequests.get();
        return reqs == 0 ? 0 : (double) totalLatencyMs.get() / reqs;
    }

    public int getConsecutiveFailures() { return consecutiveFailures; }
    // Resetting the opposite counter is what implements the "consecutive"
    // semantic: any success interrupts a streak of failures, and vice versa.
    public void incrementConsecutiveFailures() { consecutiveFailures++; consecutiveSuccesses = 0; }

    public int getConsecutiveSuccesses() { return consecutiveSuccesses; }
    public void incrementConsecutiveSuccesses() { consecutiveSuccesses++; consecutiveFailures = 0; }

    public void resetConsecutiveCounts() { consecutiveFailures = 0; consecutiveSuccesses = 0; }

    /**
     * Zero out request/error/latency counters for this server.
     * Active connection count is deliberately NOT reset — it reflects
     * in-flight work, which is independent of historical totals.
     */
    public void resetMetrics() {
        totalRequests.set(0);
        totalErrors.set(0);
        totalLatencyMs.set(0);
    }

    @Override
    public String toString() {
        return String.format("Server{name='%s', url='%s', healthy=%s, connections=%d, requests=%d}",
                name, url, healthy, activeConnections.get(), totalRequests.get());
    }
}
