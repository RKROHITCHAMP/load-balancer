package com.loadbalancer.core.algorithm;

import com.loadbalancer.core.model.BackendServer;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * <pre>
 * ┌─────────────────────────────────────────────────────────────────┐
 * │ ALGORITHM: ROUND ROBIN                                          │
 * └─────────────────────────────────────────────────────────────────┘
 *
 * Cycles through servers in order:
 *   Server-1 → Server-2 → Server-3 → Server-1 → Server-2 → ...
 *
 * EXAMPLE with 3 servers [A, B, C]:
 *   Request 1 → A   (counter=0,  0 % 3 = 0)
 *   Request 2 → B   (counter=1,  1 % 3 = 1)
 *   Request 3 → C   (counter=2,  2 % 3 = 2)
 *   Request 4 → A   (counter=3,  3 % 3 = 0)  ← wraps around
 *
 * WHEN TO USE:
 *   All backend servers are roughly identical and requests are
 *   roughly the same cost. Simplest, fairest baseline.
 *
 * WHEN NOT TO USE:
 *   - Some servers are stronger    → WEIGHTED_ROUND_ROBIN
 *   - Requests have varying length → LEAST_CONNECTIONS
 *
 * WHY AtomicInteger (not plain int)?
 *   Many users may hit the load balancer at the exact same moment,
 *   meaning many threads run selectServer() at once. A plain `int`
 *   would lose increments under that race (counter++ is actually
 *   "read, add 1, write back" — three separate steps).
 *   AtomicInteger.getAndIncrement() is a single thread-safe
 *   operation: every concurrent caller gets a unique counter value.
 * </pre>
 */
public class RoundRobinAlgorithm implements LoadBalancingAlgorithm {

    private final AtomicInteger counter = new AtomicInteger(0);

    @Override
    public BackendServer selectServer(List<BackendServer> servers, String clientIp) {
        if (servers.isEmpty()) return null;
        // Math.abs guards against the integer-overflow case where
        // getAndIncrement() returns Integer.MIN_VALUE and `% n` is negative.
        int index = Math.abs(counter.getAndIncrement() % servers.size());
        return servers.get(index);
    }

    @Override
    public String getName() {
        return "ROUND_ROBIN";
    }
}
