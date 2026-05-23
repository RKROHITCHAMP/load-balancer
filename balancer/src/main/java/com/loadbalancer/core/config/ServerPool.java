package com.loadbalancer.core.config;

import com.loadbalancer.core.model.BackendServer;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

/**
 * Thread-safe registry of every {@link BackendServer} the LB knows about.
 *
 * <pre>
 * ┌─ WHY CopyOnWriteArrayList (not ArrayList)? ──────────────────────┐
 * │                                                                  │
 * │  Analogy: a printed phone book.                                  │
 * │                                                                  │
 * │   READS happen all the time:                                     │
 * │     Every incoming HTTP request iterates this list looking for   │
 * │     healthy servers. With thousands of requests per second this  │
 * │     is the hottest read path in the project.                     │
 * │                                                                  │
 * │   WRITES are rare:                                               │
 * │     Only when an operator calls POST /api/servers or             │
 * │     DELETE /api/servers/{name}. Maybe a few times per day.       │
 * │                                                                  │
 * │  CopyOnWriteArrayList is built for that exact pattern:           │
 * │   • Readers get an immutable snapshot — no locks, ever.          │
 * │   • Readers never throw ConcurrentModificationException, even    │
 * │     while a writer is mutating the list.                         │
 * │   • Writers copy the underlying array (hence "copy on write").   │
 * │                                                                  │
 * │  The price is the array copy on every write. That's totally      │
 * │  fine here because writes happen 1000× less often than reads.    │
 * │                                                                  │
 * │  An ArrayList would be cheaper for writes but would require us   │
 * │  to lock around every read to be safe — far more expensive at    │
 * │  the volumes we care about.                                      │
 * │                                                                  │
 * └──────────────────────────────────────────────────────────────────┘
 * </pre>
 *
 * <p>Populated from {@code loadbalancer.servers[]} in YAML during
 * {@code @PostConstruct} (a Spring hook that runs after the bean is
 * fully constructed and dependencies are injected).
 */
@Component
public class ServerPool {

    private static final Logger log = LoggerFactory.getLogger(ServerPool.class);
    private final LoadBalancerConfig config;
    private final CopyOnWriteArrayList<BackendServer> servers = new CopyOnWriteArrayList<>();

    public ServerPool(LoadBalancerConfig config) {
        this.config = config;
    }

    @PostConstruct
    public void init() {
        for (LoadBalancerConfig.ServerConfig sc : config.getServers()) {
            BackendServer server = new BackendServer(sc.getName(), sc.getUrl(), sc.getWeight());
            servers.add(server);
            log.info("Registered backend server: {} -> {}", sc.getName(), sc.getUrl());
        }
        log.info("Server pool initialized with {} servers", servers.size());
    }

    public List<BackendServer> getAllServers() {
        return List.copyOf(servers);
    }

    public List<BackendServer> getHealthyServers() {
        return servers.stream()
                .filter(BackendServer::isHealthy)
                .collect(Collectors.toList());
    }

    public void addServer(String name, String url, int weight) {
        BackendServer server = new BackendServer(name, url, weight);
        servers.add(server);
        log.info("Added server: {} -> {}", name, url);
    }

    public boolean removeServer(String name) {
        boolean removed = servers.removeIf(s -> s.getName().equals(name));
        if (removed) {
            log.info("Removed server: {}", name);
        }
        return removed;
    }

    public BackendServer getServerByName(String name) {
        return servers.stream()
                .filter(s -> s.getName().equals(name))
                .findFirst()
                .orElse(null);
    }

    public int size() {
        return servers.size();
    }

    public int healthyCount() {
        return (int) servers.stream().filter(BackendServer::isHealthy).count();
    }

    /** Zero out per-server request/error/latency counters for every backend. */
    public void resetAllMetrics() {
        for (BackendServer server : servers) {
            server.resetMetrics();
        }
        log.info("[POOL] Per-server metrics reset for {} servers", servers.size());
    }
}
