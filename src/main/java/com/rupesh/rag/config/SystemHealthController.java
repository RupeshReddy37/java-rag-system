package com.rupesh.rag.config;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/system")
public class SystemHealthController {

    private final RequestMappingHandlerMapping handlerMapping;

    public SystemHealthController(
            @Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping handlerMapping) {
        this.handlerMapping = handlerMapping;
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        boolean springdocClass = isClassPresent("org.springdoc.webmvc.api.OpenApiWebMvcResource");
        var apiDocPaths = handlerMapping.getHandlerMethods().keySet().stream()
                .flatMap(m -> m.getPatternValues().stream())
                .filter(p -> p.contains("api-docs") || p.contains("swagger-ui"))
                .sorted()
                .collect(Collectors.toList());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", springdocClass && !apiDocPaths.isEmpty() ? "OK" : "DEGRADED");
        body.put("springdocOnClasspath", springdocClass);
        body.put("openapiPathsRegistered", apiDocPaths);
        body.put("hint", springdocClass
                ? "OpenAPI should be available"
                : "Reload Java project (Maven) — springdoc missing from runtime classpath");
        return body;
    }

    private static boolean isClassPresent(String className) {
        try {
            Class.forName(className);
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }
}
