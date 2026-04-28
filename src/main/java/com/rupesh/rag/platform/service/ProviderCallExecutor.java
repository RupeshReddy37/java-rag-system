package com.rupesh.rag.platform.service;

import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;

@Service
public class ProviderCallExecutor {

    private final EnterpriseRagProperties properties;
    private final PlatformMetricsRecorder metricsRecorder;
    private final ConcurrentHashMap<String, CircuitState> circuits = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Semaphore> bulkheads = new ConcurrentHashMap<>();

    public ProviderCallExecutor(
            EnterpriseRagProperties properties,
            PlatformMetricsRecorder metricsRecorder) {
        this.properties = properties;
        this.metricsRecorder = metricsRecorder;
    }

    public <T> T execute(String provider, boolean retryable, Supplier<T> call) {
        if (provider == null || provider.isBlank()) {
            throw new IllegalArgumentException("provider must not be blank");
        }
        CircuitState circuit = circuits.computeIfAbsent(provider, ignored -> new CircuitState());
        long now = System.currentTimeMillis();
        if (circuit.isOpen(now)) {
            metricsRecorder.recordProviderCall(provider, "CIRCUIT_OPEN", 0, Duration.ZERO);
            throw new IllegalStateException("Provider circuit is open: " + provider);
        }

        Semaphore bulkhead = bulkheads.computeIfAbsent(provider, ignored -> new Semaphore(
                Math.max(1, properties.getResilience().getProviderBulkheadMaxConcurrentCalls()), true));
        if (!acquire(provider, bulkhead)) {
            throw new IllegalStateException("Provider bulkhead is full: " + provider);
        }

        try {
            Instant startedAt = Instant.now();
            int maxAttempts = retryable ? Math.max(1, properties.getResilience().getMaxAttempts()) : 1;
            for (int attempt = 1; attempt <= maxAttempts; attempt++) {
                try {
                    T result = call.get();
                    circuit.onSuccess();
                    metricsRecorder.recordProviderCall(
                            provider,
                            "SUCCESS",
                            attempt,
                            Duration.between(startedAt, Instant.now()));
                    return result;
                } catch (RuntimeException ex) {
                    if (!isTransient(ex)) {
                        metricsRecorder.recordProviderCall(
                                provider,
                                "NON_RETRYABLE_FAILURE",
                                attempt,
                                Duration.between(startedAt, Instant.now()));
                        throw ex;
                    }

                    circuit.onFailure(
                            Math.max(1, properties.getResilience().getCircuitFailureThreshold()),
                            Math.max(1, properties.getResilience().getCircuitOpenSeconds()));
                    if (attempt >= maxAttempts || circuit.isOpen(System.currentTimeMillis())) {
                        metricsRecorder.recordProviderCall(
                                provider,
                                "FAILURE",
                                attempt,
                                Duration.between(startedAt, Instant.now()));
                        throw new IllegalStateException(
                                "Provider request failed after " + attempt + " attempt(s): " + provider,
                                ex);
                    }
                    sleep(backoffMs(attempt));
                }
            }
            throw new IllegalStateException("Provider execution ended unexpectedly: " + provider);
        } finally {
            bulkhead.release();
        }
    }

    private boolean acquire(String provider, Semaphore bulkhead) {
        try {
            boolean acquired = bulkhead.tryAcquire(
                    Math.max(0L, properties.getResilience().getProviderBulkheadAcquireTimeoutMs()),
                    TimeUnit.MILLISECONDS);
            if (!acquired) {
                metricsRecorder.recordProviderCall(provider, "BULKHEAD_REJECTED", 0, Duration.ZERO);
            }
            return acquired;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Provider bulkhead wait interrupted: " + provider, ex);
        }
    }

    private boolean isTransient(RuntimeException ex) {
        if (ex instanceof ResourceAccessException) {
            return true;
        }
        if (ex instanceof RestClientResponseException responseException) {
            int status = responseException.getStatusCode().value();
            return status == 408 || status == 429 || status >= 500;
        }
        return false;
    }

    private long backoffMs(int attempt) {
        long initial = Math.max(1, properties.getResilience().getInitialBackoffMs());
        long maximum = Math.max(initial, properties.getResilience().getMaxBackoffMs());
        int shift = Math.min(20, Math.max(0, attempt - 1));
        long multiplier = 1L << shift;
        return Math.min(maximum, initial > Long.MAX_VALUE / multiplier ? maximum : initial * multiplier);
    }

    private void sleep(long delayMs) {
        try {
            Thread.sleep(delayMs);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Provider retry interrupted", ex);
        }
    }

    private static final class CircuitState {
        private final AtomicInteger consecutiveFailures = new AtomicInteger();
        private final AtomicLong openUntilEpochMs = new AtomicLong();

        private boolean isOpen(long nowEpochMs) {
            long openUntil = openUntilEpochMs.get();
            if (openUntil == 0 || nowEpochMs < openUntil) {
                return openUntil > nowEpochMs;
            }
            openUntilEpochMs.compareAndSet(openUntil, 0);
            consecutiveFailures.set(0);
            return false;
        }

        private void onSuccess() {
            consecutiveFailures.set(0);
            openUntilEpochMs.set(0);
        }

        private void onFailure(int threshold, int openSeconds) {
            if (consecutiveFailures.incrementAndGet() >= threshold) {
                openUntilEpochMs.set(System.currentTimeMillis() + Duration.ofSeconds(openSeconds).toMillis());
            }
        }
    }
}
