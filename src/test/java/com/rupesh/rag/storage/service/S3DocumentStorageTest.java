package com.rupesh.rag.storage.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.http.AbortableInputStream;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

class S3DocumentStorageTest {

    @TempDir
    Path tempDir;

    @Test
    void storeUploadsToConfiguredBucketAndResolveDownloadsToCache() throws Exception {
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        properties.getStorage().setProvider("s3");
        properties.getStorage().setS3Bucket("rag-docs");
        properties.getStorage().setS3KeyPrefix("tenant-docs");
        properties.getStorage().setS3ResolveCachePath(tempDir.resolve("cache").toString());
        properties.getStorage().setArtifactPath(tempDir.resolve("artifacts").toString());

        S3Client s3Client = org.mockito.Mockito.mock(S3Client.class);
        byte[] payload = "enterprise-rag".getBytes();
        ResponseInputStream<GetObjectResponse> responseStream = new ResponseInputStream<>(
                GetObjectResponse.builder().build(),
                AbortableInputStream.create(new ByteArrayInputStream(payload)));
        when(s3Client.getObject(any(software.amazon.awssdk.services.s3.model.GetObjectRequest.class)))
                .thenReturn(responseStream);

        S3DocumentStorage storage = new S3DocumentStorage(properties, s3Client);
        storage.init();

        MockMultipartFile multipartFile = new MockMultipartFile(
                "file",
                "design.txt",
                "text/plain",
                payload);

        var stored = storage.store("tenant-a", multipartFile);

        assertThat(stored.storagePath()).startsWith("s3://rag-docs/tenant-docs/tenant-a/");
        verify(s3Client).putObject(any(PutObjectRequest.class), any(software.amazon.awssdk.core.sync.RequestBody.class));

        Path resolved = storage.resolve(stored.storagePath());

        assertThat(Files.readString(resolved)).isEqualTo("enterprise-rag");
        assertThat(resolved).startsWith(tempDir.resolve("cache"));
        Path secondResolve = storage.resolve(stored.storagePath());
        assertThat(secondResolve).isEqualTo(resolved);
        verify(s3Client).getObject(any(software.amazon.awssdk.services.s3.model.GetObjectRequest.class));
    }
}
