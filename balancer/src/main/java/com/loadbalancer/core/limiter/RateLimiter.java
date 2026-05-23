package com.loadbalancer.core.limiter;

import com.loadbalancer.core.config.LoadBalancerConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * <pre>
 * ┌─ ALGORITHM: TOKEN BUCKET RATE LIMITER ───────────────────────────┐
 * │                                                                  │
 * │  Analogy: a bouncer at a club holding a bucket of tokens.        │
 * │                                                                  │
 * │   • Each request must hand over 1 token to enter.                │
 * │   • The bucket has a maximum size of N (burst capacity).         │
 * │   • The bucket refills at R tokens/second (steady rate).         │
 * │   • Empty bucket → request is rejected with HTTP 429.            │
 * │                                                                  │
 * │  PROPERTIES:                                                     │
 * │   • Allows short bursts (up to N quick requests).                │
 * │   • Caps long-term rate at R requests/second.                    │
 * │   • Industry standard — used by AWS, GitHub, Stripe, etc.        │
 * │                                                                  │
 * │  EXAMPLE with N=100, R=50/sec:                                   │
 * │     [████████████████████] 100  ← bucket full                    │
 * │     burst of 100 requests in 1ms ────►                           │
 * │     [                    ]   0  ← all tokens spent               │
 * │     ... 1 second passes ...                                      │
 * │     [██████████          ]  50  ← refilled 50 tokens             │
 * │                                                                  │
 * │  WHY ONE BUCKET PER CLIENT IP?                                   │
 * │     So one abusive client (e.g. running for-loops with curl)     │
 * │     can be throttled WITHOUT affecting other users sharing the   │
 * │     load balancer.                                               │
 * │                                                                  │
 * └──────────────────────────────────────────────────────────────────┘
 * </pre>
 *
 * <p><b>Threading note:</b> the outer map is a {@link ConcurrentHashMap}
 * so distinct IPs never block each other. The bucket's
 * {@code tryConsume()} is {@code synchronized} because the refill+consume
 * pair touches multiple fields that must change together — but the lock
 * is <em>per bucket</em>, i.e. per IP, so contention only happens for
 * the same client.
 */
@Component
public class RateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RateLimiter.class);
    private final LoadBalancerConfig config;
    private final ConcurrentHashMap<String, TokenBucket> buckets = new ConcurrentHashMap<>();

    public RateLimiter(LoadBalancerConfig config) {
        this.config = config;
    }

    public boolean isAllowed(String clientIp) {
        if (!config.getRateLimit().isEnabled()) return true;

        TokenBucket bucket = buckets.computeIfAbsent(clientIp,
                ip -> new TokenBucket(config.getRateLimit().getBurstCapacity(),
                        config.getRateLimit().getRequestsPerSecond()));

        boolean allowed = bucket.tryConsume();
        if (!allowed) {
            log.warn("\u001B[33m[RATE-LIMIT] Client {} exceeded rate limit - request rejected\u001B[0m", clientIp);
        }
        return allowed;
    }

    public void resetClient(String clientIp) {
        buckets.remove(clientIp);
    }

    public int getActiveClients() {
        return buckets.size();
    }

    private static class TokenBucket {
        private final int maxTokens;
        private final double refillRatePerMs;
        private final AtomicLong availableTokens;
        private volatile long lastRefillTime;

        TokenBucket(int maxTokens, int refillPerSecond) {
            this.maxTokens = maxTokens;
            this.refillRatePerMs = refillPerSecond / 1000.0;
            this.availableTokens = new AtomicLong(maxTokens);
            this.lastRefillTime = System.currentTimeMillis();
        }

        // synchronized (not bare AtomicLong CAS) because refill+consume
        // touches three fields — `lastRefillTime`, `availableTokens`, and a
        // computed delta — that must move forward atomically.
        synchronized boolean tryConsume() {
            refill();
            long current = availableTokens.get();
            if (current > 0) {
                availableTokens.decrementAndGet();
                return true;
            }
            return false;
        }

        private void refill() {
            long now = System.currentTimeMillis();
            long elapsed = now - lastRefillTime;
            long tokensToAdd = (long) (elapsed * refillRatePerMs);
            if (tokensToAdd > 0) {
                long newTokens = Math.min(maxTokens, availableTokens.get() + tokensToAdd);
                availableTokens.set(newTokens);
                lastRefillTime = now;
            }
        }
    }
}
