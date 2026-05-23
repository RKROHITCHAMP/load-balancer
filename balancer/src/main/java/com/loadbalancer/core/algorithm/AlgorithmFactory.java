package com.loadbalancer.core.algorithm;

import com.loadbalancer.core.model.AlgorithmType;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.Map;

/**
 * <pre>
 * ┌─ DESIGN PATTERN: FACTORY + REGISTRY ─────────────────────────────┐
 * │                                                                  │
 * │  This class holds ONE instance of every algorithm (the registry) │
 * │  and a pointer to the currently active one (currentType).        │
 * │                                                                  │
 * │  When the admin endpoint PUT /api/algorithm/LEAST_CONNECTIONS is │
 * │  hit, this factory simply changes which pointer it returns from  │
 * │  getAlgorithm(). Effects:                                        │
 * │    • No restart needed.                                          │
 * │    • In-flight requests are not disrupted.                       │
 * │    • Stateful algorithms (e.g. RoundRobin counter) keep their    │
 * │      state when switched away and back.                          │
 * │                                                                  │
 * └──────────────────────────────────────────────────────────────────┘
 *
 * WHY `volatile AlgorithmType currentType`?
 *   `volatile` is a Java keyword meaning "every read of this field
 *   must see the most recent write from ANY thread". Without it, the
 *   CPU and compiler are allowed to cache a stale copy of the value
 *   per thread for performance — so a request thread might keep
 *   using the OLD algorithm even after the admin changed it.
 *   `volatile` disables that caching for this one field.
 *
 *   We don't need a full lock here because there's only ever ONE
 *   writer (admin) and many readers (request threads); `volatile`
 *   is the cheapest primitive that gives the visibility we need.
 *
 * WHY `EnumMap` (not HashMap)?
 *   When keys are an enum, EnumMap is implemented as a simple array
 *   indexed by enum ordinal — faster lookups and less memory than a
 *   HashMap that would have to hash and bucket the keys.
 * </pre>
 */
@Component
public class AlgorithmFactory {

    private final Map<AlgorithmType, LoadBalancingAlgorithm> algorithms = new EnumMap<>(AlgorithmType.class);
    private volatile AlgorithmType currentType;

    public AlgorithmFactory() {
        algorithms.put(AlgorithmType.ROUND_ROBIN, new RoundRobinAlgorithm());
        algorithms.put(AlgorithmType.WEIGHTED_ROUND_ROBIN, new WeightedRoundRobinAlgorithm());
        algorithms.put(AlgorithmType.LEAST_CONNECTIONS, new LeastConnectionsAlgorithm());
        algorithms.put(AlgorithmType.IP_HASH, new IpHashAlgorithm());
        algorithms.put(AlgorithmType.RANDOM, new RandomAlgorithm());
        this.currentType = AlgorithmType.ROUND_ROBIN;
    }

    public LoadBalancingAlgorithm getAlgorithm() {
        return algorithms.get(currentType);
    }

    public LoadBalancingAlgorithm getAlgorithm(AlgorithmType type) {
        return algorithms.get(type);
    }

    public void setCurrentAlgorithm(AlgorithmType type) {
        // Writing a volatile reference guarantees the change is immediately
        // visible to every thread reading getAlgorithm() — no synchronisation
        // and no in-flight requests are disturbed.
        this.currentType = type;
    }

    public AlgorithmType getCurrentType() {
        return currentType;
    }
}
