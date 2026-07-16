package com.rupesh.rag.indexing.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

class OllamaEmbeddingProviderTest {

    @Test
    void embedBatchSplitsRequestsByConfiguredBatchSize() throws Exception {
        List<String> requestBodies = new ArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/api/embed", exchange -> handleEmbeddingRequest(exchange, requestBodies, false));
        server.start();
        try {
            EnterpriseRagProperties properties = new EnterpriseRagProperties();
            properties.getModels().getOllama().setBaseUrl("http://localhost:" + server.getAddress().getPort());
            properties.getIngestion().setBatchSize(2);
            OllamaEmbeddingProvider provider = new OllamaEmbeddingProvider(properties, RestClient.builder());

            List<List<Float>> embeddings = provider.embedBatch(List.of("one", "two", "three"));

            assertThat(embeddings).hasSize(3);
            assertThat(requestBodies).hasSize(2);
            assertThat(requestBodies.getFirst()).contains("\"input\":[\"one\",\"two\"]");
            assertThat(requestBodies.get(1)).contains("\"input\":\"three\"");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void embedBatchFailsWhenProviderReturnsWrongEmbeddingCount() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/api/embed", exchange -> handleEmbeddingRequest(exchange, new ArrayList<>(), true));
        server.start();
        try {
            EnterpriseRagProperties properties = new EnterpriseRagProperties();
            properties.getModels().getOllama().setBaseUrl("http://localhost:" + server.getAddress().getPort());
            properties.getIngestion().setBatchSize(2);
            OllamaEmbeddingProvider provider = new OllamaEmbeddingProvider(properties, RestClient.builder());

            assertThatThrownBy(() -> provider.embedBatch(List.of("one", "two")))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("returned 1 embeddings for batch size 2");
        } finally {
            server.stop(0);
        }
    }

    private void handleEmbeddingRequest(HttpExchange exchange, List<String> requestBodies, boolean mismatch) {
        try (OutputStream outputStream = exchange.getResponseBody()) {
            String requestBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            requestBodies.add(requestBody);
            String body = mismatch
                    ? "{\"embeddings\":[[0.1,0.2]]}"
                    : requestBody.contains("\"input\":[")
                            ? "{\"embeddings\":[[0.1,0.2],[0.3,0.4]]}"
                            : "{\"embeddings\":[[0.5,0.6]]}";
            byte[] response = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            outputStream.write(response);
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
    }
}
