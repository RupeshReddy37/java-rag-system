package com.rupesh.rag.indexing.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

class QdrantVectorIndexTest {

    @Test
    void rejectsExistingCollectionWithDifferentDimensions() throws Exception {
        HttpServer server = server(exchange -> respond(
                exchange,
                200,
                "{\"result\":{\"config\":{\"params\":{\"vectors\":{\"size\":1536}}}}}"));
        try {
            QdrantVectorIndex index = index(server);

            assertThatThrownBy(() -> index.ensureCollection("rag_chunks_v1", 3072))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("uses 1536 dimensions")
                    .hasMessageContaining("produces 3072");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void propagatesQdrantOutageInsteadOfAttemptingCollectionCreation() throws Exception {
        AtomicInteger putCount = new AtomicInteger();
        HttpServer server = server(exchange -> {
            if ("PUT".equals(exchange.getRequestMethod())) {
                putCount.incrementAndGet();
            }
            respond(exchange, 503, "{\"status\":\"unavailable\"}");
        });
        try {
            QdrantVectorIndex index = index(server);

            assertThatThrownBy(() -> index.ensureCollection("rag_chunks_v1", 3072))
                    .isInstanceOf(RestClientResponseException.class);
            assertThat(putCount).hasValue(0);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void createsMissingCollectionAndAllFilterIndexes() throws Exception {
        AtomicInteger collectionCreates = new AtomicInteger();
        AtomicInteger payloadIndexes = new AtomicInteger();
        HttpServer server = server(exchange -> {
            String path = exchange.getRequestURI().getPath();
            if ("GET".equals(exchange.getRequestMethod())) {
                respond(exchange, 404, "{}");
                return;
            }
            if (path.endsWith("/index")) {
                payloadIndexes.incrementAndGet();
            } else if ("PUT".equals(exchange.getRequestMethod())) {
                collectionCreates.incrementAndGet();
            }
            respond(exchange, 200, "{}");
        });
        try {
            index(server).ensureCollection("rag_chunks_v1", 3072);

            assertThat(collectionCreates).hasValue(1);
            assertThat(payloadIndexes).hasValue(8);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void deletingFromAMissingCollectionIsIdempotent() throws Exception {
        HttpServer server = server(exchange -> respond(exchange, 404, "{}"));
        try {
            index(server).deleteDocumentVersion("rag_chunks_v1", UUID.randomUUID());
        } finally {
            server.stop(0);
        }
    }

    private static QdrantVectorIndex index(HttpServer server) {
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        properties.getQdrant().setHost("localhost");
        properties.getQdrant().setPort(server.getAddress().getPort());
        return new QdrantVectorIndex(properties, RestClient.builder());
    }

    private static HttpServer server(ExchangeHandler handler) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/", exchange -> {
            try {
                handler.handle(exchange);
            } catch (Exception ex) {
                respond(exchange, 500, "{}");
            }
        });
        server.start();
        return server;
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] response = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, response.length);
        exchange.getResponseBody().write(response);
        exchange.close();
    }

    @FunctionalInterface
    private interface ExchangeHandler {
        void handle(HttpExchange exchange) throws Exception;
    }
}
