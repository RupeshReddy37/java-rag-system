package com.rupesh.rag.storage.service;

import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import com.rupesh.rag.storage.spi.DocumentStorage;
import jakarta.annotation.PostConstruct;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.web.multipart.MultipartFile;

public class LocalDocumentStorage implements DocumentStorage {

    private static final Pattern SAFE_TENANT = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,127}");

    private final EnterpriseRagProperties properties;
    private Path basePath;
    private Path artifactBasePath;

    public LocalDocumentStorage(EnterpriseRagProperties properties) {
        this.properties = properties;
    }

    @PostConstruct
    void init() throws IOException {
        basePath = Path.of(properties.getStorage().getBasePath()).toAbsolutePath().normalize();
        artifactBasePath = Path.of(properties.getStorage().getArtifactPath()).toAbsolutePath().normalize();
        Files.createDirectories(basePath);
        Files.createDirectories(artifactBasePath);
    }

    @Override
    public StoredDocument store(String tenantId, MultipartFile file) throws IOException {
        if (tenantId == null || !SAFE_TENANT.matcher(tenantId).matches()) {
            throw new IllegalArgumentException("Invalid tenant identifier");
        }
        Path tenantPath = basePath.resolve(tenantId).normalize();
        requireUnderBasePath(tenantPath);
        Files.createDirectories(tenantPath);
        String originalFilename = file.getOriginalFilename();
        String safeFilename = originalFilename == null || originalFilename.isBlank()
                ? "document.bin"
                : Path.of(originalFilename).getFileName().toString();
        String storedName = UUID.randomUUID() + "_" + safeFilename;
        Path destination = tenantPath.resolve(storedName).normalize();
        requireUnderBasePath(destination);
        try (var inputStream = file.getInputStream()) {
            Files.copy(inputStream, destination, StandardCopyOption.REPLACE_EXISTING);
        }
        return new StoredDocument(destination.toString(), Files.size(destination));
    }

    @Override
    public Path resolve(String storagePath) {
        if (storagePath == null || storagePath.isBlank()) {
            throw new IllegalArgumentException("Storage path must not be blank");
        }
        Path resolved = Path.of(storagePath).toAbsolutePath().normalize();
        requireUnderBasePath(resolved);
        return resolved;
    }

    @Override
    public void delete(String storagePath) {
        Path resolved = resolve(storagePath);
        try {
            Files.deleteIfExists(resolved);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to delete stored document", ex);
        }
    }

    @Override
    public String storeArtifact(
            String tenantId,
            UUID documentId,
            UUID documentVersionId,
            String artifactType,
            Path source) throws IOException {
        validateTenant(tenantId);
        String safeType = safeArtifactType(artifactType);
        Path destination = artifactBasePath
                .resolve(tenantId)
                .resolve(documentId.toString())
                .resolve(documentVersionId.toString())
                .resolve(safeType + ".json")
                .normalize();
        requireUnderArtifactBasePath(destination);
        Files.createDirectories(destination.getParent());
        Files.copy(source, destination, StandardCopyOption.REPLACE_EXISTING);
        return destination.toString();
    }

    @Override
    public void deleteArtifact(String artifactPath) {
        if (artifactPath == null || artifactPath.isBlank()) {
            return;
        }
        Path target = Path.of(artifactPath).toAbsolutePath().normalize();
        requireUnderArtifactBasePath(target);
        try {
            Files.deleteIfExists(target);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to delete extraction artifact", ex);
        }
    }

    private void requireUnderBasePath(Path path) {
        if (!path.startsWith(basePath)) {
            throw new IllegalArgumentException("Storage path escapes configured base path");
        }
    }

    private void requireUnderArtifactBasePath(Path path) {
        if (!path.startsWith(artifactBasePath)) {
            throw new IllegalArgumentException("Artifact path escapes configured artifact base path");
        }
    }

    private static String safeArtifactType(String artifactType) {
        if (artifactType == null || !artifactType.matches("[A-Za-z0-9_-]{1,128}")) {
            throw new IllegalArgumentException("Invalid artifact type");
        }
        return artifactType.toLowerCase(java.util.Locale.ROOT);
    }

    private static void validateTenant(String tenantId) {
        if (tenantId == null || !SAFE_TENANT.matcher(tenantId).matches()) {
            throw new IllegalArgumentException("Invalid tenant identifier");
        }
    }
}
