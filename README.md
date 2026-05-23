<p align="center">
  <img src="https://img.shields.io/badge/Java-21-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white" />
  <img src="https://img.shields.io/badge/Spring%20Boot-3.3.5-6DB33F?style=for-the-badge&logo=spring-boot&logoColor=white" />
  <img src="https://img.shields.io/badge/Resilience4j-2.2.0-blue?style=for-the-badge" />
  <img src="https://img.shields.io/badge/Docker-Compose-2496ED?style=for-the-badge&logo=docker&logoColor=white" />
  <img src="https://img.shields.io/badge/WebSocket-STOMP-black?style=for-the-badge" />
</p>

<h1 align="center">Layer-7 HTTP Load Balancer</h1>

<p align="center">
  A <strong>production-style HTTP reverse-proxy load balancer</strong> built from scratch in Java 21 / Spring Boot 3.<br/>
  5 routing algorithms &bull; circuit breakers &bull; rate limiting &bull; health checks &bull; sticky sessions &bull; real-time dashboard
</p>

<p align="center">
  <a href="#-quick-start">Quick Start</a> &bull;
  <a href="#-architecture">Architecture</a> &bull;
  <a href="#-algorithms">Algorithms</a> &bull;
  <a href="#-features">Features</a> &bull;
  <a href="#-api-reference">API Reference</a> &bull;
  <a href="#-configuration">Configuration</a> &bull;
  <a href="#-nginx-comparison">NGINX Comparison</a>
</p>

---

## Why Build a Load Balancer?

Using NGINX means knowing the config syntax. Building one means understanding **why** NGINX makes the choices it does — why least connections needs connection tracking, why circuit breakers exist, why token bucket beats fixed window rate limiting, why `CopyOnWriteArrayList` is the right choice for a server pool.

This project implements the **same core algorithms** that power NGINX, HAProxy, and AWS ALB — from scratch, with full source code.

---

## Quick Start

### Option 1: Docker Compose (Recommended)

```bash
docker-compose up --build
```

This starts **3 backend servers** (ports 8081–8083) and **1 load balancer** (port 8080).

### Option 2: Run Locally

**Prerequisites:** Java 21, Maven 3.9+

```bash
# Terminal 1 — Backend Server 1
cd backend-server
mvn spring-boot:run -Dspring-boot.run.arguments="--server.port=8081 --backend.name=server-1"

# Terminal 2 — Backend Server 2
cd backend-server
mvn spring-boot:run -Dspring-boot.run.arguments="--server.port=8082 --backend.name=server-2"

# Terminal 3 — Backend Server 3
cd backend-server
mvn spring-boot:run -Dspring-boot.run.arguments="--server.port=8083 --backend.name=server-3"

# Terminal 4 — Load Balancer
cd balancer
mvn spring-boot:run
```

### Verify

```bash
# Dashboard
open http://localhost:8080

# Send a request through the load balancer
curl http://localhost:8080/proxy/api/data

# Send 10 requests and observe distribution
for i in $(seq 1 10); do curl -s http://localhost:8080/proxy/api/data | jq .server; done
```

---

## Architecture

```
                              ┌─────────────────────────────────┐
         HTTP Request         │        LOAD BALANCER (:8080)     │
    Client ──────────────────►│                                   │
                              │  ┌───────────────────────────┐   │
                              │  │ 1. Rate Limiter            │   │
                              │  │    Token bucket per IP     │   │
                              │  └─────────────┬─────────────┘   │
                              │                ▼                  │
                              │  ┌───────────────────────────┐   │
                              │  │ 2. Sticky Session Check    │   │
                              │  │    Cookie → server mapping │   │
                              │  └─────────────┬─────────────┘   │
                              │                ▼                  │
                              │  ┌───────────────────────────┐   │
                              │  │ 3. Algorithm Selection      │   │
                              │  │    RR / WRR / LC / IPH / R │   │
                              │  └─────────────┬─────────────┘   │
                              │                ▼                  │
                              │  ┌───────────────────────────┐   │
                              │  │ 4. Circuit Breaker Gate     │   │
                              │  │    CLOSED → allow           │   │
                              │  │    OPEN   → reject (503)    │   │
                              │  └─────────────┬─────────────┘   │
                              │                ▼                  │
                              │  ┌───────────────────────────┐   │
                              │  │ 5. Forward Request          │   │
                              │  │    RestTemplate.exchange()  │   │
                              │  └─────────────┬─────────────┘   │
                              │                ▼                  │
                              │  ┌───────────────────────────┐   │
                              │  │ 6. Metrics Collection       │   │
                              │  │    Latency, errors, stats   │   │
                              │  └───────────────────────────┘   │
                              └──────┬──────────┬──────────┬─────┘
                                     │          │          │
                                     ▼          ▼          ▼
                              Backend-1    Backend-2    Backend-3
                               (:8081)      (:8082)      (:8083)
```

### Request Lifecycle

1. **Resolve client IP** from `X-Forwarded-For` or `remoteAddr`
2. **Rate limit** — token bucket check per IP → `429` if exceeded
3. **Sticky session** — check `LB_SESSION` cookie → skip algorithm if valid
4. **Healthy server pool** — filter to servers passing health checks → `503` if empty
5. **Algorithm** — select one server from healthy pool
6. **Circuit breaker** — check if server's circuit is closed → `503` if open
7. **Forward** — proxy request, track active connections, record latency
8. **Response** — set sticky cookie, add `X-Served-By` / `X-Response-Time` headers

---

## Algorithms

### 1. Round Robin

```
Request 1 → Server A       AtomicInteger counter
Request 2 → Server B       index = counter++ % serverCount
Request 3 → Server C
Request 4 → Server A       ← wraps around
```

Even distribution. Best when servers are identical and requests have similar cost.

### 2. Weighted Round Robin

```
Weights: A=1, B=2, C=1
Expanded: [A, B, B, C]

Request 1 → A              Server B gets 2x traffic
Request 2 → B              because weight=2
Request 3 → B
Request 4 → C
```

Proportional distribution. Best when servers have different capacities (e.g., 16GB vs 8GB RAM).

### 3. Least Connections

```
Server A: 5 active          Picks server with minimum
Server B: 2 active    ←──── activeConnections (AtomicInteger)
Server C: 8 active          Tracked via increment/decrement in finally block
```

Adaptive to load. Best when request durations vary (some 50ms, some 5s).

### 4. IP Hash

```
192.168.1.10 → hash % 3 = 1 → Server B
192.168.1.20 → hash % 3 = 0 → Server A
192.168.1.10 → hash % 3 = 1 → Server B     ← same client, same server
```

Client affinity without cookies. Best for caching layers where same user should hit same cache.

### 5. Random

```
Request 1 → C (random)     ThreadLocalRandom — no contention
Request 2 → A (random)     between threads
Request 3 → A (random)     Statistically equivalent to RR
Request 4 → B (random)     over large volumes
```

Zero bookkeeping. Good baseline for comparison.

### Runtime Switching

All algorithms are hot-swappable via REST API — no restart required:

```bash
curl -X PUT http://localhost:8080/api/algorithm/LEAST_CONNECTIONS
```

Implemented via `AlgorithmFactory` with `volatile AlgorithmType` and `EnumMap` of algorithm instances.

---

## Features

### Rate Limiting — Token Bucket Algorithm

```
Bucket: 100 tokens (burst)     Refill: 50 tokens/sec

[████████████████████] 100     ← full bucket
[                    ] 0       ← 100 requests burst → empty
 ... 1 second passes ...
[██████████          ] 50      ← refilled 50 tokens
```

- One `TokenBucket` per client IP in `ConcurrentHashMap`
- `synchronized tryConsume()` ensures atomic refill + consume
- Returns `429 Too Many Requests` with `retryAfter` when exceeded

### Circuit Breaker — Resilience4j

```
         success rate OK
    ┌──────────────────────┐
    │                      │
    ▼                      │
 CLOSED ──────────────► OPEN ──────────────► HALF_OPEN
 (normal)   failure      (blocked)   wait      (trial)
            rate ≥ 50%               10 sec     │
                                                │
                                    ┌───────────┤
                                    │ 3 trial   │
                                    │ calls     │
                                    ▼           ▼
                                 success?    failure?
                                 → CLOSED    → OPEN
```

- Per-backend circuit breaker in `ConcurrentHashMap`
- Sliding window of 10 calls, 50% failure threshold
- Auto-transition from OPEN → HALF_OPEN after 10s
- 3 trial calls in HALF_OPEN to test recovery

### Health Checks — Threshold-Based

```
Healthy server:
  ✗ 1 failed check  → still healthy       (threshold = 3)
  ✗ 2 failed checks → still healthy
  ✗ 3 failed checks → UNHEALTHY           ← removed from rotation

Unhealthy server:
  ✓ 1 passed check  → still unhealthy     (threshold = 2)
  ✓ 2 passed checks → HEALTHY             ← added back to rotation
```

- `@Scheduled` every 5 seconds → `GET /actuator/health` per backend
- Thresholds prevent flapping on transient network hiccups
- Configurable interval, timeout, and thresholds

### Sticky Sessions — Cookie Affinity

- First request: algorithm picks server, response sets `Set-Cookie: LB_SESSION=<UUID>`
- Next request: cookie maps to same server (skip algorithm)
- If server is unhealthy or cookie expired (TTL 3600s): fall back to algorithm
- Toggle at runtime: `PUT /api/config/sticky-session/true`

### Real-Time Dashboard — WebSocket

- `MetricsBroadcaster` pushes snapshot every **1 second** via STOMP over SockJS
- Per-server stats: requests, errors, latency, active connections, health status
- Algorithm switcher, server management, test traffic buttons
- Built with Bootstrap 5 + Chart.js — single `index.html`, zero build step

### Thread Safety

| Component | Primitive | Reason |
|-----------|-----------|--------|
| Round Robin counter | `AtomicInteger` | Lock-free increment across threads |
| Server pool | `CopyOnWriteArrayList` | Read-heavy (every request), write-rare (admin only) |
| Rate limiter buckets | `ConcurrentHashMap` + `synchronized` per bucket | Map scales across IPs, lock is per-IP only |
| Circuit breakers | `ConcurrentHashMap<String, CircuitBreaker>` | Lazy per-server creation, Resilience4j is thread-safe |
| Backend server stats | `AtomicInteger` / `AtomicLong` | Multiple threads incrementing concurrently |
| Health flag | `volatile boolean` | Single writer (scheduler), multiple readers |
| Algorithm switch | `volatile AlgorithmType` | Single writer (admin), multiple readers |

---

## NGINX Comparison

This project implements the **same core algorithms** that power NGINX:

| Feature | NGINX | This Load Balancer |
|---------|-------|-------------------|
| Round Robin | `upstream` default | `RoundRobinAlgorithm.java` |
| Weighted Round Robin | `server weight=N` | `WeightedRoundRobinAlgorithm.java` |
| Least Connections | `least_conn` | `LeastConnectionsAlgorithm.java` |
| IP Hash | `ip_hash` | `IpHashAlgorithm.java` |
| Random | `random` (OSS 1.15.1+) | `RandomAlgorithm.java` |
| Health Checks | `max_fails` / `fail_timeout` | `HealthChecker.java` with thresholds |
| Rate Limiting | `ngx_http_limit_req_module` (leaky bucket) | Token bucket per IP |
| Circuit Breaker | Not built-in (needs Lua/OpenResty) | Resilience4j integration |
| Sticky Sessions | `ip_hash` or `sticky cookie` (Plus) | Cookie-based `StickySessionManager.java` |
| Live Dashboard | NGINX Plus only (paid) | Free — WebSocket + Chart.js |
| Runtime Config | `nginx -s reload` | REST API — zero downtime |
| Protocol | L4 + L7, TCP/UDP/HTTP/gRPC | L7 HTTP only |

**What NGINX has that this doesn't:** L4 (TCP/UDP) proxying, TLS termination, `least_time` algorithm (NGINX Plus), consistent hashing, connection pooling, non-blocking I/O (epoll/kqueue).

**What this has that NGINX doesn't (without Lua/Plus):** Built-in circuit breaker, per-IP token bucket rate limiting, real-time WebSocket dashboard, runtime algorithm switching via API.

---

## API Reference

### Proxy

| Method | Endpoint | Description |
|--------|----------|-------------|
| ANY | `/proxy/**` | Forward request through the load balancer |

### Admin

| Method | Endpoint | Description |
|--------|----------|-------------|
| GET | `/api/stats` | Metrics, server status, config flags |
| GET | `/api/algorithm` | Current algorithm |
| PUT | `/api/algorithm/{type}` | Switch algorithm |
| GET | `/api/algorithms` | List all available algorithms |
| GET | `/api/servers` | All servers with health + circuit state |
| POST | `/api/servers` | Add server: `{"name":"s4","url":"http://...","weight":1}` |
| DELETE | `/api/servers/{name}` | Remove server |
| PUT | `/api/servers/{name}/weight/{n}` | Update weight |
| PUT | `/api/config/sticky-session/{bool}` | Toggle sticky sessions |
| POST | `/api/metrics/reset` | Zero out all counters (useful when comparing algorithms) |
| GET | `/swagger-ui.html` | Interactive API docs |

### Examples

```bash
# Switch to Least Connections
curl -X PUT http://localhost:8080/api/algorithm/LEAST_CONNECTIONS

# Add a server at runtime
curl -X POST http://localhost:8080/api/servers \
  -H "Content-Type: application/json" \
  -d '{"name": "server-4", "url": "http://localhost:8084", "weight": 2}'

# Remove a server
curl -X DELETE http://localhost:8080/api/servers/server-4

# Update weight
curl -X PUT http://localhost:8080/api/servers/server-1/weight/3

# Enable sticky sessions
curl -X PUT http://localhost:8080/api/config/sticky-session/true

# Reset all counters (handy when comparing algorithms with a clean slate)
curl -X POST http://localhost:8080/api/metrics/reset

# Test rate limiting (burst 200 — some will get 429)
for i in $(seq 1 200); do
  curl -s -o /dev/null -w "%{http_code} " http://localhost:8080/proxy/api/data
done
```

### Compare Algorithms with a Clean Slate

The dashboard's counters are **cumulative since startup** — switching algorithms mid-flight will leave old traffic mixed in. To see a pure distribution:

1. Click the algorithm you want to test (e.g. `WEIGHTED_ROUND_ROBIN`).
2. Click **Reset Metrics** on the dashboard (yellow button next to Send/Burst) — or `curl -X POST http://localhost:8080/api/metrics/reset`.
3. Click **Send Requests** with count = 100.
4. The Request Distribution donut should now show the expected ratio (e.g. 25% / 50% / 25% for weights 1:2:1).

### Test Health Check Recovery

```bash
# Kill a backend
docker stop backend-server-2

# Watch dashboard — server-2 turns red after 3 failed checks (15 sec)
# Restart it
docker start backend-server-2

# Server-2 turns green after 2 successful checks (10 sec)
```

---

## Configuration

All settings in `balancer/src/main/resources/application.yml`:

```yaml
loadbalancer:
  algorithm: ROUND_ROBIN              # ROUND_ROBIN | WEIGHTED_ROUND_ROBIN | LEAST_CONNECTIONS | IP_HASH | RANDOM

  health-check:
    enabled: true
    interval-ms: 5000                 # Check every 5 seconds
    timeout-ms: 2000                  # Connection + read timeout per probe
    unhealthy-threshold: 3            # Consecutive failures → mark down
    healthy-threshold: 2              # Consecutive successes → mark up

  rate-limit:
    enabled: true
    requests-per-second: 50           # Token refill rate per client IP
    burst-capacity: 100               # Max tokens (burst size)

  circuit-breaker:
    enabled: true
    failure-rate-threshold: 50        # % failures in sliding window to trip
    wait-duration-in-open-state-ms: 10000   # Wait before HALF_OPEN trial
    sliding-window-size: 10           # Number of calls in window

  sticky-session:
    enabled: false
    cookie-name: LB_SESSION
    ttl-seconds: 3600

  servers:
    - url: http://localhost:8081
      weight: 1
      name: server-1
    - url: http://localhost:8082
      weight: 1
      name: server-2
    - url: http://localhost:8083
      weight: 1
      name: server-3
```

Override via environment variables (Docker):
```
LOADBALANCER_SERVERS_0_URL=http://backend-1:8080
LOADBALANCER_SERVERS_0_WEIGHT=2
LOADBALANCER_ALGORITHM=LEAST_CONNECTIONS
```

---

## Project Structure

```
Load Balancer/
├── balancer/                               # Load Balancer application
│   ├── src/main/java/com/loadbalancer/core/
│   │   ├── LoadBalancerApplication.java    # Entry point + @EnableScheduling
│   │   ├── algorithm/
│   │   │   ├── LoadBalancingAlgorithm.java # Interface: selectServer()
│   │   │   ├── AlgorithmFactory.java       # Registry + runtime switching (volatile)
│   │   │   ├── AlgorithmType.java          # Enum of 5 algorithms
│   │   │   ├── RoundRobinAlgorithm.java    # AtomicInteger counter
│   │   │   ├── WeightedRoundRobinAlgorithm.java  # Expanded weighted list
│   │   │   ├── LeastConnectionsAlgorithm.java    # Stream.min(activeConnections)
│   │   │   ├── IpHashAlgorithm.java        # hashCode() % size
│   │   │   └── RandomAlgorithm.java        # ThreadLocalRandom
│   │   ├── proxy/
│   │   │   └── ProxyHandler.java           # Request pipeline + RestTemplate forwarding
│   │   ├── health/
│   │   │   └── HealthChecker.java          # @Scheduled health probes + thresholds
│   │   ├── limiter/
│   │   │   └── RateLimiter.java            # Token bucket per IP (ConcurrentHashMap)
│   │   ├── circuit/
│   │   │   └── CircuitBreakerManager.java  # Resilience4j per-server circuit breakers
│   │   ├── session/
│   │   │   └── StickySessionManager.java   # Cookie-based server affinity
│   │   ├── metrics/
│   │   │   └── MetricsCollector.java       # AtomicLong counters + request ring buffer
│   │   ├── websocket/
│   │   │   ├── WebSocketConfig.java        # STOMP/SockJS endpoint config
│   │   │   └── MetricsBroadcaster.java     # Push stats every 1s to /topic/metrics
│   │   ├── controller/
│   │   │   ├── ProxyController.java        # /proxy/** entry point
│   │   │   └── AdminController.java        # REST API for management
│   │   ├── config/
│   │   │   ├── LoadBalancerConfig.java     # @ConfigurationProperties binding
│   │   │   ├── ServerPool.java             # CopyOnWriteArrayList of backends
│   │   │   └── StartupInitializer.java     # Bootstrap + banner logging
│   │   └── model/
│   │       ├── BackendServer.java          # Server state (volatile + AtomicInteger/Long)
│   │       └── AlgorithmType.java          # Enum
│   ├── src/main/resources/
│   │   ├── application.yml                 # All configuration
│   │   └── static/index.html               # Dashboard (Bootstrap + Chart.js + WebSocket)
│   ├── Dockerfile
│   └── pom.xml
├── backend-server/                         # Sample backend (Spring Boot + Actuator)
│   ├── src/main/java/.../
│   │   ├── BackendServerApplication.java
│   │   └── controller/BackendController.java
│   ├── Dockerfile
│   └── pom.xml
├── docker-compose.yml                      # One-command startup (3 backends + LB)
├── start-local.bat                         # Local (no-Docker) Windows runner
└── README.md
```

---

## Tech Stack

| Technology | Version | Purpose |
|-----------|---------|---------|
| Java | 21 (LTS) | Language |
| Spring Boot | 3.3.5 | Framework, embedded Tomcat |
| Spring WebSocket | 3.3.5 | STOMP/SockJS for real-time dashboard |
| Resilience4j | 2.2.0 | Circuit breaker state machine |
| SpringDoc OpenAPI | 2.6.0 | Swagger UI for API docs |
| Bootstrap | 5.3.3 (CDN) | Dashboard styling |
| Chart.js | 4.4.4 (CDN) | Real-time charts |
| SockJS + STOMP.js | CDN | WebSocket client |
| Docker + Compose | Latest | Containerization + orchestration |

---

## Documentation

| Document | Description |
|----------|-------------|
| [Swagger UI](http://localhost:8080/swagger-ui.html) | Interactive API documentation (available when the app is running) |
| `/v3/api-docs` | OpenAPI 3.0 JSON spec |
| `/actuator/health` | Spring Boot Actuator health endpoint |

---

## License

This project is open source and available under the [MIT License](LICENSE).
