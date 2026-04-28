package com.rupesh.rag.platform.service;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rupesh.rag.common.exception.RateLimitExceededException;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class TenantRateLimitServiceTest {

    @Test
    void limitsEachTenantAndOperationInConstantTimeWindow() {
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        properties.getRateLimit().setQueryRequestsPerMinute(2);
        MutableClock clock = new MutableClock();
        TenantRateLimitService service = new TenantRateLimitService(properties, clock);

        service.acquire("tenant-a", TenantRateLimitService.Operation.QUERY);
        service.acquire("tenant-a", TenantRateLimitService.Operation.QUERY);

        assertThatThrownBy(() -> service.acquire("tenant-a", TenantRateLimitService.Operation.QUERY))
                .isInstanceOf(RateLimitExceededException.class)
                .extracting("retryAfterSeconds")
                .isEqualTo(60L);
        assertThatCode(() -> service.acquire("tenant-b", TenantRateLimitService.Operation.QUERY))
                .doesNotThrowAnyException();

        clock.advanceMillis(60_000);
        assertThatCode(() -> service.acquire("tenant-a", TenantRateLimitService.Operation.QUERY))
                .doesNotThrowAnyException();
    }

    private static final class MutableClock extends Clock {
        private long epochMillis;

        private void advanceMillis(long millis) {
            epochMillis += millis;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(epochMillis);
        }

        @Override
        public long millis() {
            return epochMillis;
        }
    }
}
