package com.rupesh.rag.platform.health;

import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;

@Component("documentStorage")
public class StorageHealthIndicator implements HealthIndicator {

    private final EnterpriseRagProperties properties;
    private final ObjectProvider<S3Client> s3ClientProvider;

    @Autowired
    public StorageHealthIndicator(
            EnterpriseRagProperties properties,
            ObjectProvider<S3Client> s3ClientProvider) {
        this.properties = properties;
        this.s3ClientProvider = s3ClientProvider;
    }

    StorageHealthIndicator(EnterpriseRagProperties properties) {
        this.properties = properties;
        this.s3ClientProvider = null;
    }

    @Override
    public Health health() {
        Path artifactPath = Path.of(properties.getStorage().getArtifactPath()).toAbsolutePath().normalize();
        if ("s3".equalsIgnoreCase(properties.getStorage().getProvider())) {
            return s3Health(artifactPath);
        }
        Path basePath = Path.of(properties.getStorage().getBasePath()).toAbsolutePath().normalize();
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

    private Health s3Health(Path artifactPath) {
        Path cachePath = Path.of(properties.getStorage().getS3ResolveCachePath()).toAbsolutePath().normalize();
        String bucket = properties.getStorage().getS3Bucket();
        try {
            Files.createDirectories(artifactPath);
            Files.createDirectories(cachePath);
            S3Client s3Client = s3ClientProvider == null ? null : s3ClientProvider.getIfAvailable();
            if (s3Client == null || bucket == null || bucket.isBlank()) {
                return Health.down()
                        .withDetail("provider", "s3")
                        .withDetail("reason", "S3 client or bucket is not configured")
                        .build();
            }
            s3Client.headBucket(HeadBucketRequest.builder().bucket(bucket).build());
            if (!Files.isWritable(artifactPath) || !Files.isWritable(cachePath)) {
                return Health.down()
                        .withDetail("provider", "s3")
                        .withDetail("bucket", bucket)
                        .withDetail("artifactWritable", Files.isWritable(artifactPath))
                        .withDetail("cacheWritable", Files.isWritable(cachePath))
                        .build();
            }
            return Health.up()
                    .withDetail("provider", "s3")
                    .withDetail("bucket", bucket)
                    .build();
        } catch (Exception ex) {
            return Health.down(ex)
                    .withDetail("provider", "s3")
                    .withDetail("bucket", bucket == null ? "" : bucket)
                    .build();
        }
    }

}
