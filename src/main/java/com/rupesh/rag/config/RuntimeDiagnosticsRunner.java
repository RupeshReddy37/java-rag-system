package com.rupesh.rag.config;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.stream.Collectors;

// #region agent log
@Component
public class RuntimeDiagnosticsRunner implements ApplicationRunner {

    private static final Path LOG = Path.of("debug-60a2aa.log");

    private final ApplicationContext applicationContext;

    public RuntimeDiagnosticsRunner(ApplicationContext applicationContext) {
        this.applicationContext = applicationContext;
    }

    @Override
    public void run(ApplicationArguments args) {
        boolean springdocOnClasspath = isClassPresent(
                "org.springdoc.webmvc.api.OpenApiWebMvcResource");
        RequestMappingHandlerMapping requestMappingHandlerMapping =
                applicationContext.getBean("requestMappingHandlerMapping", RequestMappingHandlerMapping.class);
        long mappingCount = requestMappingHandlerMapping
                .getHandlerMethods()
                .keySet()
                .stream()
                .filter(m -> m.getPatternValues().stream().anyMatch(p -> p.contains("api-docs")))
                .count();

        log("H1", "RuntimeDiagnosticsRunner", "startup classpath check", java.util.Map.of(
                "springdocClassPresent", springdocOnClasspath,
                "apiDocsMappings", mappingCount,
                "javaVersion", System.getProperty("java.version")));
    }

    private static boolean isClassPresent(String className) {
        try {
            Class.forName(className);
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    static void log(String hypothesisId, String location, String message, java.util.Map<String, Object> data) {
        try {
            String dataJson = data.entrySet().stream()
                    .map(e -> "\"" + e.getKey() + "\":" + (e.getValue() instanceof String s
                            ? "\"" + s.replace("\"", "\\\"") + "\""
                            : e.getValue()))
                    .collect(Collectors.joining(","));
            String line = String.format(
                    "{\"sessionId\":\"60a2aa\",\"hypothesisId\":\"%s\",\"location\":\"%s\",\"message\":\"%s\",\"data\":{%s},\"timestamp\":%d}%n",
                    hypothesisId, location, message, dataJson, System.currentTimeMillis());
            Files.writeString(LOG, line, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Exception ignored) {
            // debug-only
        }
    }
    // #endregion
}
