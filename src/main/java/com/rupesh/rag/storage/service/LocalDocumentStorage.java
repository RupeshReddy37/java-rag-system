package com.rupesh.rag.storage.service;

import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import com.rupesh.rag.storage.spi.DocumentStorage;
import jakarta.annotation.PostConstruct;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;
import org.springframework.web.multipart.MultipartFile;

public class LocalDocumentStorage implements DocumentStorage {

    private final EnterpriseRagProperties properties;
    private Path basePath;

    public LocalDocumentStorage(EnterpriseRagProperties properties) {
        this.properties = properties;
    }

    @PostConstruct
    void init() throws IOException {
        basePath = Path.of(properties.getStorage().getBasePath()).toAbsolutePath().normalize();
        Files.createDirectories(basePath);
        Files.createDirectories(Path.of(properties.getStorage().getArtifactPath()).toAbsolutePath().normalize());
    }

    @Override
    public StoredDocument store(String tenantId, MultipartFile file) throws IOException {
        Path tenantPath = basePath.resolve(tenantId).normalize();
        Files.createDirectories(tenantPath);
        String storedName = UUID.randomUUID() + "_" + file.getOriginalFilename();
        Path destination = tenantPath.resolve(storedName).normalize();
        Files.copy(file.getInputStream(), destination, StandardCopyOption.REPLACE_EXISTING);
        return new StoredDocument(destination.toString(), Files.size(destination));
    }

    @Override
    public Path resolve(String storagePath) {
        return Path.of(storagePath).toAbsolutePath().normalize();
    }
}
