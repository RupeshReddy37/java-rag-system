package com.rupesh.rag.platform.health;

import static org.assertj.core.api.Assertions.assertThat;

import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

class QdrantHealthIndicatorTest {

    @Test
    void reportsUpWhenQdrantCollectionsEndpointResponds() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/collections", this::handleCollections);
        server.start();
        try {
            EnterpriseRagProperties properties = new EnterpriseRagProperties();
            properties.getQdrant().setHost("localhost");
            properties.getQdrant().setPort(server.getAddress().getPort());

            QdrantHealthIndicator indicator = new QdrantHealthIndicator(properties, RestClient.builder());

            assertThat(indicator.health().getStatus().getCode()).isEqualTo("UP");
        } finally {
            server.stop(0);
        }
    }

    private void handleCollections(HttpExchange exchange) {
        try (OutputStream outputStream = exchange.getResponseBody()) {
            byte[] body = "{\"result\":{\"collections\":[]}}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            outputStream.write(body);
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
    }
}
