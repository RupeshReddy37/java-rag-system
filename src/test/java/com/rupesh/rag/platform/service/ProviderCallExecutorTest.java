package com.rupesh.rag.platform.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.net.ConnectException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;

class ProviderCallExecutorTest {

    @Test
    void retriesTransientDeterministicCallWithinBound() {
        EnterpriseRagProperties properties = properties();
        ProviderCallExecutor executor = executor(properties);
        AtomicInteger calls = new AtomicInteger();

        String result = executor.execute("embedding", true, () -> {
            if (calls.incrementAndGet() < 3) {
                throw new ResourceAccessException("timeout", new ConnectException("refused"));
            }
            return "ok";
        });

        assertThat(result).isEqualTo("ok");
        assertThat(calls).hasValue(3);
    }

    @Test
    void nonRetryableGenerationCallUsesSingleAttempt() {
        EnterpriseRagProperties properties = properties();
        ProviderCallExecutor executor = executor(properties);
        AtomicInteger calls = new AtomicInteger();

        assertThatThrownBy(() -> executor.execute("chat", false, () -> {
                    calls.incrementAndGet();
                    throw new ResourceAccessException("timeout", new ConnectException("refused"));
                }))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("1 attempt");
        assertThat(calls).hasValue(1);
    }

    @Test
    void opensCircuitAfterConfiguredTransientFailureThreshold() {
        EnterpriseRagProperties properties = properties();
        properties.getResilience().setCircuitFailureThreshold(1);
        ProviderCallExecutor executor = executor(properties);
        AtomicInteger calls = new AtomicInteger();

        assertThatThrownBy(() -> executor.execute("reranker", true, () -> {
                    calls.incrementAndGet();
                    throw new ResourceAccessException("timeout", new ConnectException("refused"));
                }))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> executor.execute("reranker", true, () -> {
                    calls.incrementAndGet();
                    return "unexpected";
                }))
                .hasMessageContaining("circuit is open");
        assertThat(calls).hasValue(1);
    }

    @Test
    void rejectsCallsBeyondProviderBulkheadCapacity() throws Exception {
        EnterpriseRagProperties properties = properties();
        properties.getResilience().setProviderBulkheadMaxConcurrentCalls(1);
        properties.getResilience().setProviderBulkheadAcquireTimeoutMs(1);
        ProviderCallExecutor executor = executor(properties);
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CompletableFuture<String> first = CompletableFuture.supplyAsync(() -> executor.execute("chat", false, () -> {
            entered.countDown();
            try {
                release.await();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(ex);
            }
            return "ok";
        }));
        entered.await();

        assertThatThrownBy(() -> executor.execute("chat", false, () -> "overflow"))
                .hasMessageContaining("bulkhead is full");

        release.countDown();
        assertThat(first.get()).isEqualTo("ok");
    }

    private static EnterpriseRagProperties properties() {
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        properties.getResilience().setMaxAttempts(3);
        properties.getResilience().setInitialBackoffMs(1);
        properties.getResilience().setMaxBackoffMs(1);
        properties.getResilience().setCircuitFailureThreshold(5);
        return properties;
    }

    private static ProviderCallExecutor executor(EnterpriseRagProperties properties) {
        return new ProviderCallExecutor(
                properties,
                new PlatformMetricsRecorder(new SimpleMeterRegistry()));
    }
}
