package com.loadbalancer.core.algorithm;

import com.loadbalancer.core.model.BackendServer;

import java.util.List;

/**
 * <pre>
 * ┌─ DESIGN PATTERN: STRATEGY ───────────────────────────────────────┐
 * │                                                                  │
 * │  We have FIVE different ways to pick a server. Each one is a     │
 * │  separate class. They ALL implement this same interface, so the  │
 * │  rest of the code can just call selectServer(...) without        │
 * │  knowing or caring which algorithm is plugged in.                │
 * │                                                                  │
 * │  Swapping algorithms = swapping which implementation we hold a   │
 * │  reference to. No `if/else if/else if` chains, no restart, no    │
 * │  changes to ProxyHandler. This is the Strategy design pattern.   │
 * │                                                                  │
 * │  Implementations of this interface:                              │
 * │    - RoundRobinAlgorithm                                         │
 * │    - WeightedRoundRobinAlgorithm                                 │
 * │    - LeastConnectionsAlgorithm                                   │
 * │    - IpHashAlgorithm                                             │
 * │    - RandomAlgorithm                                             │
 * │                                                                  │
 * └──────────────────────────────────────────────────────────────────┘
 * </pre>
 *
 * <p>Implementations must be thread-safe — a single instance is shared
 * across all request threads (see {@link AlgorithmFactory}).
 *
 * <p>The {@code clientIp} parameter is part of the signature even though
 * most strategies ignore it, so that {@link IpHashAlgorithm} can plug in
 * without changing the contract.
 */
public interface LoadBalancingAlgorithm {

    /**
     * Pick one server from the given list of healthy candidates.
     *
     * @param servers  non-null, may be empty (return {@code null} in that case)
     * @param clientIp resolved client IP, used by IP-affinity strategies
     * @return chosen server, or {@code null} if no selection possible
     */
    BackendServer selectServer(List<BackendServer> servers, String clientIp);

    /** Stable identifier used in logs and the {@code /api/algorithm} response. */
    String getName();
}
