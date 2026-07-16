package com.rupesh.rag.storage.spi;

import java.io.IOException;
import java.nio.file.Path;
import org.springframework.web.multipart.MultipartFile;

public interface DocumentStorage {

    StoredDocument store(String tenantId, MultipartFile file) throws IOException;

    Path resolve(String storagePath);

    record StoredDocument(String storagePath, long sizeBytes) {
    }
}
