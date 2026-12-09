package org.example.emeraldmanagementsystem.service;

import com.cloudinary.Cloudinary;
import com.cloudinary.utils.ObjectUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.emeraldmanagementsystem.config.CloudinaryProperties;
import org.example.emeraldmanagementsystem.exception.BusinessException;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.net.URI;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class CloudinaryStorageService {
    private final Cloudinary cloudinary;
    private final CloudinaryProperties properties;

    public String uploadIncidentImage(MultipartFile file, String extension) {
        LocalDate today = LocalDate.now();
        String folder = "incidents/%d/%02d".formatted(
                today.getYear(),
                today.getMonthValue()
        );
        String publicId = UUID.randomUUID().toString();

        try {
            Map<?, ?> result = cloudinary.uploader().upload(
                    file.getBytes(),
                    ObjectUtils.asMap(
                            "folder", folder,
                            "public_id", publicId,
                            "resource_type", "image",
                            "format", extension
                    )
            );
            Object secureUrl = result.get("secure_url");
            if (!(secureUrl instanceof String url) || url.isBlank()) {
                throw new IllegalStateException("Cloudinary did not return a secure URL");
            }
            return url;
        } catch (Exception exception) {
            log.error("Failed to upload incident image to Cloudinary.", exception);
            throw new BusinessException(502, "STORAGE_ERROR");
        }
    }

    public void delete(String url) {
        String publicId = extractPublicId(url);
        if (publicId == null || publicId.isBlank()) {
            return;
        }
        try {
            Map<?, ?> result = cloudinary.uploader().destroy(publicId, ObjectUtils.emptyMap());
            if (!"ok".equals(result.get("result")) && !"not found".equals(result.get("result"))) {
                log.warn("Cloudinary did not confirm deletion of incident image {}: {}", publicId, result);
            }
        } catch (Exception exception) {
            log.warn("Failed to delete incident image {} from Cloudinary.", publicId, exception);
        }
    }

    private String extractPublicId(String url) {
        if (url == null || url.isBlank()) {
            return null;
        }
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException exception) {
            return null;
        }
        if (!"res.cloudinary.com".equalsIgnoreCase(uri.getHost())) {
            return null;
        }

        String[] segments = uri.getPath().split("/");
        if (segments.length < 5
                || !properties.getCloudName().equals(segments[1])
                || !"image".equals(segments[2])
                || !"upload".equals(segments[3])) {
            return null;
        }
        int publicIdStart = 4;
        if (segments[publicIdStart].matches("v\\d+")) {
            publicIdStart++;
        }
        if (publicIdStart >= segments.length) {
            return null;
        }
        String publicId = String.join(
                "/",
                java.util.Arrays.copyOfRange(segments, publicIdStart, segments.length)
        );
        int extensionIndex = publicId.lastIndexOf('.');
        return extensionIndex > publicId.lastIndexOf('/')
                ? publicId.substring(0, extensionIndex)
                : publicId;
    }
}