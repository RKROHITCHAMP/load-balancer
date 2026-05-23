package com.loadbalancer.core.controller;

import com.loadbalancer.core.proxy.ProxyHandler;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * HTTP entry point for proxied traffic.
 *
 * <pre>
 * ┌─ WHAT IS A "CONTROLLER" IN SPRING? ──────────────────────────────┐
 * │                                                                  │
 * │  A controller is a class that handles incoming HTTP requests.    │
 * │  @RestController tells Spring:                                   │
 * │    "For each @RequestMapping / @GetMapping / @PostMapping etc.   │
 * │     method here, expose it as an HTTP endpoint and serialize     │
 * │     the return value to JSON."                                   │
 * │                                                                  │
 * │  This controller has ONE method that catches any URL starting    │
 * │  with /proxy/ and any HTTP verb (GET, POST, PUT, DELETE, ...).   │
 * │  It does ZERO logic — it just hands the raw request to           │
 * │  ProxyHandler.                                                   │
 * │                                                                  │
 * │  WHY SPLIT controller from handler?                              │
 * │   • The controller knows HTTP details (servlet API).             │
 * │   • The handler knows the load-balancing logic.                  │
 * │  Keeping them separate makes the handler easy to unit-test       │
 * │  without spinning up the web stack.                              │
 * │                                                                  │
 * └──────────────────────────────────────────────────────────────────┘
 * </pre>
 */
@RestController
public class ProxyController {

    private final ProxyHandler proxyHandler;

    public ProxyController(ProxyHandler proxyHandler) {
        this.proxyHandler = proxyHandler;
    }

    @RequestMapping("/proxy/**")
    public ResponseEntity<String> proxyRequest(HttpServletRequest request,
                                                HttpServletResponse response,
                                                @RequestBody(required = false) String body) {
        return proxyHandler.handleRequest(request, response, body);
    }
}
