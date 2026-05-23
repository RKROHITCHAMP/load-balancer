package com.loadbalancer.core.circuit;

import com.loadbalancer.core.config.LoadBalancerConfig;
import com.loadbalancer.core.model.BackendServer;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;

/**
 * <pre>
 * ┌─ PATTERN: CIRCUIT BREAKER ───────────────────────────────────────┐
 * │                                                                  │
 * │  Analogy: the breakers in your home's fuse box.                  │
 * │                                                                  │
 * │   • Normally electricity flows (CLOSED state).                   │
 * │   • If something keeps failing/short-circuiting (50% of recent   │
 * │     calls fail), the breaker TRIPS and cuts the flow (OPEN).     │
 * │     For a while we don't even try — we fail fast with HTTP 503.  │
 * │   • After a cool-off period (10s by default) we cautiously test  │
 * │     a few trial calls (HALF_OPEN). If those succeed we reset to  │
 * │     CLOSED. If they fail we go back to OPEN.                     │
 * │                                                                  │
 * │  STATE DIAGRAM:                                                  │
 * │                                                                  │
 * │           success rate OK                                        │
 * │      ┌───────────────────────┐                                   │
 * │      │                       │                                   │
 * │      ▼                       │                                   │
 * │   CLOSED ────────────────► OPEN ────────────► HALF_OPEN          │
 * │   (normal)   failure       (blocked)  wait    (3 trial calls)    │
 * │              rate ≥ 50%               10 sec      │              │
 * │                                                   │              │
 * │                                       ┌───────────┤              │
 * │                                       ▼           ▼              │
 * │                                    succeed?    fail?             │
 * │                                    → CLOSED    → OPEN            │
 * │                                                                  │
 * │  WHY THIS MATTERS:                                               │
 * │     Without a breaker, when a backend is broken, every incoming  │
 * │     request still tries it. Each call hangs for the full         │
 * │     timeout, ties up a thread and connection, and the failure    │
 * │     cascade can take the entire load balancer down. Failing fast │
 * │     is kinder than failing slowly.                               │
 * │                                                                  │
 * │  WHY ONE BREAKER PER BACKEND?                                    │
 * │     Server-1 failing should NOT trip server-2's breaker.         │
 * │     Stored in a ConcurrentHashMap keyed by server name.          │
 * │                                                                  │
 * │  We use Resilience4j — a battle-tested implementation. Writing   │
 * │  a correct circuit breaker from scratch is harder than it looks. │
 * │                                                                  │
 * └──────────────────────────────────────────────────────────────────┘
 * </pre>
 */
@Component
public class CircuitBreakerManager {

    private static final Logger log = LoggerFactory.getLogger(CircuitBreakerManager.class);
    private final LoadBalancerConfig config;
    private final ConcurrentHashMap<String, CircuitBreaker> breakers = new ConcurrentHashMap<>();
    private final CircuitBreakerRegistry registry;

    public CircuitBreakerManager(LoadBalancerConfig lbConfig) {
        this.config = lbConfig;

        // 3 trial calls in HALF_OPEN is a deliberate compromise: enough to
        // sample the backend's real health, few enough that a still-broken
        // backend isn't hammered by a thundering herd of "retries".
        CircuitBreakerConfig cbConfig = CircuitBreakerConfig.custom()
                .failureRateThreshold(lbConfig.getCircuitBreaker().getFailureRateThreshold())
                .waitDurationInOpenState(Duration.ofMillis(lbConfig.getCircuitBreaker().getWaitDurationInOpenStateMs()))
                .slidingWindowSize(lbConfig.getCircuitBreaker().getSlidingWindowSize())
                .permittedNumberOfCallsInHalfOpenState(3)
                .automaticTransitionFromOpenToHalfOpenEnabled(true)
                .build();

        this.registry = CircuitBreakerRegistry.of(cbConfig);
    }

    public boolean isCallPermitted(BackendServer server) {
        if (!config.getCircuitBreaker().isEnabled()) return true;

        CircuitBreaker cb = getOrCreate(server.getName());
        boolean permitted = cb.tryAcquirePermission();

        if (!permitted) {
            log.warn("\u001B[35m[CIRCUIT] {} circuit is OPEN - request blocked\u001B[0m", server.getName());
        }
        return permitted;
    }

    public void recordSuccess(BackendServer server) {
        if (!config.getCircuitBreaker().isEnabled()) return;
        CircuitBreaker cb = getOrCreate(server.getName());
        cb.onSuccess(0, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    public void recordFailure(BackendServer server) {
        if (!config.getCircuitBreaker().isEnabled()) return;
        CircuitBreaker cb = getOrCreate(server.getName());
        cb.onError(0, java.util.concurrent.TimeUnit.MILLISECONDS, new RuntimeException("Backend failure"));
    }

    public String getState(String serverName) {
        CircuitBreaker cb = breakers.get(serverName);
        return cb != null ? cb.getState().name() : "UNKNOWN";
    }

    private CircuitBreaker getOrCreate(String serverName) {
        return breakers.computeIfAbsent(serverName, name -> {
            CircuitBreaker cb = registry.circuitBreaker(name);
            cb.getEventPublisher()
                    .onStateTransition(event ->
                            log.info("\u001B[35m[CIRCUIT] {} state: {} -> {}\u001B[0m",
                                    name, event.getStateTransition().getFromState(),
                                    event.getStateTransition().getToState()));
            return cb;
        });
    }
}
