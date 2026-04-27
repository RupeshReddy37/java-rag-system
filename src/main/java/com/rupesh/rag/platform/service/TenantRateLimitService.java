package com.rupesh.rag.platform.service;

import com.rupesh.rag.common.exception.RateLimitExceededException;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import java.time.Clock;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class TenantRateLimitService {

    public enum Operation {
        QUERY,
        WRITE
    }

    private static final long WINDOW_MILLIS = 60_000L;

    private final EnterpriseRagProperties properties;
    private final Clock clock;
    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();

    @Autowired
    public TenantRateLimitService(EnterpriseRagProperties properties) {
        this(properties, Clock.systemUTC());
    }

    TenantRateLimitService(EnterpriseRagProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    public void acquire(String tenantId, Operation operation) {
        if (!properties.getRateLimit().isEnabled()) {
            return;
        }
        if (tenantId == null || tenantId.isBlank()) {
            throw new IllegalArgumentException("tenantId must not be blank");
        }
        int limit = operation == Operation.QUERY
                ? properties.getRateLimit().getQueryRequestsPerMinute()
                : properties.getRateLimit().getWriteRequestsPerMinute();
        if (limit < 1) {
            throw new IllegalStateException("Rate limit must be positive for " + operation);
        }

        long now = clock.millis();
        String key = tenantId + ':' + operation;
        Window current = windows.compute(key, (ignored, existing) -> {
            if (existing == null || now >= existing.resetAtEpochMs()) {
                return new Window(1, now + WINDOW_MILLIS);
            }
            return new Window(existing.count() + 1, existing.resetAtEpochMs());
        });
        if (current.count() > limit) {
            long retryAfterSeconds = Math.max(1, (current.resetAtEpochMs() - now + 999) / 1_000);
            throw new RateLimitExceededException(
                    "Rate limit exceeded for tenant " + tenantId + " and operation " + operation,
                    retryAfterSeconds);
        }
    }

    @Scheduled(fixedDelay = 300_000, initialDelay = 300_000)
    void removeExpiredWindows() {
        long now = clock.millis();
        windows.entrySet().removeIf(entry -> now >= entry.getValue().resetAtEpochMs());
    }

    private record Window(int count, long resetAtEpochMs) {
    }
}
