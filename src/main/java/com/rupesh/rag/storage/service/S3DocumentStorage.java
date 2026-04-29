package com.rupesh.rag.storage.service;

import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import com.rupesh.rag.storage.spi.DocumentStorage;
import jakarta.annotation.PostConstruct;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.ServerSideEncryption;

public class S3DocumentStorage implements DocumentStorage {

    private static final String S3_SCHEME = "s3://";
    private static final Pattern SAFE_TENANT = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,127}");

    private final EnterpriseRagProperties properties;
    private final S3Client s3Client;
    private Path cachePath;

    public S3DocumentStorage(EnterpriseRagProperties properties, S3Client s3Client) {
        this.properties = properties;
        this.s3Client = s3Client;
    }

    @PostConstruct
    void init() throws IOException {
        cachePath = Path.of(properties.getStorage().getS3ResolveCachePath()).toAbsolutePath().normalize();
        Files.createDirectories(cachePath);
        Files.createDirectories(Path.of(properties.getStorage().getArtifactPath()).toAbsolutePath().normalize());
    }

    @Override
    public StoredDocument store(String tenantId, MultipartFile file) throws IOException {
        String bucket = bucket();
        String key = buildObjectKey(tenantId, file.getOriginalFilename());
        PutObjectRequest request = encryptedPutRequest(bucket, key, file.getContentType());
        try (InputStream inputStream = file.getInputStream()) {
            s3Client.putObject(request, RequestBody.fromInputStream(inputStream, file.getSize()));
        }
        return new StoredDocument(S3_SCHEME + bucket + "/" + key, file.getSize());
    }

    @Override
    public Path resolve(String storagePath) {
        if (!StringUtils.hasText(storagePath) || !storagePath.startsWith(S3_SCHEME)) {
            throw new IllegalArgumentException("Unsupported S3 storage path: " + storagePath);
        }
        S3Location location = parse(storagePath);
        Path target = cachePath.resolve(UUID.nameUUIDFromBytes(storagePath.getBytes(StandardCharsets.UTF_8))
                        + "_" + fileName(location.key()))
                .normalize();
        if (Files.exists(target)) {
            return target;
        }
        try {
            Files.createDirectories(target.getParent());
            try (ResponseInputStream<GetObjectResponse> objectStream = s3Client.getObject(GetObjectRequest.builder()
                    .bucket(location.bucket())
                    .key(location.key())
                    .build())) {
                Files.copy(objectStream, target, StandardCopyOption.REPLACE_EXISTING);
            }
            return target;
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to materialize S3 object " + storagePath, ex);
        }
    }

    @Override
    public void delete(String storagePath) {
        if (!StringUtils.hasText(storagePath) || !storagePath.startsWith(S3_SCHEME)) {
            throw new IllegalArgumentException("Unsupported S3 storage path: " + storagePath);
        }
        S3Location location = parse(storagePath);
        s3Client.deleteObject(DeleteObjectRequest.builder()
                .bucket(location.bucket())
                .key(location.key())
                .build());
        if (cachePath != null) {
            Path cached = cachePath.resolve(UUID.nameUUIDFromBytes(storagePath.getBytes(StandardCharsets.UTF_8))
                            + "_" + fileName(location.key()))
                    .normalize();
            try {
                Files.deleteIfExists(cached);
            } catch (IOException ex) {
                throw new IllegalStateException("Deleted S3 object but failed to remove its local cache", ex);
            }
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
        if (artifactType == null || !artifactType.matches("[A-Za-z0-9_-]{1,128}")) {
            throw new IllegalArgumentException("Invalid artifact type");
        }
        String key = prefixedKey("artifacts/%s/%s/%s/%s.json".formatted(
                tenantId,
                documentId,
                documentVersionId,
                artifactType.toLowerCase(java.util.Locale.ROOT)));
        s3Client.putObject(
                encryptedPutRequest(bucket(), key, "application/json"),
                RequestBody.fromFile(source));
        return S3_SCHEME + bucket() + "/" + key;
    }

    @Override
    public void deleteArtifact(String artifactPath) {
        if (artifactPath == null || artifactPath.isBlank()) {
            return;
        }
        delete(artifactPath);
    }

    private String bucket() {
        if (!StringUtils.hasText(properties.getStorage().getS3Bucket())) {
            throw new IllegalStateException("enterprise.rag.storage.s3-bucket must be configured when provider=s3");
        }
        return properties.getStorage().getS3Bucket();
    }

    private PutObjectRequest encryptedPutRequest(String bucket, String key, String contentType) {
        PutObjectRequest.Builder builder = PutObjectRequest.builder()
                .bucket(bucket)
                .key(key)
                .contentType(contentType);
        String algorithm = properties.getStorage().getS3SseAlgorithm();
        if (StringUtils.hasText(algorithm)) {
            builder.serverSideEncryption(ServerSideEncryption.fromValue(algorithm));
            if ("aws:kms".equalsIgnoreCase(algorithm)
                    && StringUtils.hasText(properties.getStorage().getS3KmsKeyId())) {
                builder.ssekmsKeyId(properties.getStorage().getS3KmsKeyId());
            }
        }
        return builder.build();
    }

    private String buildObjectKey(String tenantId, String originalFilename) {
        validateTenant(tenantId);
        String safeName = StringUtils.hasText(originalFilename) ? Path.of(originalFilename).getFileName().toString() : "document.bin";
        String key = tenantId + "/" + UUID.randomUUID() + "_" + safeName;
        return prefixedKey(key);
    }

    private String prefixedKey(String key) {
        String prefix = properties.getStorage().getS3KeyPrefix();
        String normalizedPrefix = StringUtils.hasText(prefix)
                ? prefix.strip().replace('\\', '/').replaceAll("^/+", "").replaceAll("/+$", "")
                : "";
        return normalizedPrefix.isEmpty() ? key : normalizedPrefix + "/" + key;
    }

    private static void validateTenant(String tenantId) {
        if (tenantId == null || !SAFE_TENANT.matcher(tenantId).matches()) {
            throw new IllegalArgumentException("Invalid tenant identifier");
        }
    }

    private static S3Location parse(String storagePath) {
        String withoutScheme = storagePath.substring(S3_SCHEME.length());
        int slashIndex = withoutScheme.indexOf('/');
        if (slashIndex < 0) {
            throw new IllegalArgumentException("S3 storage path must include bucket and key: " + storagePath);
        }
        return new S3Location(withoutScheme.substring(0, slashIndex), withoutScheme.substring(slashIndex + 1));
    }

    private static String fileName(String key) {
        int slashIndex = key.lastIndexOf('/');
        return slashIndex >= 0 ? key.substring(slashIndex + 1) : key;
    }

    private record S3Location(String bucket, String key) {
    }
}
