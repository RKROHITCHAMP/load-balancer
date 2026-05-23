package com.loadbalancer.core.session;

import com.loadbalancer.core.config.LoadBalancerConfig;
import com.loadbalancer.core.config.ServerPool;
import com.loadbalancer.core.model.BackendServer;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Implements cookie-based "same user → same backend" affinity.
 *
 * <p>On the first request the algorithm picks a server and this manager
 * stamps a {@code LB_SESSION} cookie carrying a UUID; the UUID maps to the
 * chosen server in an in-memory {@link ConcurrentHashMap}. Subsequent
 * requests with the same cookie bypass the algorithm and go directly to
 * the bound server — unless it has gone unhealthy or the TTL has elapsed,
 * in which case the binding is dropped and the algorithm picks again.
 *
 * <p>Disabled by default (toggle with
 * {@code PUT /api/config/sticky-session/{bool}}).
 */
@Component
public class StickySessionManager {

    private static final Logger log = LoggerFactory.getLogger(StickySessionManager.class);
    private final LoadBalancerConfig config;
    private final ServerPool serverPool;
    private final Map<String, SessionEntry> sessions = new ConcurrentHashMap<>();

    public StickySessionManager(LoadBalancerConfig config, ServerPool serverPool) {
        this.config = config;
        this.serverPool = serverPool;
    }

    public BackendServer getStickiedServer(HttpServletRequest request) {
        if (!config.getStickySession().isEnabled()) return null;

        String cookieValue = getCookieValue(request, config.getStickySession().getCookieName());
        if (cookieValue == null) return null;

        SessionEntry entry = sessions.get(cookieValue);
        if (entry == null || entry.isExpired(config.getStickySession().getTtlSeconds())) {
            sessions.remove(cookieValue);
            return null;
        }

        // Fall back to the algorithm if the bound server is no longer
        // healthy — never honour stickiness at the cost of routing to a
        // dead backend.
        BackendServer server = serverPool.getServerByName(entry.serverName);
        if (server != null && server.isHealthy()) {
            log.debug("[STICKY] Routing to stickied server {} for session {}", server.getName(), cookieValue);
            return server;
        }

        sessions.remove(cookieValue);
        return null;
    }

    public void setStickiedServer(HttpServletResponse response, BackendServer server) {
        if (!config.getStickySession().isEnabled()) return;

        String sessionId = java.util.UUID.randomUUID().toString();
        sessions.put(sessionId, new SessionEntry(server.getName()));

        Cookie cookie = new Cookie(config.getStickySession().getCookieName(), sessionId);
        cookie.setPath("/");
        cookie.setMaxAge(config.getStickySession().getTtlSeconds());
        cookie.setHttpOnly(true);
        response.addCookie(cookie);

        log.debug("[STICKY] Created session {} -> {}", sessionId, server.getName());
    }

    private String getCookieValue(HttpServletRequest request, String name) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) return null;
        for (Cookie cookie : cookies) {
            if (name.equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }

    public int getActiveSessions() {
        return sessions.size();
    }

    private static class SessionEntry {
        final String serverName;
        final long createdAt;

        SessionEntry(String serverName) {
            this.serverName = serverName;
            this.createdAt = System.currentTimeMillis();
        }

        boolean isExpired(int ttlSeconds) {
            return System.currentTimeMillis() - createdAt > ttlSeconds * 1000L;
        }
    }
}
