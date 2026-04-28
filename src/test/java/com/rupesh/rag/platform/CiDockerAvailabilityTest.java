package com.rupesh.rag.platform;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.testcontainers.DockerClientFactory;

class CiDockerAvailabilityTest {

    @Test
    void dockerIsMandatoryInContinuousIntegration() {
        if (!"true".equalsIgnoreCase(System.getenv("CI"))) {
            return;
        }
        assertThat(DockerClientFactory.instance().isDockerAvailable())
                .as("Docker-backed PostgreSQL and Qdrant tests are mandatory in CI")
                .isTrue();
    }
}
