package com.rupesh.rag.common.util;

import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;

public class HashUtil {

    private HashUtil() {
    }

    public static String generateSha256(MultipartFile file) {

        try (InputStream inputStream = file.getInputStream()) {

            MessageDigest digest =
                    MessageDigest.getInstance("SHA-256");

            byte[] buffer = new byte[8192];
            int bytesRead;

            while ((bytesRead = inputStream.read(buffer)) != -1) {
                digest.update(buffer, 0, bytesRead);
            }

            byte[] hashBytes = digest.digest();

            StringBuilder sb = new StringBuilder();

            for (byte b : hashBytes) {
                sb.append(String.format("%02x", b));
            }

            return sb.toString();

        } catch (Exception e) {
            throw new RuntimeException("Failed to generate SHA-256 hash");
        }
    }

    public static String generateSha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashBytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(hashBytes.length * 2);
            for (byte hashByte : hashBytes) {
                result.append(String.format("%02x", hashByte));
            }
            return result.toString();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to generate SHA-256 hash", ex);
        }
    }
}
