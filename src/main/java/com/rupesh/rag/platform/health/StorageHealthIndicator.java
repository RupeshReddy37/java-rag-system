package com.rupesh.rag.platform.health;

import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

@Component("documentStorage")
public class StorageHealthIndicator implements HealthIndicator {

    private final EnterpriseRagProperties properties;

    public StorageHealthIndicator(EnterpriseRagProperties properties) {
        this.properties = properties;
    }

    @Override
    public Health health() {
        Path basePath = Path.of(properties.getStorage().getBasePath()).toAbsolutePath().normalize();
        Path artifactPath = Path.of(properties.getStorage().getArtifactPath()).toAbsolutePath().normalize();
        try {
            Files.createDirectories(basePath);
            Files.createDirectories(artifactPath);
            boolean baseWritable = Files.isWritable(basePath);
            boolean artifactWritable = Files.isWritable(artifactPath);
            if (baseWritable && artifactWritable) {
                return Health.up()
                        .withDetail("basePath", basePath.toString())
                        .withDetail("artifactPath", artifactPath.toString())
                        .build();
            }
            return Health.down()
                    .withDetail("basePath", basePath.toString())
                    .withDetail("artifactPath", artifactPath.toString())
                    .withDetail("baseWritable", baseWritable)
                    .withDetail("artifactWritable", artifactWritable)
                    .build();
        } catch (Exception ex) {
            return Health.down(ex)
                    .withDetail("basePath", basePath.toString())
                    .withDetail("artifactPath", artifactPath.toString())
                    .build();
        }
    }
}
