package com.loadbalancer.core.model;

/**
 * Names of the five load balancing strategies the system supports.
 *
 * <p>Used as the key into {@code AlgorithmFactory}'s {@code EnumMap}, as a
 * path variable on {@code PUT /api/algorithm/{type}}, and as the YAML value
 * for {@code loadbalancer.algorithm}.
 *
 * <p>Adding a new algorithm: add a constant here, then register an instance
 * in {@code AlgorithmFactory}'s constructor.
 */
public enum AlgorithmType {
    ROUND_ROBIN,
    WEIGHTED_ROUND_ROBIN,
    LEAST_CONNECTIONS,
    IP_HASH,
    RANDOM
}
