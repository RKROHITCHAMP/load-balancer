package com.loadbalancer.core.algorithm;

import com.loadbalancer.core.model.BackendServer;

import java.util.List;

/**
 * <pre>
 * ┌─────────────────────────────────────────────────────────────────┐
 * │ ALGORITHM: IP HASH                                              │
 * └─────────────────────────────────────────────────────────────────┘
 *
 * Always routes the same client IP to the same backend, by computing
 *   (hash of client IP) % (number of servers)
 *
 * EXAMPLE with 3 servers:
 *   192.168.1.10  →  hash=472830, 472830 % 3 = 0   → Server-A
 *   192.168.1.20  →  hash=983201, 983201 % 3 = 2   → Server-C
 *   192.168.1.10  →  same hash                     → Server-A again ✓
 *
 * WHEN TO USE:
 *   Each backend caches per-user data and you want a given user to
 *   keep hitting the same cache (avoids duplicating cache entries
 *   across servers). Provides "session affinity" without cookies.
 *
 * CAVEAT — NOT a hash ring:
 *   When the server list size changes (one goes down, one is added),
 *   ALL clients get remapped because % N changes for every key.
 *   Real production systems use "consistent hashing" (a hash ring)
 *   so only ~1/N of clients are remapped on a server change. That's
 *   out of scope for this learning project.
 * </pre>
 */
public class IpHashAlgorithm implements LoadBalancingAlgorithm {

    @Override
    public BackendServer selectServer(List<BackendServer> servers, String clientIp) {
        if (servers.isEmpty()) return null;

        int hash = Math.abs(clientIp.hashCode());
        int index = hash % servers.size();
        return servers.get(index);
    }

    @Override
    public String getName() {
        return "IP_HASH";
    }
}
