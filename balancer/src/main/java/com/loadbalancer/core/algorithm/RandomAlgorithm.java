package com.loadbalancer.core.algorithm;

import com.loadbalancer.core.model.BackendServer;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * <pre>
 * ┌─────────────────────────────────────────────────────────────────┐
 * │ ALGORITHM: RANDOM                                               │
 * └─────────────────────────────────────────────────────────────────┘
 *
 * Picks a server uniformly at random for every request.
 *
 * Over thousands of requests this statistically behaves like Round
 * Robin (each server gets roughly equal share), but with ZERO shared
 * state — no counter, no list — making it the simplest of all the
 * algorithms in this project.
 *
 * WHY ThreadLocalRandom (not `new Random()`)?
 *   The classic java.util.Random class is internally synchronized:
 *   if many threads share one Random instance they line up and wait
 *   for each other. ThreadLocalRandom gives each thread its OWN
 *   private generator, so they never block — perfect for a high-
 *   traffic load balancer.
 * </pre>
 */
public class RandomAlgorithm implements LoadBalancingAlgorithm {

    @Override
    public BackendServer selectServer(List<BackendServer> servers, String clientIp) {
        if (servers.isEmpty()) return null;

        int index = ThreadLocalRandom.current().nextInt(servers.size());
        return servers.get(index);
    }

    @Override
    public String getName() {
        return "RANDOM";
    }
}
