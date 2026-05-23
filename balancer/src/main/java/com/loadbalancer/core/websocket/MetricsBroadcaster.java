package com.loadbalancer.core.websocket;

import com.loadbalancer.core.algorithm.AlgorithmFactory;
import com.loadbalancer.core.metrics.MetricsCollector;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Pushes a fresh metrics snapshot to every dashboard client once per second.
 *
 * <p>Subscribers on {@code /topic/metrics} receive a JSON payload built
 * from {@link MetricsCollector#getSnapshot()} plus the currently selected
 * algorithm and a server-side timestamp. The 1-second cadence is the
 * source of the dashboard's smooth real-time updates.
 */
@Component
public class MetricsBroadcaster {

    private final SimpMessagingTemplate messagingTemplate;
    private final MetricsCollector metricsCollector;
    private final AlgorithmFactory algorithmFactory;

    public MetricsBroadcaster(SimpMessagingTemplate messagingTemplate,
                               MetricsCollector metricsCollector,
                               AlgorithmFactory algorithmFactory) {
        this.messagingTemplate = messagingTemplate;
        this.metricsCollector = metricsCollector;
        this.algorithmFactory = algorithmFactory;
    }

    @Scheduled(fixedRate = 1000)
    public void broadcastMetrics() {
        Map<String, Object> stats = metricsCollector.getSnapshot();
        stats.put("algorithm", algorithmFactory.getCurrentType().name());
        stats.put("timestamp", System.currentTimeMillis());
        messagingTemplate.convertAndSend("/topic/metrics", stats);
    }
}
