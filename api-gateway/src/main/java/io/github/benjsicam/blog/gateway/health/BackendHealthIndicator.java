package io.github.benjsicam.blog.gateway.health;

import java.util.concurrent.TimeUnit;

import io.grpc.Channel;
import io.grpc.StatusRuntimeException;
import io.grpc.health.v1.HealthCheckRequest;
import io.grpc.health.v1.HealthCheckResponse;
import io.grpc.health.v1.HealthGrpc;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;

/**
 * Whether a microservice is ready: it answers the standard gRPC health check (grpc.health.v1 Check) with SERVING, in
 * time. The readiness probe (/readyz) asks every backend but search-svc, which only search needs.
 */
public class BackendHealthIndicator implements HealthIndicator {

    private static final Logger log = LoggerFactory.getLogger(BackendHealthIndicator.class);

    private static final long TIMEOUT_MS = 3000;

    private final String name;

    private final HealthGrpc.HealthBlockingStub health;

    public BackendHealthIndicator(String name, Channel channel) {
        this.name = name;
        this.health = HealthGrpc.newBlockingStub(channel);
    }

    @Override
    public Health health() {
        try {
            HealthCheckResponse response = health.withDeadlineAfter(TIMEOUT_MS, TimeUnit.MILLISECONDS)
                    .check(HealthCheckRequest.newBuilder().setService("").build());
            if (response.getStatus() == HealthCheckResponse.ServingStatus.SERVING) {
                return Health.up().build();
            }
            // Probes are not logged: a gateway that is not ready says why here
            log.atWarn().addKeyValue("backend", name).log("Not ready: {} is {}", name, response.getStatus());
            return Health.down().withDetail("status", response.getStatus().name()).build();
        } catch (StatusRuntimeException e) {
            log.atWarn().addKeyValue("backend", name).log("Not ready: {} is unreachable ({})", name,
                    e.getStatus().getCode());
            return Health.down().withDetail("status", "UNREACHABLE").build();
        }
    }
}
