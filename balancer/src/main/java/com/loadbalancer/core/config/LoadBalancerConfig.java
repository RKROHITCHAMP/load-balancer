package com.loadbalancer.core.config;

import com.loadbalancer.core.model.AlgorithmType;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.util.ArrayList;
import java.util.List;

/**
 * Single source of truth for every tunable in the system.
 *
 * <p>Bound from the {@code loadbalancer:} block of {@code application.yml}
 * via Spring's {@code @ConfigurationProperties}. The inner static classes
 * mirror the YAML structure one-to-one.
 *
 * <p>This bean is a singleton; mutating its setters at runtime (e.g.
 * {@code AdminController.toggleStickySession}) is immediately visible to
 * every collaborator because they all hold the same reference.
 */
@Configuration
@ConfigurationProperties(prefix = "loadbalancer")
public class LoadBalancerConfig {

    private AlgorithmType algorithm = AlgorithmType.ROUND_ROBIN;
    private HealthCheckConfig healthCheck = new HealthCheckConfig();
    private RateLimitConfig rateLimit = new RateLimitConfig();
    private CircuitBreakerConfig circuitBreaker = new CircuitBreakerConfig();
    private StickySessionConfig stickySession = new StickySessionConfig();
    private List<ServerConfig> servers = new ArrayList<>();

    public AlgorithmType getAlgorithm() { return algorithm; }
    public void setAlgorithm(AlgorithmType algorithm) { this.algorithm = algorithm; }
    public HealthCheckConfig getHealthCheck() { return healthCheck; }
    public void setHealthCheck(HealthCheckConfig healthCheck) { this.healthCheck = healthCheck; }
    public RateLimitConfig getRateLimit() { return rateLimit; }
    public void setRateLimit(RateLimitConfig rateLimit) { this.rateLimit = rateLimit; }
    public CircuitBreakerConfig getCircuitBreaker() { return circuitBreaker; }
    public void setCircuitBreaker(CircuitBreakerConfig circuitBreaker) { this.circuitBreaker = circuitBreaker; }
    public StickySessionConfig getStickySession() { return stickySession; }
    public void setStickySession(StickySessionConfig stickySession) { this.stickySession = stickySession; }
    public List<ServerConfig> getServers() { return servers; }
    public void setServers(List<ServerConfig> servers) { this.servers = servers; }

    public static class ServerConfig {
        private String url;
        private int weight = 1;
        private String name;

        public String getUrl() { return url; }
        public void setUrl(String url) { this.url = url; }
        public int getWeight() { return weight; }
        public void setWeight(int weight) { this.weight = weight; }
        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
    }

    public static class HealthCheckConfig {
        private boolean enabled = true;
        private long intervalMs = 5000;
        private long timeoutMs = 2000;
        private int unhealthyThreshold = 3;
        private int healthyThreshold = 2;

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public long getIntervalMs() { return intervalMs; }
        public void setIntervalMs(long intervalMs) { this.intervalMs = intervalMs; }
        public long getTimeoutMs() { return timeoutMs; }
        public void setTimeoutMs(long timeoutMs) { this.timeoutMs = timeoutMs; }
        public int getUnhealthyThreshold() { return unhealthyThreshold; }
        public void setUnhealthyThreshold(int unhealthyThreshold) { this.unhealthyThreshold = unhealthyThreshold; }
        public int getHealthyThreshold() { return healthyThreshold; }
        public void setHealthyThreshold(int healthyThreshold) { this.healthyThreshold = healthyThreshold; }
    }

    public static class RateLimitConfig {
        private boolean enabled = true;
        private int requestsPerSecond = 50;
        private int burstCapacity = 100;

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public int getRequestsPerSecond() { return requestsPerSecond; }
        public void setRequestsPerSecond(int requestsPerSecond) { this.requestsPerSecond = requestsPerSecond; }
        public int getBurstCapacity() { return burstCapacity; }
        public void setBurstCapacity(int burstCapacity) { this.burstCapacity = burstCapacity; }
    }

    public static class CircuitBreakerConfig {
        private boolean enabled = true;
        private int failureRateThreshold = 50;
        private long waitDurationInOpenStateMs = 10000;
        private int slidingWindowSize = 10;

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public int getFailureRateThreshold() { return failureRateThreshold; }
        public void setFailureRateThreshold(int failureRateThreshold) { this.failureRateThreshold = failureRateThreshold; }
        public long getWaitDurationInOpenStateMs() { return waitDurationInOpenStateMs; }
        public void setWaitDurationInOpenStateMs(long waitDurationInOpenStateMs) { this.waitDurationInOpenStateMs = waitDurationInOpenStateMs; }
        public int getSlidingWindowSize() { return slidingWindowSize; }
        public void setSlidingWindowSize(int slidingWindowSize) { this.slidingWindowSize = slidingWindowSize; }
    }

    public static class StickySessionConfig {
        private boolean enabled = false;
        private String cookieName = "LB_SESSION";
        private int ttlSeconds = 3600;

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public String getCookieName() { return cookieName; }
        public void setCookieName(String cookieName) { this.cookieName = cookieName; }
        public int getTtlSeconds() { return ttlSeconds; }
        public void setTtlSeconds(int ttlSeconds) { this.ttlSeconds = ttlSeconds; }
    }
}
