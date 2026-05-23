package com.loadbalancer.core.proxy;

import com.loadbalancer.core.algorithm.AlgorithmFactory;
import com.loadbalancer.core.algorithm.LoadBalancingAlgorithm;
import com.loadbalancer.core.circuit.CircuitBreakerManager;
import com.loadbalancer.core.config.LoadBalancerConfig;
import com.loadbalancer.core.config.ServerPool;
import com.loadbalancer.core.limiter.RateLimiter;
import com.loadbalancer.core.metrics.MetricsCollector;
import com.loadbalancer.core.model.BackendServer;
import com.loadbalancer.core.session.StickySessionManager;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.util.Enumeration;
import java.util.List;

/**
 * The request-handling orchestrator — the HEART of the load balancer.
 *
 * <pre>
 * ┌─ HIGH-LEVEL DESIGN: REQUEST PIPELINE ────────────────────────────┐
 * │                                                                  │
 * │   curl localhost:8080/proxy/api/data                             │
 * │                  │                                               │
 * │                  ▼                                               │
 * │   [1] Figure out who the client is (their IP address)            │
 * │                  │                                               │
 * │                  ▼                                               │
 * │   [2] RATE LIMIT — has this IP sent too many requests lately?    │
 * │       → YES: send back HTTP 429, stop.                           │
 * │                  │ NO                                            │
 * │                  ▼                                               │
 * │   [3] STICKY SESSION — does this client have a cookie binding    │
 * │       them to a specific server?                                 │
 * │       → YES: use that server, skip steps 4–5.                    │
 * │                  │ NO                                            │
 * │                  ▼                                               │
 * │   [4] Get the list of HEALTHY servers (skip dead ones)           │
 * │       → empty? send HTTP 503, stop.                              │
 * │                  │                                               │
 * │                  ▼                                               │
 * │   [5] Ask the current ALGORITHM to pick one                      │
 * │       (Round Robin / Least Conns / IP Hash / ... )               │
 * │                  │                                               │
 * │                  ▼                                               │
 * │   [6] CIRCUIT BREAKER — is the breaker for this server "open"?   │
 * │       → YES: send HTTP 503, stop (server is being given a break).│
 * │                  │ NO                                            │
 * │                  ▼                                               │
 * │   [7] FORWARD the HTTP call to the chosen backend,               │
 * │       record latency, write metrics, attach response headers.    │
 * │                  │                                               │
 * │                  ▼                                               │
 * │              return to client                                    │
 * │                                                                  │
 * └──────────────────────────────────────────────────────────────────┘
 *
 * This class does NOT implement any of those stages itself. It just
 * orchestrates them by calling the right helper bean for each step.
 * That is why this is the most important class but its code is short
 * and reads almost like a checklist.
 *
 * KEY COLLABORATORS (each handles one stage):
 *   [2] RateLimiter             — token-bucket per IP
 *   [3] StickySessionManager    — cookie-to-server map
 *   [4] ServerPool              — list of healthy backends
 *   [5] AlgorithmFactory        — currently active algorithm
 *   [6] CircuitBreakerManager   — per-backend breaker
 *   [7] RestTemplate            — Spring's HTTP client
 *       MetricsCollector        — request log + counters
 * </pre>
 */
@Component
public class ProxyHandler {

    private static final Logger log = LoggerFactory.getLogger(ProxyHandler.class);
    private final ServerPool serverPool;
    private final AlgorithmFactory algorithmFactory;
    private final RateLimiter rateLimiter;
    private final CircuitBreakerManager circuitBreakerManager;
    private final StickySessionManager stickySessionManager;
    private final MetricsCollector metricsCollector;
    private final LoadBalancerConfig config;
    private final RestTemplate restTemplate;

    public ProxyHandler(ServerPool serverPool, AlgorithmFactory algorithmFactory,
                        RateLimiter rateLimiter, CircuitBreakerManager circuitBreakerManager,
                        StickySessionManager stickySessionManager, MetricsCollector metricsCollector,
                        LoadBalancerConfig config) {
        this.serverPool = serverPool;
        this.algorithmFactory = algorithmFactory;
        this.rateLimiter = rateLimiter;
        this.circuitBreakerManager = circuitBreakerManager;
        this.stickySessionManager = stickySessionManager;
        this.metricsCollector = metricsCollector;
        this.config = config;
        this.restTemplate = new RestTemplate();
    }

    public ResponseEntity<String> handleRequest(HttpServletRequest request, HttpServletResponse response, String body) {
        String clientIp = getClientIp(request);

        if (!rateLimiter.isAllowed(clientIp)) {
            metricsCollector.recordRateLimited();
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .body("{\"error\": \"Rate limit exceeded\", \"retryAfter\": \"1s\"}");
        }

        BackendServer server = stickySessionManager.getStickiedServer(request);

        if (server == null) {
            List<BackendServer> healthyServers = serverPool.getHealthyServers();
            if (healthyServers.isEmpty()) {
                log.error("\u001B[31m[BALANCER] No healthy servers available!\u001B[0m");
                return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                        .body("{\"error\": \"No healthy backend servers available\"}");
            }

            LoadBalancingAlgorithm algorithm = algorithmFactory.getAlgorithm();
            server = algorithm.selectServer(healthyServers, clientIp);
        }

        if (server == null) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body("{\"error\": \"Failed to select a backend server\"}");
        }

        if (!circuitBreakerManager.isCallPermitted(server)) {
            metricsCollector.recordCircuitBroken();
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body("{\"error\": \"Circuit breaker open for " + server.getName() + "\"}");
        }

        return forwardRequest(request, response, server, body, clientIp);
    }

    private ResponseEntity<String> forwardRequest(HttpServletRequest request, HttpServletResponse response,
                                                   BackendServer server, String body, String clientIp) {
        // The increment here is paired with decrementConnections() in the
        // finally block below. This counter is what LeastConnectionsAlgorithm
        // reads to make its decision, so it must be accurate even on errors.
        server.incrementConnections();
        server.incrementRequests();
        long startTime = System.currentTimeMillis();

        try {
            String targetUrl = server.getUrl() + request.getRequestURI();
            String queryString = request.getQueryString();
            if (queryString != null) {
                targetUrl += "?" + queryString;
            }

            // Host and Connection are deliberately not forwarded: Host would
            // arrive at the backend as the LB's hostname (confusing virtual
            // host routing), and Connection is per-hop, not end-to-end.
            HttpHeaders headers = new HttpHeaders();
            Enumeration<String> headerNames = request.getHeaderNames();
            while (headerNames.hasMoreElements()) {
                String headerName = headerNames.nextElement();
                if (!"host".equalsIgnoreCase(headerName)
                        && !"connection".equalsIgnoreCase(headerName)) {
                    headers.set(headerName, request.getHeader(headerName));
                }
            }
            headers.set("X-Forwarded-For", clientIp);
            headers.set("X-Forwarded-Host", request.getServerName());
            headers.set("X-Load-Balancer", "true");
            headers.set("X-Backend-Server", server.getName());

            HttpMethod method = HttpMethod.valueOf(request.getMethod());
            HttpEntity<String> entity = new HttpEntity<>(body, headers);

            ResponseEntity<String> backendResponse = restTemplate.exchange(targetUrl, method, entity, String.class);

            long latency = System.currentTimeMillis() - startTime;
            server.addLatency(latency);
            circuitBreakerManager.recordSuccess(server);
            metricsCollector.recordRequest(server.getName(), latency, backendResponse.getStatusCode().value(), clientIp);

            stickySessionManager.setStickiedServer(response, server);

            log.info("\u001B[36m[BALANCER] {} -> {} | {} | {}ms | {}\u001B[0m",
                    clientIp, server.getName(), backendResponse.getStatusCode().value(),
                    latency, algorithmFactory.getCurrentType());

            HttpHeaders responseHeaders = new HttpHeaders();
            backendResponse.getHeaders().forEach((key, values) -> {
                if (!"transfer-encoding".equalsIgnoreCase(key)) {
                    responseHeaders.put(key, values);
                }
            });
            responseHeaders.set("X-Served-By", server.getName());
            responseHeaders.set("X-Response-Time", latency + "ms");

            return ResponseEntity.status(backendResponse.getStatusCode())
                    .headers(responseHeaders)
                    .body(backendResponse.getBody());

        } catch (Exception e) {
            long latency = System.currentTimeMillis() - startTime;
            server.addLatency(latency);
            server.incrementErrors();
            circuitBreakerManager.recordFailure(server);
            metricsCollector.recordRequest(server.getName(), latency, 502, clientIp);

            log.error("\u001B[31m[BALANCER] {} -> {} | FAILED | {}ms | {}\u001B[0m",
                    clientIp, server.getName(), latency, e.getMessage());

            return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                    .body("{\"error\": \"Backend server error\", \"server\": \"" + server.getName() + "\"}");
        } finally {
            server.decrementConnections();
        }
    }

    private String getClientIp(HttpServletRequest request) {
        // X-Forwarded-For can contain a chain of proxies ("client, proxy1,
        // proxy2"). The first entry is the original client, which is the
        // identity we want for rate limiting and IP-hash.
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isEmpty()) {
            return xff.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
