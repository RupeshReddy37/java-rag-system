package com.rupesh.rag.storage.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.rupesh.rag.platform.config.EnterprisePlatformConfig;
import com.rupesh.rag.storage.service.LocalDocumentStorage;
import com.rupesh.rag.storage.service.S3DocumentStorage;
import com.rupesh.rag.storage.spi.DocumentStorage;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import software.amazon.awssdk.services.s3.S3Client;

class DocumentStorageConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(EnterprisePlatformConfig.class, DocumentStorageConfiguration.class);

    @Test
    void localStorageIsDefault() {
        contextRunner.run(context -> {
            assertThat(context).hasSingleBean(DocumentStorage.class);
            assertThat(context).hasSingleBean(LocalDocumentStorage.class);
            assertThat(context).doesNotHaveBean(S3DocumentStorage.class);
        });
    }

    @Test
    void s3StorageIsSelectedWhenConfigured() {
        contextRunner
                .withPropertyValues(
                        "enterprise.rag.storage.provider=s3",
                        "enterprise.rag.storage.s3-bucket=rag-docs",
                        "enterprise.rag.storage.s3-region=us-east-1")
                .withBean(S3Client.class, () -> org.mockito.Mockito.mock(S3Client.class))
                .run(context -> {
                    assertThat(context).hasSingleBean(DocumentStorage.class);
                    assertThat(context).hasSingleBean(S3DocumentStorage.class);
                    assertThat(context).doesNotHaveBean(LocalDocumentStorage.class);
                });
    }
}
