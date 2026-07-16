package com.rupesh.rag.platform.health;

import static org.assertj.core.api.Assertions.assertThat;

import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class StorageHealthIndicatorTest {

    @Test
    void reportsUpWhenStoragePathsAreWritable() throws Exception {
        Path basePath = Files.createTempDirectory("rag-storage-base");
        Path artifactPath = Files.createTempDirectory("rag-storage-artifacts");

        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        properties.getStorage().setBasePath(basePath.toString());
        properties.getStorage().setArtifactPath(artifactPath.toString());

        StorageHealthIndicator indicator = new StorageHealthIndicator(properties);

        assertThat(indicator.health().getStatus().getCode()).isEqualTo("UP");
    }
}
