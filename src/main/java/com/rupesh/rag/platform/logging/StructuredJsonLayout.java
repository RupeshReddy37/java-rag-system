package com.rupesh.rag.platform.logging;

import ch.qos.logback.classic.pattern.ThrowableProxyConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.LayoutBase;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

public class StructuredJsonLayout extends LayoutBase<ILoggingEvent> {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ThrowableProxyConverter throwableConverter = new ThrowableProxyConverter();
    private boolean includeStacktrace = true;

    public StructuredJsonLayout() {
        throwableConverter.start();
    }

    public void setIncludeStacktrace(boolean includeStacktrace) {
        this.includeStacktrace = includeStacktrace;
    }

    @Override
    public String doLayout(ILoggingEvent event) {
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("timestamp", Instant.ofEpochMilli(event.getTimeStamp()).toString());
            payload.put("level", event.getLevel().toString());
            payload.put("logger", event.getLoggerName());
            payload.put("thread", event.getThreadName());
            payload.put("message", event.getFormattedMessage());
            copyMdcValue(event, payload, "traceId");
            copyMdcValue(event, payload, "spanId");
            copyMdcValue(event, payload, RequestCorrelationFilter.REQUEST_ID_KEY);
            copyMdcValue(event, payload, RequestCorrelationFilter.HTTP_METHOD_KEY);
            copyMdcValue(event, payload, RequestCorrelationFilter.REQUEST_PATH_KEY);
            copyMdcValue(event, payload, RequestCorrelationFilter.TENANT_ID_KEY);
            copyMdcValue(event, payload, RequestCorrelationFilter.PRINCIPAL_KEY);
            if (event.getThrowableProxy() != null) {
                payload.put("exceptionType", event.getThrowableProxy().getClassName());
                payload.put("exceptionMessage", event.getThrowableProxy().getMessage());
                if (includeStacktrace) {
                    payload.put("stacktrace", throwableConverter.convert(event));
                }
            }
            return objectMapper.writeValueAsString(payload) + System.lineSeparator();
        } catch (Exception ex) {
            return "{\"level\":\"ERROR\",\"logger\":\"StructuredJsonLayout\",\"message\":\"Failed to serialize log event\",\"exceptionType\":\""
                    + ex.getClass().getName()
                    + "\"}"
                    + System.lineSeparator();
        }
    }

    private void copyMdcValue(ILoggingEvent event, Map<String, Object> payload, String key) {
        String value = event.getMDCPropertyMap().get(key);
        if (value != null && !value.isBlank()) {
            payload.put(key, value);
        }
    }
}
