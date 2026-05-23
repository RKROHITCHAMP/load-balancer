package com.loadbalancer.core.algorithm;

import com.loadbalancer.core.model.BackendServer;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * <pre>
 * ┌─────────────────────────────────────────────────────────────────┐
 * │ ALGORITHM: WEIGHTED ROUND ROBIN                                 │
 * └─────────────────────────────────────────────────────────────────┘
 *
 * Like Round Robin, but stronger servers (higher weight) get more
 * traffic. A server with weight=3 receives 3x as many requests as
 * one with weight=1.
 *
 * EXAMPLE with weights A=1, B=2, C=1:
 *   Build an "expanded list" — each server appears `weight` times:
 *     [ A , B , B , C ]
 *   Then do plain Round Robin on this expanded list:
 *     Request 1 → A
 *     Request 2 → B
 *     Request 3 → B   ← B appears twice, so it gets 2x traffic
 *     Request 4 → C
 *     Request 5 → A   ← cycle repeats
 *
 * WHEN TO USE:
 *   Servers have different capacities. e.g. a 16-CPU server gets
 *   weight=4, an 8-CPU server gets weight=2, a 4-CPU server gets
 *   weight=1.
 *
 * IMPLEMENTATION NOTE:
 *   We rebuild the expanded list on EVERY call. That's O(N × maxWeight)
 *   per request — fine for a handful of servers, would be slow with
 *   thousands. A production version would cache the list and only
 *   rebuild when weights change.
 * </pre>
 */
public class WeightedRoundRobinAlgorithm implements LoadBalancingAlgorithm {

    private final AtomicInteger counter = new AtomicInteger(0);

    @Override
    public BackendServer selectServer(List<BackendServer> servers, String clientIp) {
        if (servers.isEmpty()) return null;

        // Expansion trick: weights [1,2,1] → [A, B, B, C].
        // Plain round-robin on the expanded list gives weighted distribution.
        List<BackendServer> weightedList = new ArrayList<>();
        for (BackendServer server : servers) {
            for (int i = 0; i < server.getWeight(); i++) {
                weightedList.add(server);
            }
        }

        if (weightedList.isEmpty()) return null;
        int index = Math.abs(counter.getAndIncrement() % weightedList.size());
        return weightedList.get(index);
    }

    @Override
    public String getName() {
        return "WEIGHTED_ROUND_ROBIN";
    }
}
