package com.rupesh.rag.storage.config;

import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import com.rupesh.rag.storage.service.LocalDocumentStorage;
import com.rupesh.rag.storage.service.S3DocumentStorage;
import com.rupesh.rag.storage.spi.DocumentStorage;
import java.net.URI;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;

@Configuration
public class DocumentStorageConfiguration {

    @Bean
    @ConditionalOnMissingBean(DocumentStorage.class)
    @ConditionalOnProperty(prefix = "enterprise.rag.storage", name = "provider", havingValue = "local", matchIfMissing = true)
    DocumentStorage localDocumentStorage(EnterpriseRagProperties properties) {
        return new LocalDocumentStorage(properties);
    }

    @Bean
    @ConditionalOnMissingBean(DocumentStorage.class)
    @ConditionalOnProperty(prefix = "enterprise.rag.storage", name = "provider", havingValue = "s3")
    DocumentStorage s3DocumentStorage(EnterpriseRagProperties properties, S3Client s3Client) {
        return new S3DocumentStorage(properties, s3Client);
    }

    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean
    @ConditionalOnProperty(prefix = "enterprise.rag.storage", name = "provider", havingValue = "s3")
    S3Client s3Client(EnterpriseRagProperties properties) {
        EnterpriseRagProperties.Storage storage = properties.getStorage();
        var builder = S3Client.builder()
                .region(Region.of(storage.getS3Region()))
                .serviceConfiguration(S3Configuration.builder()
                        .pathStyleAccessEnabled(storage.isS3PathStyleAccess())
                        .build());

        if (StringUtils.hasText(storage.getS3Endpoint())) {
            builder.endpointOverride(URI.create(storage.getS3Endpoint()));
        }

        if (StringUtils.hasText(storage.getS3AccessKey()) && StringUtils.hasText(storage.getS3SecretKey())) {
            builder.credentialsProvider(StaticCredentialsProvider.create(
                    AwsBasicCredentials.create(storage.getS3AccessKey(), storage.getS3SecretKey())));
        } else {
            builder.credentialsProvider(DefaultCredentialsProvider.builder().build());
        }

        return builder.build();
    }
}
