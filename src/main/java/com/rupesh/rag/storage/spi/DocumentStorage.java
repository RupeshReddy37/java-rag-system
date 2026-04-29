package com.rupesh.rag.storage.spi;

import java.io.IOException;
import java.nio.file.Path;
import java.util.UUID;
import org.springframework.web.multipart.MultipartFile;

public interface DocumentStorage {

    StoredDocument store(String tenantId, MultipartFile file) throws IOException;

    Path resolve(String storagePath);

    void delete(String storagePath);

    String storeArtifact(
            String tenantId,
            UUID documentId,
            UUID documentVersionId,
            String artifactType,
            Path source) throws IOException;

    void deleteArtifact(String artifactPath);

    record StoredDocument(String storagePath, long sizeBytes) {
    }
}
