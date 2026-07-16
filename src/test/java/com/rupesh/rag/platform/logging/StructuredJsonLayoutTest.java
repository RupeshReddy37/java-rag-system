package com.rupesh.rag.platform.logging;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.LoggingEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.junit.jupiter.api.Test;

class StructuredJsonLayoutTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void rendersStructuredJsonWithMdcFields() throws Exception {
        StructuredJsonLayout layout = new StructuredJsonLayout();
        layout.setContext(new LoggerContext());
        layout.start();

        LoggingEvent event = new LoggingEvent();
        event.setTimeStamp(1_720_000_000_000L);
        event.setLevel(Level.INFO);
        event.setLoggerName("com.rupesh.rag.TestLogger");
        event.setThreadName("main");
        event.setMessage("query completed");
        event.setMDCPropertyMap(Map.of(
                "requestId", "req-123",
                "tenantId", "tenant-a",
                "traceId", "trace-1",
                "spanId", "span-1",
                "httpMethod", "POST",
                "requestPath", "/api/query",
                "principal", "alice"));

        Map<String, Object> json = objectMapper.readValue(layout.doLayout(event), Map.class);

        assertThat(json).containsEntry("level", "INFO");
        assertThat(json).containsEntry("logger", "com.rupesh.rag.TestLogger");
        assertThat(json).containsEntry("message", "query completed");
        assertThat(json).containsEntry("requestId", "req-123");
        assertThat(json).containsEntry("tenantId", "tenant-a");
        assertThat(json).containsEntry("traceId", "trace-1");
        assertThat(json).containsEntry("spanId", "span-1");
        assertThat(json).containsEntry("httpMethod", "POST");
        assertThat(json).containsEntry("requestPath", "/api/query");
        assertThat(json).containsEntry("principal", "alice");
        assertThat(json).containsKey("timestamp");
    }
}
