package com.loadbalancer.core.algorithm;

import com.loadbalancer.core.model.BackendServer;

import java.util.Comparator;
import java.util.List;

/**
 * <pre>
 * ┌─────────────────────────────────────────────────────────────────┐
 * │ ALGORITHM: LEAST CONNECTIONS                                    │
 * └─────────────────────────────────────────────────────────────────┘
 *
 * Sends each new request to the server currently handling the fewest
 * in-flight requests. Like picking the shortest line at a supermarket.
 *
 * EXAMPLE — three servers right now handling:
 *   Server A: 5 active requests
 *   Server B: 2 active requests   ← PICKED
 *   Server C: 8 active requests
 *
 * HOW WE KNOW THE COUNTS:
 *   ProxyHandler bumps server.activeConnections RIGHT BEFORE
 *   forwarding a request, and decrements it in a `finally` block
 *   when the request completes (success or failure). So at any
 *   moment, the counter accurately reflects in-progress work.
 *
 * WHEN TO USE:
 *   Requests have widely varying durations. A slow request makes
 *   its server "look busy" so new traffic naturally avoids it,
 *   spreading load adaptively.
 *
 * WHEN NOT TO USE:
 *   All requests are identical and quick — Round Robin is simpler
 *   and produces the same statistical effect.
 * </pre>
 */
public class LeastConnectionsAlgorithm implements LoadBalancingAlgorithm {

    @Override
    public BackendServer selectServer(List<BackendServer> servers, String clientIp) {
        if (servers.isEmpty()) return null;

        return servers.stream()
                .min(Comparator.comparingInt(BackendServer::getActiveConnections))
                .orElse(null);
    }

    @Override
    public String getName() {
        return "LEAST_CONNECTIONS";
    }
}
