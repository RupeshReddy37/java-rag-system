package com.rupesh.rag.storage.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

class LocalDocumentStorageTest {

    @TempDir
    Path tempDir;

    @Test
    void storesOnlyInsideTenantRoot() throws Exception {
        LocalDocumentStorage storage = storage();

        var stored = storage.store("tenant-a", new MockMultipartFile(
                "file", "../policy.txt", "text/plain", "policy".getBytes()));

        Path storedPath = Path.of(stored.storagePath());
        assertThat(storedPath).startsWith(tempDir.resolve("documents").resolve("tenant-a"));
        assertThat(storedPath.getFileName().toString()).endsWith("_policy.txt");
    }

    @Test
    void rejectsTenantAndResolvedPathTraversal() throws Exception {
        LocalDocumentStorage storage = storage();

        assertThatThrownBy(() -> storage.store("../outside", new MockMultipartFile(
                "file", "policy.txt", "text/plain", "policy".getBytes())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("tenant");
        assertThatThrownBy(() -> storage.resolve(tempDir.resolve("outside.txt").toString()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("escapes");
    }

    @Test
    void storesAndDeletesTenantScopedArtifacts() throws Exception {
        LocalDocumentStorage storage = storage();
        Path source = Files.writeString(tempDir.resolve("staged.json"), "{\"ok\":true}");
        UUID documentId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();

        String artifactPath = storage.storeArtifact(
                "tenant-a", documentId, versionId, "PARSED_DOCUMENT", source);

        Path stored = Path.of(artifactPath);
        assertThat(stored).startsWith(tempDir.resolve("artifacts").resolve("tenant-a"));
        assertThat(Files.readString(stored)).isEqualTo("{\"ok\":true}");
        storage.deleteArtifact(artifactPath);
        assertThat(stored).doesNotExist();
    }

    private LocalDocumentStorage storage() throws Exception {
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        properties.getStorage().setBasePath(tempDir.resolve("documents").toString());
        properties.getStorage().setArtifactPath(tempDir.resolve("artifacts").toString());
        LocalDocumentStorage storage = new LocalDocumentStorage(properties);
        storage.init();
        return storage;
    }
}
